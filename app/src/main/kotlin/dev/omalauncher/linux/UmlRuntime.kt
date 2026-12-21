package dev.omalauncher.linux

import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

internal val UML_MEMORY_CHOICES = listOf(256, 512, 1024, 2048, 4096)
internal const val UML_MEMORY_DEFAULT = 256
internal val UML_CPU_CHOICES = listOf(1, 2, 4)
internal const val UML_CPU_DEFAULT = 4

/** ptrace userspace cannot drive more than one vCPU (arch/um start_up.c clamps it). */
internal fun effectiveUmlCpus(cpus: Int, seccomp: Boolean): Int = if (seccomp) cpus else 1

internal fun umlSelectedAfterRestart(onDemand: Boolean, cleanStop: Boolean): Boolean = onDemand && cleanStop

internal class UmlRuntime(
    private val timeoutMs: Long = 180_000,
    private val onPhase: (Phase) -> Unit = {},
    private val start: (UmlRuntime) -> Unit = { error("No UML boot driver") },
) {
    enum class Phase { Idle, Starting, Ready, Stopping, Error }

    private val current = MutableStateFlow(Phase.Idle)
    val state = current.asStateFlow()
    var phase: Phase
        get() = current.value
        private set(value) {
            val previous = current.value
            current.value = value
            if (previous != value) {
                Log.i(TAG, "UML phase $previous -> $value mem=${activeMemoryMib}M configured=${bootMemoryMib}M")
                onPhase(value)
            }
        }
    @Volatile var onDemand = false
    val configuredMemory = MutableStateFlow(UML_MEMORY_DEFAULT)
    var bootMemoryMib: Int
        get() = configuredMemory.value
        set(value) { configuredMemory.value = value }
    @Volatile var activeMemoryMib = UML_MEMORY_DEFAULT
        private set
    val configuredCpus = MutableStateFlow(UML_CPU_DEFAULT)
    var bootCpus: Int
        get() = configuredCpus.value
        set(value) { configuredCpus.value = value }
    val configuredSeccomp = MutableStateFlow(true)
    var bootSeccomp: Boolean
        get() = configuredSeccomp.value
        set(value) { configuredSeccomp.value = value }
    @Volatile var activeCpus = UML_CPU_DEFAULT
        private set
    @Volatile var activeSeccomp = true
        private set
    private var backend: UmlBackend? = null
    private var pending: CompletableDeferred<UmlBackend>? = null

    @Synchronized
    fun begin(terminal: Boolean = true) {
        check(phase == Phase.Idle || phase == Phase.Error) { "UML already running" }
        activeMemoryMib = bootMemoryMib
        activeSeccomp = bootSeccomp
        activeCpus = effectiveUmlCpus(bootCpus, bootSeccomp)
        pending = if (terminal) CompletableDeferred() else null
        phase = Phase.Starting
    }

    @Synchronized
    private fun request(): CompletableDeferred<UmlBackend>? {
        pending?.let {
            check(phase == Phase.Starting || phase == Phase.Ready) { "UML stopping" }
            return it
        }
        if (!onDemand) return null
        begin()
        val ticket = checkNotNull(pending)
        try {
            start(this)
        } catch (e: Exception) {
            Log.w(TAG, "UML start failed mem=${activeMemoryMib}M configured=${bootMemoryMib}M", e)
            finish(failed = true)
            throw e
        }
        return ticket
    }

    suspend fun terminal(): UmlBackend? {
        val ticket = request() ?: return null
        val client = withTimeoutOrNull(timeoutMs) { ticket.await() }
        if (client == null) {
            synchronized(this) {
                if (ticket === pending && phase == Phase.Starting) stop()
            }
            error("UML startup timeout")
        }
        check(client === shell()) { "UML disconnected" }
        return client
    }

    @Synchronized
    fun publish(client: UmlBackend): Boolean {
        val ticket = pending ?: return false
        if (phase != Phase.Starting || !client.accepting || !client.hello.isDone || client.hello.isCompletedExceptionally) return false
        backend = client
        phase = Phase.Ready
        ticket.complete(client)
        return true
    }

    @Synchronized
    fun shell(): UmlBackend? = backend?.takeIf { phase == Phase.Ready && it.accepting }

    @Synchronized
    fun stop() {
        Log.i(TAG, "UML stop requested in phase $phase mem=${activeMemoryMib}M configured=${bootMemoryMib}M")
        if (phase == Phase.Starting || phase == Phase.Ready) {
            phase = Phase.Stopping
            pending?.completeExceptionally(IllegalStateException("UML stopping"))
        }
    }

    @Synchronized
    fun finish(failed: Boolean = false) {
        backend?.disconnect()
        backend = null
        val ticket = pending
        pending = null
        phase = if (failed) Phase.Error else Phase.Idle
        ticket?.completeExceptionally(IllegalStateException("UML startup failed"))
    }

    private companion object {
        const val TAG = "uml"
    }
}
