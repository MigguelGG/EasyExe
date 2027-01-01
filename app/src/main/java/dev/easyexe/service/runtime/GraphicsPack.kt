package dev.easyexe.service.runtime

import dev.easyexe.data.Library
import dev.easyexe.data.TargetRepository
import java.util.zip.ZipFile
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.zip.ZipInputStream

/** The signed app supplies this catalogue. Never trust names, sizes or hashes from the ZIP. */
internal class GraphicsPack(catalog: InputStream) {
    private val entries = catalog.bufferedReader().useLines { lines ->
        lines.map { line ->
            val (hash, size, name) = line.split(' ')
            require(name.matches(Regex("[A-Za-z0-9_.-]+")) && !name.startsWith("."))
            name to DataPack("graphics", "1", size.toLong(), hash)
        }.toMap()
    }

    fun verify(root: File) {
        check(Files.isDirectory(root.toPath(), NOFOLLOW_LINKS)) { "Importe o ZIP gráfico 0.3.2." }
        entries.forEach { (name, pack) ->
            val file = root.resolve(name)
            check(Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.length() == pack.bytes &&
                file.inputStream().use { it.digest() } == pack.sha256) { "Componente gráfico inválido: $name" }
        }
    }

    fun install(root: File, storage: RuntimeStorage, open: () -> InputStream) {
        if (root.exists()) {
            check(storage.hasGraphics()) { "Pacote antigo. Limpe dados opcionais e importe o novo ZIP gráfico." }
            return verify(root)
        }
        check(storage.freeBytes() >= entries.values.sumOf { it.bytes } + 48L * 1024 * 1024) {
            "Espaço insuficiente. Reserve 165 MiB para gráficos e prefixo."
        }
        val stage = Files.createTempDirectory(root.parentFile!!.toPath(), "x11-").toFile()
        try {
            ZipInputStream(open().buffered()).use { zip ->
                val remaining = entries.toMutableMap()
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val pack = checkNotNull(remaining.remove(entry.name)) { "Item inesperado no ZIP gráfico." }
                    val file = stage.resolve(entry.name)
                    file.outputStream().use { out ->
                        val buffer = ByteArray(32768)
                        var left = pack.bytes
                        while (left > 0) {
                            val n = zip.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                            check(n > 0) { "Arquivo gráfico incompleto." }
                            out.write(buffer, 0, n)
                            left -= n
                        }
                        check(zip.read() == -1) { "Arquivo gráfico grande demais." }
                    }
                    check(file.setReadOnly())
                }
                check(remaining.isEmpty()) { "ZIP gráfico incompleto." }
            }
            verify(stage)
            Files.move(stage.toPath(), root.toPath(), ATOMIC_MOVE)
        } finally {
            // Only flat catalogue entries are allowed in the staging directory.
            stage.listFiles()?.forEach { it.delete() }
            stage.delete()
        }
    }

    fun registerEditor(root: File, repository: TargetRepository, library: Library): Pair<Library, String> {
        val existing = library.targets.firstOrNull { item ->
            val file = File(item.path)
            file.extension == "exe" && file.length() == 919552L &&
                Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) &&
                file.inputStream().use { it.digest() } == WindowsProgram.NOTEPAD_SHA
        }
        if (existing != null) return library to existing.id
        val original = root.resolve("Notepad2.zip")
        check(Files.isRegularFile(original.toPath(), NOFOLLOW_LINKS) &&
            original.inputStream().use { it.digest() } == entries.getValue(original.name).sha256) {
            "Reimporte o ZIP gráfico com Notepad2."
        }
        return ZipFile(original).use { zip ->
            val entry = checkNotNull(zip.getEntry("Notepad2.exe"))
            check(entry.size == 919552L && zip.getInputStream(entry).use { it.digest() } == WindowsProgram.NOTEPAD_SHA)
            val updated = repository.importFile("Notepad2.exe") { zip.getInputStream(entry) }
            updated to updated.targets.first().id
        }
    }

    fun mount(root: File, wine: WineVersion): WineVersion {
        verify(root)
        val guests = wine.guests.toMutableMap()
        for (name in entries.keys) {
            val file = root.resolve(name)
            val target = when {
                name.endsWith(".nls") -> "share/wine/nls/$name"
                file.extension in setOf("exe", "dll", "drv") -> {
                    guests[name] = file
                    "x86_64-windows/$name"
                }
                name.endsWith(".so") && name != "compat.so" -> "x86_64-unix/$name"
                else -> continue
            }
            Files.createSymbolicLink(wine.root.resolve(target).toPath(), file.toPath())
        }
        return WineVersion(wine.root, guests)
    }
}

