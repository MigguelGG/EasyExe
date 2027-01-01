package dev.easyexe.service.runtime

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Only the bounded, redacted Diagnostics export is eligible. No titles, keycodes or documents. */
internal class EditorJournal(directory: File) {
    private val data = directory.resolve("last-editor.txt")
    private val temp = directory.resolve("last-editor.tmp")

    private val previous = directory.resolve("previous-editor.txt")

    @Synchronized fun save(snapshot: ByteArray, history: ByteArray = byteArrayOf(), rotate: Boolean = false) {
        require(history.size <= 12288)
        require(snapshot.size in 1..4096)
        Files.deleteIfExists(temp.toPath())
        try {
            temp.outputStream().use {
                it.write(snapshot)
                it.write(history)
                it.fd.sync()
            }
            if (rotate && valid(data)) Files.move(data.toPath(), previous.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            Files.move(temp.toPath(), data.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private fun valid(file: File) = Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.length() in 1..16384

    @Synchronized fun read(): ByteArray? {
        val last = if (valid(data)) data.readBytes() else null
        if (!valid(previous)) return last
        return if (last == null) previous.readBytes()
        else last + "\n--- Sessão anterior ---\n".toByteArray() + previous.readBytes()
    }

    @Synchronized fun clear() {
        Files.deleteIfExists(temp.toPath())
        Files.deleteIfExists(data.toPath())
        Files.deleteIfExists(previous.toPath())
    }
}

/** One producer on IO. Sampling never takes the X11 monitor or waits for the main thread. */
internal class SessionHistory {
    private val samples = java.util.ArrayDeque<String>()
    private val start = System.nanoTime()

    fun sample(stats: String, details: String = ""): ByteArray {
        val elapsed = (System.nanoTime() - start) / 1_000_000
        samples.addLast("+${elapsed}ms $stats")
        if (samples.size > 20) samples.removeFirst()
        // Preserve the latest crash context once, independently of the oldest sample.
        val context = if (details.isEmpty()) "" else "\n" + details.take(2600) + "\n"
        while (true) {
            val bytes = samples.joinToString("\n", context + "\n--- Amostras da sessão ---\n", "\n").toByteArray()
            if (bytes.size <= 12288) return bytes
            samples.removeFirst()
        }
    }
}
