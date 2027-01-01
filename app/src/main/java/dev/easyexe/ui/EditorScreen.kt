package dev.easyexe.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.easyexe.service.runtime.SoftX11
import kotlinx.coroutines.*
import java.io.IOException

@Composable
internal fun EditorScreen(screen: SoftX11, model: MainViewModel) {
    val input = remember(screen) { EditorInput(screen) }
    DisposableEffect(input) { onDispose { input.close() } }
    var view by remember(screen) { mutableStateOf<EditorView?>(null) }
    var show by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf(false) }
    var force by remember { mutableStateOf(false) }
    BackHandler {
        if (panel) panel = false else force = true
    }
    if (force) AlertDialog(onDismissRequest = { force = false },
        title = { Text("Forçar encerramento?") },
        text = { Text("Alterações não salvas podem ser perdidas. Use FECHAR para sair normalmente.") },
        confirmButton = { TextButton(onClick = { force = false; model.stopProbe() }) { Text("ENCERRAR", color = Red) } },
        dismissButton = { TextButton(onClick = { force = false }) { Text("VOLTAR") } })
    var info by remember { mutableStateOf("Aguardando o Wine…") }
    LaunchedEffect(screen) {
        val pixels = IntArray(SoftX11.W * SoftX11.H)
        val start = android.os.SystemClock.elapsedRealtime()
        var drawn = -1
        var lastView: EditorView? = null
        var mapped = false
        while (isActive) {
            val revision = screen.revision
            val target = if (show) view else null
            if (target !== lastView || revision != drawn) {
                mapped = withContext(Dispatchers.Default) { screen.frame(pixels) }
                target?.display(pixels)
                lastView = target
                drawn = revision
            }
            val elapsed = (android.os.SystemClock.elapsedRealtime() - start) / 1000
            val stage = if (mapped) "X11" else "Aguardando janela ${elapsed}s · X11"
            info = "$stage ${screen.accepted} · imagens ${screen.images} · erros ${screen.errors} (${screen.lastError})"
            delay(if (mapped && show) 100L else 600L)
        }
    }
    Column(Modifier.safeDrawingPadding().fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(44.dp)) {
            Text(info, Modifier.weight(1f).padding(4.dp), maxLines = 2)
            Row(Modifier.fillMaxWidth(.73f).horizontalScroll(rememberScrollState())) {
                TextButton(onClick = { show = !show; panel = false }) { Text(if (show) "LOGS" else "TELA") }
                TextButton(onClick = {
                    view?.hideIme()
                    panel = !panel
                }, enabled = show) { Text(if (panel) "OCULTAR" else "TECLAS") }
                TextButton(onClick = { input.combo(39, intArrayOf(37)) }, enabled = show) { Text("CTRL+S") }
                TextButton(onClick = { input.closeEditor() }, enabled = show) { Text("FECHAR") }
                TextButton(onClick = { force = true }) { Text("ENCERRAR", color = Red) }
                TextButton(onClick = { panel = false; view?.keyboard() }, enabled = show) { Text("ANDROID") }
            }
        }
        if (show) {
            AndroidView({ EditorView(it, input).also { v -> view = v } }, Modifier.fillMaxWidth().weight(1f))
            if (panel) Box(Modifier.fillMaxHeight(.48f)) {
                WindowsKeyboard(input::combo)
            }
        } else Logs(model.state.collectAsState().value.events, model::clearLogs) { force = true }
    }
}

