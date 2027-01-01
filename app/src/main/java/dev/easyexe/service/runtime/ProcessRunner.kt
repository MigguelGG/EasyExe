package dev.easyexe.service.runtime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

internal data class ProcessResult(
    val stdout: String,
    val stderr: String,
    val exitCode: Int,
    val timedOut: Boolean,
    val elapsedMs: Long = 0,
    val stoppedForServer: Boolean = false,
    val wineTrace: WineTrace? = null,
)

private val wineVariables = setOf("DISPLAY", "XAUTHORITY", "FONTCONFIG_FILE", "XCURSOR_PATH", "WINEPREFIX", "WINEDLLPATH", "WINELOADER", "WINESERVER", "WINELOADERNOEXEC", "WINEDLLOVERRIDES", "WINEDEBUG")

/** One direct child per session. Only the backend supplies the argument vector. */
internal class ProcessRunner(
    private val timeoutMs: Long = 5_000,
    private val start: (ProcessBuilder) -> Process = { it.start() },
) {
    suspend fun run(
        command: List<String>, directory: File, variables: Map<String, String> = emptyMap(),
        trace: WineTrace? = null, timeoutMillis: Long = timeoutMs,
        serverFailed: () -> Boolean = { false },
        beforeStop: (suspend () -> Unit)? = null,
    ): ProcessResult = withContext(Dispatchers.IO) {
        val builder = ProcessBuilder(command).directory(directory)
        builder.environment().apply {
            clear()
            put("HOME", directory.absolutePath)
            put("TMPDIR", directory.absolutePath)
            put("LANG", "C")
            require(variables.keys.all { it.startsWith("BOX64_") || it in wineVariables })
            putAll(variables)
        }
        ensureActive()
        val began = System.nanoTime()
        val child = try {
            start(builder)
        } catch (e: IOException) {
            throw IOException("Falha ao iniciar o processo: ${e.message}", e)
        }
        suspend fun finishChild() {
            if (!child.isAlive) return
            if (beforeStop != null) withContext(kotlinx.coroutines.NonCancellable) {
                try { beforeStop() } catch (_: Exception) { /* Direct termination below. */ }
            }
            if (child.isAlive) stop(child)
        }
        try {
            child.outputStream.close()
            val out = Capture(child.inputStream)
            val err = Capture(child.errorStream, StderrCapture(trace))
            val budget = TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
            val poll = TimeUnit.MILLISECONDS.toNanos(10)
            var timedOut = false
            var stoppedForServer = false
            while (true) {
                currentCoroutineContext().ensureActive()
                // A server may still hold the write ends after the launcher exits.
                // Read only pending bytes, giving both channels a turn before waiting.
                val exited = !child.isAlive
                val stdoutRead = out.drain()
                val stderrRead = err.drain()
                if (exited) break
                if (serverFailed() && child.isAlive) {
                    stoppedForServer = true
                    finishChild()
                    break
                }
                val remaining = budget - (System.nanoTime() - began)
                if (remaining <= 0) {
                    if (child.isAlive) {
                        timedOut = true
                        finishChild()
                    }
                    break
                }
                if (!stdoutRead && !stderrRead) child.waitFor(minOf(poll, remaining), TimeUnit.NANOSECONDS)
            }
            val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began)
            ProcessResult(out.text(), err.text(), child.exitValue(), timedOut, elapsed, stoppedForServer, trace)
        } finally {
            finishChild()
            child.inputStream.close()
            child.errorStream.close()
            child.outputStream.close()
        }
    }

    private fun stop(child: Process) {
        child.destroy()
        if (!child.waitFor(250, TimeUnit.MILLISECONDS)) {
            child.destroyForcibly()
            check(child.waitFor(1, TimeUnit.SECONDS)) { "O processo não confirmou o encerramento." }
        }
    }

    private class Capture(private val input: InputStream, private val stderr: StderrCapture? = null) {
        private val buffer = ByteArray(4096)
        private val data = ByteArrayOutputStream()
        private var truncated = false

        // Bound each pass even if a child floods one channel continuously.
        fun drain(): Boolean {
            var pending = minOf(input.available(), 64 * 1024)
            if (pending == 0) return false
            while (pending > 0) {
                val count = input.read(buffer, 0, minOf(pending, buffer.size))
                if (count <= 0) break
                if (stderr != null) stderr.write(buffer, count)
                else {
                    val keep = minOf(count, buffer.size - data.size())
                    data.write(buffer, 0, keep)
                    if (keep < count) truncated = true
                }
                pending -= count
            }
            return true
        }

        fun text() = stderr?.finish() ?: data.toString("UTF-8") + if (truncated) " [truncado]" else ""
    }
}
