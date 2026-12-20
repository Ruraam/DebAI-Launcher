package dev.omalauncher.linux

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.omalauncher.linux.LinuxApp
import dev.omalauncher.linux.Proot
import dev.omalauncher.linux.iconPaths
import dev.omalauncher.linux.loadLinuxApps
import dev.omalauncher.ui.bitmapMask
import dev.omalauncher.ui.decodeIcon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

internal class LinuxAppCatalog(
    private val context: Context,
    private val proot: Proot,
    private val guestFiles: () -> GuestFiles,
    private val omaterminal: Boolean,
) {
    val apps = mutableStateListOf<LinuxApp>()

    val icons = mutableStateMapOf<String, ImageBitmap>()

    val masks = mutableStateMapOf<String, ImageBitmap>()

    var removals by mutableStateOf(emptyMap<String, AppRemoval>())
        private set

    private val applications = proot.guestPath(proot.applications) ?: "/root/.local/share/applications"

    private val appRemovals = AppRemovals(proot.rootfs, proot.applications)

    private sealed interface IconSource {
        data class Guest(val path: String) : IconSource

        data class Asset(val name: String) : IconSource
    }

    private val iconSources = HashMap<String, IconSource>()

    var listed by mutableStateOf(false)

    private val refreshing = Mutex()

    suspend fun refresh() = refreshing.withLock { rescan() }

    private suspend fun rescan() {
        val files = guestFiles()
        val outcome =
            withContext(Dispatchers.IO) {
                runCatching {
                    val found = loadLinuxApps(files, applications).let { if (files is ShellGuestFiles) curatedApps(it, omaterminal) else it }
                    found to if (files is HostGuestFiles) appRemovals.of(found) else emptyMap()
                }
            }
        val (loaded, removable) =
            outcome.getOrElseUnlessCancelled {
                listed = true
                return
            }
        removals = removable
        if (loaded != apps.toList()) {
            apps.clear()
            apps += loaded
        }
        listed = true
        val ids = loaded.mapTo(HashSet()) { it.id }
        val sources = withContext(Dispatchers.IO) {
            runCatching {
                val wanted = loaded.associate { it.id to iconPaths(it) }
                val found = files.existing(wanted.values.flatten())
                loaded.mapNotNull { app ->
                    wanted[app.id]?.firstOrNull { it in found }?.let { return@mapNotNull app.id to IconSource.Guest(it) }
                    app.icon?.takeIf { it.startsWith(BUNDLED_PREFIX) }?.let { app.id to IconSource.Asset(it.removePrefix(BUNDLED_PREFIX)) }
                }.toMap()
            }.getOrElseUnlessCancelled { emptyMap() }
        }
        for (id in iconSources.filter { (id, source) -> sources[id] != source }.keys) {
            icons -= id
            masks -= id
            iconSources -= id
        }
        icons.keys.retainAll(ids)
        masks.keys.retainAll(ids)
        val size = (52 * context.resources.displayMetrics.density).toInt()
        for ((id, source) in sources) {
            if (id in icons) continue
            val (icon, mask) =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val (bytes, name) = when (source) {
                            is IconSource.Guest -> files.readBytes(source.path, ICON_LIMIT) to source.path
                            is IconSource.Asset -> context.assets.open("icons/${source.name}.png").readBytes() to "${source.name}.png"
                        }
                        decodeIcon(bytes, name, size)?.let { it.asImageBitmap() to bitmapMask(it).asImageBitmap() }
                    }.getOrElseUnlessCancelled { null }
                } ?: continue
            icons[id] = icon
            masks[id] = mask
            iconSources[id] = source
        }
    }

    fun clear() {
        apps.clear()
        removals = emptyMap()
        icons.clear()
        masks.clear()
        iconSources.clear()
    }

    private companion object {
        const val ICON_LIMIT = 4L shl 20
        const val BUNDLED_PREFIX = "omalauncher-"
    }
}

internal inline fun <T> Result<T>.getOrElseUnlessCancelled(fallback: (Throwable) -> T): T =
    getOrElse { if (it is CancellationException) throw it else fallback(it) }
