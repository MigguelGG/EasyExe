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

    @Synchronized fun save(snapshot: ByteArray) {
        require(snapshot.size in 1..4096)
        Files.deleteIfExists(temp.toPath())
        try {
            temp.outputStream().use {
                it.write(snapshot)
                it.fd.sync()
            }
            Files.move(temp.toPath(), data.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    @Synchronized fun read(): ByteArray? {
        if (!Files.isRegularFile(data.toPath(), NOFOLLOW_LINKS) || data.length() !in 1..4096) return null
        return data.readBytes()
    }

    @Synchronized fun clear() {
        Files.deleteIfExists(temp.toPath())
        Files.deleteIfExists(data.toPath())
    }
}
