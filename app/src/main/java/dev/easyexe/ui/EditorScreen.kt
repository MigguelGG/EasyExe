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
    var view by remember { mutableStateOf<EditorView?>(null) }
    var show by remember { mutableStateOf(true) }
    var info by remember { mutableStateOf("Aguardando o Wine…") }
    LaunchedEffect(screen) {
        val pixels = IntArray(SoftX11.W * SoftX11.H)
        val start = android.os.SystemClock.elapsedRealtime()
        while (isActive) {
            val mapped = withContext(Dispatchers.Default) { screen.frame(pixels) }
            val elapsed = (android.os.SystemClock.elapsedRealtime() - start) / 1000
            val stage = if (mapped) "X11" else "Aguardando janela ${elapsed}s · X11"
            info = "$stage ${screen.accepted} · imagens ${screen.images} · erros ${screen.errors} (${screen.lastError})"
            if (mapped) view?.display(pixels)
            delay(if (mapped && show) 100L else 600L)
        }
    }
    Column(Modifier.safeDrawingPadding().fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(44.dp)) {
            Text(info, Modifier.weight(1f).padding(6.dp), maxLines = 2)
            TextButton(onClick = { show = !show }) { Text(if (show) "LOGS" else "TELA") }
            TextButton(onClick = { view?.keyboard() }, enabled = show) { Text("TECLADO") }
            TextButton(onClick = { view?.save() }, enabled = show) { Text("CTRL+S") }
            TextButton(onClick = model::stopProbe) { Text("ENCERRAR", color = Red) }
        }
        if (show) AndroidView({ EditorView(it, screen).also { v -> view = v } }, Modifier.fillMaxSize())
        else Logs(model.state.collectAsState().value.events, model::clearLogs, model::stopProbe)
    }
}

private class EditorView(context: Context, val screen: SoftX11) : View(context) {
    private val bitmap = Bitmap.createBitmap(SoftX11.W, SoftX11.H, Bitmap.Config.ARGB_8888)
    private val bounds = Rect()
    private val events = java.util.concurrent.Executors.newSingleThreadExecutor()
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
    private fun postInput(action: () -> Unit) {
        if (!events.isShutdown) events.execute { try { action() } catch (_: IOException) { /* Session closed. */ } }
    }
    override fun onDetachedFromWindow() {
        events.shutdownNow()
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
        requestFocus()
        postInput { screen.input(type, if (type == 6) 0 else 1, x, y) }
        if (type == 5) performClick()
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    fun keyboard() {
        requestFocus()
        context.getSystemService(InputMethodManager::class.java)?.showSoftInput(this, 0)
    }
    private fun press(key: Int, ctrl: Boolean = false) {
        if (key == 0) return
        postInput {
            val modifier = if (ctrl) 37 else if (key < 0) 50 else 0
            if (modifier != 0) screen.input(2, modifier, 0, 0)
            screen.input(2, kotlin.math.abs(key), 0, 0)
            screen.input(3, kotlin.math.abs(key), 0, 0)
            if (modifier != 0) screen.input(3, modifier, 0, 0)
        }
    }
    fun save() = press(39, true)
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
