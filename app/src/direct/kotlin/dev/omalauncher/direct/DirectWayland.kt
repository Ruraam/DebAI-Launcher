package dev.omalauncher.direct

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.omalauncher.R
import dev.omalauncher.ui.KeyboardBridge
import dev.omalauncher.ui.KeyboardSink
import dev.omalauncher.ui.WindowManager
import dev.omalauncher.ui.linuxWindowInput
import dev.omalauncher.wayland.GuestImages
import dev.omalauncher.wayland.OutputInfo
import dev.omalauncher.wayland.WaylandServer
import dev.omalauncher.wayland.WindowRenderer
import dev.omalauncher.wayland.XdgToplevel
import java.io.File

internal class DirectWayland(
    context: Context,
    dir: File,
) {
    val socket = File(dir, "wayland-0")
    val wm = WindowManager()
    val server = WaylandServer(socket.path, wm).also { wm.server = it }
    val keyboard = KeyboardBridge(wm, GuestImages(context, File(dir, "clipboard"), guestPath = { null }))

    private var started = false

    fun start() {
        if (started) return
        started = true
        socket.parentFile?.mkdirs()
        server.start()
    }

    fun closeAll() {
        synchronized(server) { wm.appWindows.toList() }.forEach { wm.close(it) }
    }
}

@Composable
internal fun DirectWaylandScreen(
    wayland: DirectWayland,
    modifier: Modifier = Modifier,
) {
    val windows = wayland.wm.appWindows
    val window = windows.firstOrNull()
    var sink by remember { mutableStateOf<KeyboardSink?>(null) }
    Box(modifier) {
        AndroidView(
            factory = { context ->
                KeyboardSink(context, wayland.keyboard).also {
                    sink = it
                    it.requestFocus()
                }
            },
            modifier = Modifier.size(1.dp),
        )
        if (window == null) {
            BasicText(stringResource(R.string.direct_graphics_waiting), Modifier.align(Alignment.Center))
        } else {
            key(window) {
                AndroidView(
                    factory = { context -> DirectWindowSurface(context, wayland.server, wayland.wm, window) },
                    modifier = Modifier.fillMaxSize(),
                )
                Box(Modifier.fillMaxSize().linuxWindowInput(wayland.wm, window) { sink?.takeUnless { it.showing }?.show() })
            }
            LaunchedEffect(window) { wayland.wm.focus(window) }
        }
    }
}

private class DirectWindowSurface(
    context: Context,
    private val server: WaylandServer,
    private val wm: WindowManager,
    private val window: XdgToplevel,
) : SurfaceView(context),
    SurfaceHolder.Callback {
    private val renderer = WindowRenderer(server, window)

    init {
        holder.addCallback(this)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        window.renderer = renderer
        android.util.Log.i("direct", "graphics: SurfaceView attached")
        post {
            invalidate()
            requestLayout()
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        android.util.Log.i("direct", "graphics: SurfaceView window visibility=$visibility")
    }

    override fun draw(canvas: android.graphics.Canvas) {
        super.draw(canvas)
        android.util.Log.i("direct", "graphics: SurfaceView draw ${width}x$height")
    }

    override fun onDetachedFromWindow() {
        if (window.renderer === renderer) window.renderer = null
        renderer.release()
        super.onDetachedFromWindow()
        android.util.Log.i("direct", "graphics: SurfaceView detached")
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        android.util.Log.i("direct", "graphics: SurfaceView created valid=${holder.surface.isValid}")
    }

    override fun surfaceChanged(
        holder: SurfaceHolder,
        format: Int,
        width: Int,
        height: Int,
    ) {
        android.util.Log.i("direct", "graphics: SurfaceView changed ${width}x$height valid=${holder.surface.isValid}")
        val metrics = resources.displayMetrics
        val mmPerPx = 25.4f / metrics.xdpi
        server.updateOutput(
            OutputInfo(
                width,
                height,
                metrics.density.toInt().coerceIn(1, 4),
                (width * mmPerPx).toInt(),
                (height * mmPerPx).toInt(),
            ),
        )
        renderer.attach(holder.surface, width, height)
        wm.applyAppLayout(window, width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        android.util.Log.i("direct", "graphics: SurfaceView destroyed")
        renderer.detach()
    }
}