/** The session owns ordering, including when Android detaches or replaces the drawing view. */
internal class EditorInput(val screen: SoftX11) : java.io.Closeable {
    private val events = java.util.concurrent.Executors.newSingleThreadExecutor()
    fun post(action: () -> Unit) {
        try {
            events.execute {
                try { action() } catch (_: IOException) { screen.transportErrors.incrementAndGet() }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            screen.missing.incrementAndGet()
        }
    }
    fun closeEditor() {
        screen.closeRequests.incrementAndGet()
        post { if (!screen.closeEditor()) screen.chord(70, 64) }
    }
    fun combo(key: Int, modifiers: IntArray) {
        screen.chords.incrementAndGet()
        post { screen.chord(key, *modifiers) }
    }
    override fun close() { events.shutdown() }
}

private class EditorView(context: Context, val input: EditorInput) : View(context) {
    private val screen = input.screen
    private val bitmap = Bitmap.createBitmap(SoftX11.W, SoftX11.H, Bitmap.Config.ARGB_8888)
    private val bounds = Rect()
    private val moving = java.util.concurrent.atomic.AtomicBoolean()
    private var touching = false
    init {
        isFocusableInTouchMode = true
        contentDescription = "Tela do Notepad2"
    }
    fun display(pixels: IntArray) {
        bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        val scale = minOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        val x = (width - scale * bitmap.width).toInt() / 2
        val y = (height - scale * bitmap.height).toInt() / 2
        bounds.set(x, y, width - x, height - y)
        canvas.drawBitmap(bitmap, null, bounds, null)
    }
    override fun onDetachedFromWindow() {
        if (touching) input.post { screen.input(5, 1, 0, 0) }
        touching = false
        super.onDetachedFromWindow()
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (bounds.isEmpty) return false
        val x = ((event.x - bounds.left) * bitmap.width / bounds.width()).toInt()
        val y = ((event.y - bounds.top) * bitmap.height / bounds.height()).toInt()
        val type = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> 4
            MotionEvent.ACTION_MOVE -> 6
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 5
            else -> return false
        }
        if (type == 4) {
            if (!bounds.contains(event.x.toInt(), event.y.toInt())) return false
            screen.touches.incrementAndGet()
            touching = true
            requestFocus()
        }
        if (!touching) return false
        if (type == 5) touching = false
        if (type == 6 && !moving.compareAndSet(false, true)) return true
        input.post {
            try {
                if (type == 4) screen.input(6, 0, x, y)
                screen.input(type, if (type == 6) 0 else 1, x, y)
            } finally {
                if (type == 6) moving.set(false)
            }
        }
        if (type == 5) performClick()
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    fun keyboard() {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java)?.showSoftInput(this, 0)
    }
    fun hideIme() {
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
    }
    private fun press(key: Int, ctrl: Boolean = false) {
        if (key != 0) input.combo(kotlin.math.abs(key), when {
            ctrl -> intArrayOf(37)
            key < 0 -> intArrayOf(50)
            else -> intArrayOf()
        })
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val key = when (keyCode) {
            KeyEvent.KEYCODE_DEL -> 22
            KeyEvent.KEYCODE_ENTER -> 36
            KeyEvent.KEYCODE_TAB -> 23
            KeyEvent.KEYCODE_ESCAPE -> 9
            KeyEvent.KEYCODE_DPAD_LEFT -> 113
            KeyEvent.KEYCODE_DPAD_RIGHT -> 114
            KeyEvent.KEYCODE_DPAD_UP -> 111
            KeyEvent.KEYCODE_DPAD_DOWN -> 116
            else -> SoftX11.key(if (event.isCtrlPressed) event.getUnicodeChar(0) else event.unicodeChar)
        }
        if (key == 0) return super.onKeyDown(keyCode, event)
        press(key, event.isCtrlPressed)
        return true
    }
    override fun onCheckIsTextEditor() = true
    override fun onCreateInputConnection(outAttrs: EditorInfo): BaseInputConnection {
        outAttrs.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                text?.take(256)?.forEach { press(if (it == '\n') 36 else SoftX11.key(it.code)) }
                return true
            }
            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                repeat(beforeLength.coerceIn(0, 64)) { press(22) }
                repeat(afterLength.coerceIn(0, 64)) { press(119) }
                return true
            }
        }
    }
}
