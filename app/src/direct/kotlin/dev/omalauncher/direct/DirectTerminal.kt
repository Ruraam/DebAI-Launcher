package dev.omalauncher.direct

import android.content.Context
import android.graphics.Rect
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.omalauncher.ui.terminal.NativeTerminalView
import dev.omalauncher.ui.terminal.TerminalColors
import dev.omalauncher.ui.terminal.TerminalFaces
import dev.omalauncher.ui.terminalInputType
import dev.omalauncher.wayland.Keys

private class DirectKeyboardSink(
    context: Context,
) : View(context) {
    var target: (() -> NativeTerminalView?)? = null

    private var soft = false

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onCheckIsTextEditor() = soft

    override fun onFocusChanged(
        gainFocus: Boolean,
        direction: Int,
        previouslyFocusedRect: Rect?,
    ) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        target?.invoke()?.keyboardFocus = gainFocus
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val view = target?.invoke() ?: return false
        val code = Keys.evdev(event) ?: return false
        view.key(code, true)
        return true
    }

    override fun onKeyUp(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val view = target?.invoke() ?: return false
        val code = Keys.evdev(event) ?: return false
        view.key(code, false)
        return true
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = terminalInputType(plain = true)
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        return object : BaseInputConnection(this@DirectKeyboardSink, false) {
            override fun commitText(
                text: CharSequence,
                newCursorPosition: Int,
            ): Boolean {
                val view = target?.invoke() ?: return false
                for (cp in text.codePoints().toArray()) view.typeCodePoint(cp)
                return true
            }

            override fun setComposingText(
                text: CharSequence,
                newCursorPosition: Int,
            ): Boolean = true

            override fun finishComposingText(): Boolean = true

            override fun deleteSurroundingText(
                beforeLength: Int,
                afterLength: Int,
            ): Boolean {
                val view = target?.invoke() ?: return false
                repeat(beforeLength.coerceAtLeast(1)) {
                    view.key(Keys.KEY_BACKSPACE, true)
                    view.key(Keys.KEY_BACKSPACE, false)
                }
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                val view = target?.invoke() ?: return false
                val code = Keys.evdev(event)
                if (code != null) {
                    view.key(code, event.action == KeyEvent.ACTION_DOWN)
                    return true
                }
                val cp = event.unicodeChar
                if (cp != 0) {
                    view.typeCodePoint(cp)
                    return true
                }
                return false
            }
        }
    }

    fun show() {
        soft = true
        requestFocus()
        val imm = context.getSystemService(InputMethodManager::class.java)
        imm.restartInput(this)
        imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }

    fun hide() {
        if (!soft) return
        soft = false
        val imm = context.getSystemService(InputMethodManager::class.java)
        imm.hideSoftInputFromWindow(windowToken, 0)
        clearFocus()
    }
}

@Composable
internal fun DirectTerminal(
    runtime: DirectRuntime,
    modifier: Modifier = Modifier,
) {
    val state by runtime.state.collectAsState()
    var sink by remember { mutableStateOf<DirectKeyboardSink?>(null) }
    var view by remember { mutableStateOf<NativeTerminalView?>(null) }
    Box(modifier) {
        AndroidView(
            factory = { context ->
                NativeTerminalView(context).also { terminal ->
                    view = terminal
                    terminal.faces = TerminalFaces.Fallback
                    terminal.emPx = 14f * context.resources.displayMetrics.scaledDensity
                    terminal.padPx = (10 * context.resources.displayMetrics.density).toInt()
                    terminal.colors =
                        TerminalColors.from(mapOf("foreground" to "#e6e6e6", "background" to "#0b0d10", "accent" to "#5fd1a0"))
                    terminal.onTap = { sink?.show() }
                    terminal.onGrid = { cols, rows, cellWidth, cellHeight ->
                        runtime.attachTerminal(cols, rows, cellWidth, cellHeight)?.let { terminal.session = it }
                    }
                    runtime.terminalSession?.let { terminal.session = it }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        AndroidView(
            factory = { context ->
                DirectKeyboardSink(context).also {
                    it.target = { view }
                    sink = it
                    it.requestFocus()
                }
            },
            modifier = Modifier.size(1.dp),
        )
    }
    LaunchedEffect(state.terminalEpoch) {
        runtime.terminalSession?.let { view?.session = it }
    }
    DisposableEffect(Unit) {
        onDispose {
            view?.session?.let { session ->
                session.onOutput = {}
                session.onEvent = {}
            }
        }
    }
}
