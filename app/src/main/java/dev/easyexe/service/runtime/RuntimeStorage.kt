package dev.easyexe.service.runtime

import java.io.File
import java.io.InputStream
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest

internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

internal data class DataPack(val name: String, val version: String, val bytes: Long, val sha256: String) {
    init {
        require(name.matches(Regex("[a-z][a-z0-9_-]{0,48}")))
        require(version.isNotBlank() && bytes > 0 && sha256.matches(Regex("[0-9a-f]{64}")))
    }
}

/** Android runs native programs only from installed APKs. Guest files stay non-executable. */
internal class RuntimeStorage(
    private val shared: File,
    private val cache: File,
    private val available: (File) -> Long = { it.usableSpace },
) {
    private val reserve = 8L * 1024 * 1024

    fun freeBytes() = available(shared.parentFile!!)
    fun hasRemovableFiles() = listOf(shared, cache).any { directory ->
        val path = directory.toPath()
        Files.isSymbolicLink(path) || (Files.isDirectory(path, NOFOLLOW_LINKS) &&
            Files.newDirectoryStream(path).use { it.iterator().hasNext() })
    }

    private fun privateDirectory(directory: File): File {
        val path = directory.toPath()
        check(!Files.isSymbolicLink(path)) { "Diretório do runtime inválido." }
        return Files.createDirectories(path).toFile()
    }

    fun hasGraphics() = Files.isRegularFile(shared.resolve("graphics32/Notepad2.zip").toPath(), NOFOLLOW_LINKS)

    fun graphicsDirectory() = privateDirectory(shared).resolve("graphics32")

    fun startSession(): File {
        check(freeBytes() >= reserve) { "Pouco espaço para o diagnóstico. Libere ao menos 8 MiB." }
        return privateDirectory(cache)
    }

    // The caller supplies metadata from a trusted catalog and a streaming source.
    fun checkSpace(packs: Collection<DataPack>, temporaryBytes: Long) {
        val missing = packs.filterNot(::contains).sumOf { it.bytes }
        check(freeBytes() - reserve >= missing + temporaryBytes) { "Espaço insuficiente para o Wine Lab." }
    }

    fun contains(pack: DataPack): Boolean {
        val file = File(shared, pack.name)
        return Files.isDirectory(shared.toPath(), NOFOLLOW_LINKS) &&
            Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.length() == pack.bytes &&
            file.inputStream().use { it.digest() } == pack.sha256
    }

    fun installData(pack: DataPack, open: () -> InputStream): File {
        val target = File(shared, pack.name)
        if (contains(pack)) return target
        check(freeBytes() - reserve >= pack.bytes) { "Espaço insuficiente para ${pack.name}." }
        privateDirectory(shared)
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

    // This dedicated diagnostic prefix never shares paths with the imported targets.
    private val lab = File(shared.parentFile, "wine10")
    suspend fun <T> withWineHome(dynarec: Boolean = false, run: suspend (File, File) -> T): T {
        check(freeBytes() >= reserve) { "Pouco espaço para o prefixo de teste." }
        privateDirectory(lab)
        return session(privateDirectory(lab.resolve(if (dynarec) "d" else "p")), run)
    }

    suspend fun <T> withProgramHome(program: WindowsProgram, run: suspend (File, File) -> T): T {
        check(freeBytes() >= reserve) { "Pouco espaço para o console." }
        return session(privateDirectory(program.directory.resolve("wine64")), run)
    }

    suspend fun <T> withEditorHome(
        program: WindowsProgram,
        recover: suspend (File, File) -> Unit,
        run: suspend (File, File) -> T,
    ): T {
        check(freeBytes() >= reserve + 16L * 1024 * 1024) { "Pouco espaço para o editor." }
        return session(privateDirectory(program.directory.resolve("editor32")), run, recover)
    }

    // Wine 10 server/request.c holds an exclusive fcntl lock on byte zero.
    // Never unlink a live socket, including after Android killed the previous UI.
    internal fun serverLocked(tmp: File): Boolean {
        if (!Files.isDirectory(tmp.toPath(), NOFOLLOW_LINKS)) return false
        for (base in tmp.listFiles().orEmpty()) {
            if (!base.name.startsWith("wine-") || !Files.isDirectory(base.toPath(), NOFOLLOW_LINKS)) continue
            for (dir in base.listFiles().orEmpty()) {
                if (!dir.name.startsWith("server-") || !Files.isDirectory(dir.toPath(), NOFOLLOW_LINKS)) continue
                val file = dir.resolve("lock").toPath()
                if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) continue
                java.nio.channels.FileChannel.open(file, java.nio.file.StandardOpenOption.WRITE, NOFOLLOW_LINKS).use {
                    val lock = try { it.tryLock(0L, 1L, false) }
                        catch (_: java.nio.channels.OverlappingFileLockException) { null }
                    if (lock == null) return true
                    lock.release()
                }
            }
        }
        return false
    }

    private suspend fun <T> session(
        prefix: File, run: suspend (File, File) -> T, recover: (suspend (File, File) -> Unit)? = null,
    ): T {
        val marker = prefix.resolve("wineserver")
        if (Files.exists(marker.toPath(), NOFOLLOW_LINKS)) {
            check(Files.isRegularFile(marker.toPath(), NOFOLLOW_LINKS) && marker.length() == 11L &&
                marker.readText().matches(Regex("wine-[a-zA-Z0-9]{6}"))) { "Remova o prefixo de teste inválido." }
        }
        // AF_UNIX has a 108-byte path limit. Keep UUIDs out of the socket path.
        val tmp = if (prefix.parentFile == lab) lab.resolve("t") else shared.parentFile!!.resolve("wt")
        if (serverLocked(tmp)) {
            if (Files.isRegularFile(marker.toPath(), NOFOLLOW_LINKS)) recover?.invoke(prefix, tmp)
            check(!serverLocked(tmp)) { "Wine ainda usa o socket da sessão anterior. Prefixo preservado." }
        }
        removeDirectories(listOf(tmp))
        privateDirectory(tmp)
        try {
            return run(prefix, tmp)
        } finally {
            if (!serverLocked(tmp)) removeDirectories(listOf(tmp))
        }
    }

    fun hasLabPrefix() = Files.exists(lab.toPath(), NOFOLLOW_LINKS)
    fun removeLabPrefix() = removeDirectories(listOf(lab))
    fun clearOptionalData() = removeDirectories(listOf(shared, cache))

    private fun removeDirectories(directories: List<File>) {
        for (dir in directories) {
            val root = dir.toPath()
            if (!Files.exists(root, NOFOLLOW_LINKS)) continue
            // Post-order deletion uses memory proportional to nesting depth and never follows links.
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    Files.deleteIfExists(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                    if (exc != null) throw exc
                    Files.deleteIfExists(dir)
                    return FileVisitResult.CONTINUE
                }
            })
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
