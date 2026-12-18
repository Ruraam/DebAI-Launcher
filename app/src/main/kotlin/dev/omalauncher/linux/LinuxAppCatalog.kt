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
import dev.omalauncher.linux.iconFile
import dev.omalauncher.linux.loadLinuxApps
import dev.omalauncher.ui.bitmapMask
import dev.omalauncher.ui.decodeIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

internal class LinuxAppCatalog(
    private val context: Context,
    private val proot: Proot,
    private val guestFiles: () -> GuestFiles,
) {
    val apps = mutableStateListOf<LinuxApp>()

    val icons = mutableStateMapOf<String, ImageBitmap>()

    val masks = mutableStateMapOf<String, ImageBitmap>()

    var removals by mutableStateOf(emptyMap<String, AppRemoval>())
        private set

    private val applications = proot.guestPath(proot.applications) ?: "/root/.local/share/applications"

    private val appRemovals = AppRemovals(proot.rootfs, proot.applications)

    private val iconPaths = HashMap<String, String>()

    var listed by mutableStateOf(false)

    private val refreshing = Mutex()

    suspend fun refresh() = refreshing.withLock { rescan() }

    private suspend fun rescan() {
        val files = guestFiles()
        val (loaded, removable) =
            withContext(Dispatchers.IO) {
                val found = loadLinuxApps(files, applications)
                found to if (files is HostGuestFiles) appRemovals.of(found) else emptyMap()
            }
        removals = removable
        if (loaded != apps.toList()) {
            apps.clear()
            apps += loaded
        }
        listed = true
        val ids = loaded.mapTo(HashSet()) { it.id }
        val paths = withContext(Dispatchers.IO) { loaded.mapNotNull { app -> iconFile(files, app)?.let { app.id to it } }.toMap() }
        for (id in iconPaths.filter { (id, path) -> paths[id] != path }.keys) {
            icons -= id
            masks -= id
            iconPaths -= id
        }
        icons.keys.retainAll(ids)
        masks.keys.retainAll(ids)
        val size = (52 * context.resources.displayMetrics.density).toInt()
        for ((id, path) in paths) {
            if (id in icons) continue
            val (icon, mask) =
                withContext(Dispatchers.IO) {
                    decodeIcon(files.readBytes(path, ICON_LIMIT), path, size)?.let { it.asImageBitmap() to bitmapMask(it).asImageBitmap() }
                } ?: continue
            icons[id] = icon
            masks[id] = mask
            iconPaths[id] = path
        }
    }

    fun clear() {
        apps.clear()
        removals = emptyMap()
        icons.clear()
        masks.clear()
        iconPaths.clear()
    }

    private companion object {
        const val ICON_LIMIT = 4L shl 20
    }
}