internal class GraphicsSession(val root: File, private val display: Int, private val cookie: ByteArray,
    val trace: EditorTrace = EditorTrace()) {
    fun environment(wine: WineVersion, temp: File): Map<String, String> {
        val authority = temp.resolve("Xauthority")
        require(cookie.size == 16 && display in 1..59535)
        DataOutputStream(authority.outputStream()).use { out ->
            out.writeShort(65535) // FamilyWild, one session-specific display.
            for (field in listOf(byteArrayOf(), display.toString().toByteArray(),
                "MIT-MAGIC-COOKIE-1".toByteArray(), cookie)) {
                out.writeShort(field.size)
                out.write(field)
            }
        }
        val fonts = Files.createDirectory(temp.resolve("fonts").toPath())
        Files.createSymbolicLink(fonts.resolve("DejaVuSans.ttf"), root.resolve("DejaVuSans.ttf").toPath())
        val config = temp.resolve("fonts.conf")
        config.writeText("<fontconfig><dir>$fonts</dir><cachedir>$temp/cache</cachedir></fontconfig>")
        return mapOf(
            "DISPLAY" to ":$display", "XAUTHORITY" to authority.path,
            "FONTCONFIG_FILE" to config.path,
            // Never pick up desktop cursor themes on the host that are absent on Android.
            "XCURSOR_PATH" to Files.createDirectory(temp.resolve("icons").toPath()).toString(),
            "BOX64_LD_LIBRARY_PATH" to "${wine.root}:$root",
            "BOX64_LD_PRELOAD" to root.resolve("compat.so").path,
        )
    }

    fun seed(prefix: File) {
        val drive = prefix.resolve("drive_c")
        val marker = prefix.resolve(".update-timestamp")
        if (!Files.exists(marker.toPath(), NOFOLLOW_LINKS)) {
            for (name in listOf("system.reg", "user.reg", "userdef.reg")) {
                val file = prefix.resolve(name)
                if (!Files.exists(file.toPath(), NOFOLLOW_LINKS)) {
                    root.resolve(name).copyTo(file)
                    check(file.setWritable(true, true))
                }
            }
            root.resolve("timestamp").copyTo(marker)
        }
        for (file in listOf(marker, prefix.resolve("system.reg"), prefix.resolve("user.reg"), prefix.resolve("userdef.reg"))) {
            check(Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) { "Registro gráfico inválido." }
        }
        var dir = drive
        for (name in listOf("users", "easyexe", "AppData", "Local", "Temp")) {
            dir = dir.resolve(name)
            if (!Files.exists(dir.toPath(), NOFOLLOW_LINKS)) Files.createDirectory(dir.toPath())
            check(Files.isDirectory(dir.toPath(), NOFOLLOW_LINKS))
        }
        val text = drive.resolve("editor.txt")
        if (!Files.exists(text.toPath(), NOFOLLOW_LINKS)) Files.write(text.toPath(), "texto\n".toByteArray(),
            java.nio.file.StandardOpenOption.CREATE_NEW)
    }

    fun fingerprint(prefix: File): String {
        val file = prefix.resolve("drive_c/editor.txt")
        check(Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.length() <= 8L * 1024 * 1024) {
            "editor.txt ausente, redirecionado ou acima de 8 MiB."
        }
        return file.inputStream().use { it.digest() }
    }
}
