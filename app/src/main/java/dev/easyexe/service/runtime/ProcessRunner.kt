package dev.easyexe.service.runtime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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
)

/** One direct child per session. Only the backend supplies the argument vector. */
internal class ProcessRunner(
    private val timeoutMs: Long = 5_000,
    private val start: (ProcessBuilder) -> Process = { it.start() },
) {
    suspend fun run(
        command: List<String>, directory: File, variables: Map<String, String> = emptyMap(),
    ): ProcessResult = withContext(Dispatchers.IO) {
        val builder = ProcessBuilder(command).directory(directory)
        builder.environment().apply {
            clear()
            put("HOME", directory.absolutePath)
            put("TMPDIR", directory.absolutePath)
            put("LANG", "C")
            require(variables.keys.all { it.startsWith("BOX64_") || it in setOf("WINEPREFIX", "WINEDLLPATH", "WINELOADER") })
            putAll(variables)
        }
        ensureActive()
        val began = System.nanoTime()
        val child = try {
            start(builder)
        } catch (e: IOException) {
            throw IOException("Falha ao iniciar o processo: ${e.message}", e)
        }
        try {
            child.outputStream.close()
            val out = async(Dispatchers.IO) { child.inputStream.capture() }
            val err = async(Dispatchers.IO) { child.errorStream.capture() }
            var timedOut = false
            while (!child.waitFor(50, TimeUnit.MILLISECONDS)) {
                currentCoroutineContext().ensureActive()
                if (System.nanoTime() - began >= TimeUnit.MILLISECONDS.toNanos(timeoutMs)) {
                    timedOut = true
                    stop(child)
                    break
                }
            }
            val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began)
            ProcessResult(out.await(), err.await(), child.exitValue(), timedOut, elapsed)
        } finally {
            if (child.isAlive) stop(child)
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

    // Keep draining both pipes after reaching the limit, even without a newline.
    private fun InputStream.capture(): String {
        val buffer = ByteArray(1024)
        val data = ByteArrayOutputStream()
        var truncated = false
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            val keep = minOf(count, 4096 - data.size())
            data.write(buffer, 0, keep)
            if (keep < count) truncated = true
        }
        return data.toString("UTF-8") + if (truncated) " [truncado]" else ""
    }
}
