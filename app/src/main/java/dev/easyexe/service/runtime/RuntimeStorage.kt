package dev.easyexe.service.runtime

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest

internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

internal data class DataPack(val name: String, val version: String, val bytes: Long, val sha256: String) {
    init {
        require(name.matches(Regex("[a-z][a-z0-9_-]{0,48}")))
        require(version.isNotBlank() && bytes > 0 && sha256.matches(Regex("[0-9a-f]{64}")))
    }
}

/** Non-executable data only. Native programs always come from the installed APK. */
internal class RuntimeStorage(
    private val shared: File,
    private val cache: File,
    private val available: (File) -> Long = { it.usableSpace },
) {
    private val reserve = 8L * 1024 * 1024

    fun freeBytes() = available(shared.parentFile!!)
    fun hasRemovableFiles() = listOf(shared, cache).any { it.list()?.isNotEmpty() == true }

    fun startSession(): File {
        check(freeBytes() >= reserve) { "Pouco espaço para o diagnóstico. Libere ao menos 8 MiB." }
        return Files.createDirectories(cache.toPath()).toFile()
    }

    // The caller supplies metadata from a trusted catalog and a streaming source.
    // Never unpack executables here or copy these files into individual prefixes.
    fun contains(pack: DataPack): Boolean {
        val file = File(shared, pack.name)
        return file.isFile && file.length() == pack.bytes &&
            file.inputStream().use { it.digest() } == pack.sha256
    }

    fun installData(pack: DataPack, open: () -> InputStream): File {
        val target = File(shared, pack.name)
        if (contains(pack)) return target
        check(freeBytes() - reserve >= pack.bytes) { "Espaço insuficiente para ${pack.name}." }
        Files.createDirectories(shared.toPath())
        val temp = File.createTempFile("pack-", ".part", shared)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            open().use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var remaining = pack.bytes
                    while (remaining > 0) {
                        val n = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                        check(n > 0) { "Componente incompleto." }
                        output.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        remaining -= n
                    }
                    check(input.read() == -1 && digest.digest().hex() == pack.sha256) {
                        "Falha de integridade em ${pack.name} ${pack.version}."
                    }
                    output.fd.sync()
                }
            }
            Files.move(temp.toPath(), target.toPath(), ATOMIC_MOVE)
            return target
        } finally {
            temp.delete()
        }
    }

    fun clearOptionalData() {
        for (dir in listOf(shared, cache)) {
            // Files.walk does not follow symbolic links by default.
            if (dir.exists()) Files.walk(dir.toPath()).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }
}

internal fun InputStream.digest(): String {
    val md = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        md.update(buffer, 0, count)
    }
    return md.digest().hex()
}
