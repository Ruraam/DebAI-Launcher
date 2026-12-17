package dev.omalauncher.linux

internal class UmlRuntime {
    enum class Phase { Idle, Starting, Ready, Stopping }

    @Volatile var phase = Phase.Idle
        private set
    private var backend: UmlBackend? = null

    @Synchronized
    fun begin() {
        check(phase == Phase.Idle) { "UML already running" }
        phase = Phase.Starting
    }

    @Synchronized
    fun publish(client: UmlBackend): Boolean {
        if (phase != Phase.Starting || !client.accepting || !client.hello.isDone || client.hello.isCompletedExceptionally) return false
        backend = client
        phase = Phase.Ready
        return true
    }

    @Synchronized
    fun shell(): UmlBackend? = backend?.takeIf { phase == Phase.Ready && it.accepting }

    @Synchronized
    fun stop() {
        if (phase != Phase.Idle) phase = Phase.Stopping
    }

    @Synchronized
    fun finish() {
        backend?.disconnect()
        backend = null
        phase = Phase.Idle
    }
}
