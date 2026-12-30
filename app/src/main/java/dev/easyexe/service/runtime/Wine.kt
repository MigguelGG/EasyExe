package dev.easyexe.service.runtime

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile

/** Only the exact Debian loader and its Unix dependencies. No arbitrary guest arguments. */
internal class WinePackage(private val directory: File, private val apk: File? = null) {
    companion object {
        const val ID = "dev.easyexe.wine"
        const val VERSION = "10.0~repack-6"
        private val nls = mapOf(
            "l_intl.nls" to DataPack("wine-intl", VERSION, 5546, "87096b8a62c599b259f8479b55d98c433a3a7d702afdb9be0dc71db3a14efb3d"),
            "locale.nls" to DataPack("wine-locale", VERSION, 727610, "22effd14a4e30a164cb9915bb11cea528e22bbbb75e39d7b6b195922518388d7"),
        )
        private val files = mapOf(
            "server" to ("lib/wine/wineserver64" to "fac64b7049b369249d878c38473d6b72081fc3d71e435a5e01e4e4c8c62b33df"),
            "loader" to ("lib/wine/wine64" to "9ee2a1e03236ca651d57bda9b1007c8ccb30542d9a5602596849287ea466b23c"),
            "ntdll" to ("x86_64-unix/ntdll.so" to "e88e88877e74a5f1ef05ee1b64ff323b04802cd1f99bed5dacbb0bc7f94a5f8f"),
            "unwind" to ("libunwind.so.8" to "2da9fe641c4824df74830606e6e6b6642ed9fb530ed7a67c4aff54afa08dfa45"),
            "lzma" to ("liblzma.so.5" to "7ca392e92ebb94b6f8ee094cbd5243185e4452377b94acc657f7ba8c8f9dda2c"),
        )
    }

    private fun native(key: String) = File(directory, "libwine_$key.so")

    val hasServer get() = native("server").exists() && apk != null

    fun verify() {
        for ((key, entry) in files) {
            if (key == "server" && !hasServer) continue // Legacy loader-only APK.
            val file = native(key)
            check(file.isFile && file.canExecute() && file.matchesElf(ElfKind.DYNAMIC_X64) &&
                file.inputStream().use { it.digest() } == entry.second) {
                "Wine Lab · arquivo ausente ou incompatível: ${entry.first}"
            }
        }
    }

    // Each session sees the guest SONAMEs, without copying or changing the installed files.
    suspend fun <T> inSession(cache: File, storage: RuntimeStorage? = null, run: suspend (WineVersion) -> T): T {
        verify()
        val root = Files.createTempDirectory(cache.toPath(), "wine-").toFile()
        try {
            Files.createDirectories(root.resolve("lib/wine").toPath())
            Files.createDirectory(root.resolve("x86_64-unix").toPath())
            if (storage != null) {
                check(hasServer)
                val nlsDir = root.resolve("share/wine/nls")
                Files.createDirectories(nlsDir.toPath())
                Files.createDirectories(root.resolve("share/wine/wine").toPath())
                Files.createSymbolicLink(root.resolve("share/wine/wine/nls").toPath(), nlsDir.toPath())
                ZipFile(checkNotNull(apk)).use { zip ->
                    for ((name, pack) in nls) {
                        val entry = checkNotNull(zip.getEntry("assets/wine/$name")) { "Ausente no Wine Lab: $name" }
                        check(entry.size == pack.bytes) { "Tamanho incorreto: $name" }
                        val installed = storage.installData(pack) { zip.getInputStream(entry) }
                        Files.createSymbolicLink(nlsDir.resolve(name).toPath(), installed.toPath())
                    }
                }
            }
            for ((key, entry) in files) {
                if (key == "server" && !hasServer) continue
                Files.createSymbolicLink(root.resolve(entry.first).toPath(), native(key).toPath())
            }
            return run(WineVersion(root))
        } finally {
            Files.walk(root.toPath()).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }
}

internal class WineVersion(val root: File) : RuntimeBackend {
    val loader = root.resolve("lib/wine/wine64").absolutePath
    val server = root.resolve("lib/wine/wineserver64").absolutePath
    private val interpreter = Box64Probe(false)
    override val label = "Wine Lab · versão"
    override val environment = interpreter.environment + mapOf(
        "BOX64_EASYEXE_WINE" to WinePackage.VERSION,
        "BOX64_LD_LIBRARY_PATH" to root.absolutePath,
        "BOX64_EMULATED_LIBS" to "liblzma.so.5:libunwind.so.8",
        "WINEDLLPATH" to root.absolutePath,
        "WINELOADER" to loader,
        "WINEPREFIX" to root.resolve("prefix").absolutePath,
    )
    override fun accepts(result: ProcessResult) = result.exitCode == 0 &&
        result.stdout == "wine-10.0 (Debian ${WinePackage.VERSION})\n" && interpreter.confirmedMode(result)
}

internal class WineServerVersion(test: WineVersion) : RuntimeBackend {
    override val label = "wineserver · versão"
    override val environment = test.environment
    override fun accepts(result: ProcessResult) = result.exitCode == 0 && result.stdout.isEmpty() &&
        result.stderr.lineSequence().count { it == "Wine 10.0" } == 1 && Box64Probe(false).confirmedMode(result)
}
