package dev.easyexe.service.runtime

import java.io.File
import java.nio.file.Files

/** Only the exact Debian loader and its Unix dependencies. No arbitrary guest arguments. */
internal class WinePackage(private val directory: File) {
    companion object {
        const val ID = "dev.easyexe.wine"
        const val VERSION = "10.0~repack-6"
        private val files = mapOf(
            "loader" to ("wine64" to "9ee2a1e03236ca651d57bda9b1007c8ccb30542d9a5602596849287ea466b23c"),
            "ntdll" to ("x86_64-unix/ntdll.so" to "e88e88877e74a5f1ef05ee1b64ff323b04802cd1f99bed5dacbb0bc7f94a5f8f"),
            "unwind" to ("libunwind.so.8" to "2da9fe641c4824df74830606e6e6b6642ed9fb530ed7a67c4aff54afa08dfa45"),
            "lzma" to ("liblzma.so.5" to "7ca392e92ebb94b6f8ee094cbd5243185e4452377b94acc657f7ba8c8f9dda2c"),
        )
    }

    private fun native(key: String) = File(directory, "libwine_$key.so")

    fun verify() {
        for ((key, entry) in files) {
            val file = native(key)
            check(file.isFile && file.canExecute() && file.matchesElf(ElfKind.DYNAMIC_X64) &&
                file.inputStream().use { it.digest() } == entry.second) {
                "Wine Lab · arquivo ausente ou incompatível: ${entry.first}"
            }
        }
    }

    // Each session sees the guest SONAMEs, without copying or changing the installed files.
    suspend fun <T> inSession(cache: File, run: suspend (WineVersion) -> T): T {
        verify()
        val root = Files.createTempDirectory(cache.toPath(), "wine-").toFile()
        try {
            Files.createDirectory(root.resolve("x86_64-unix").toPath())
            for ((key, entry) in files) {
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
    val loader = root.resolve("wine64").absolutePath
    private val interpreter = Box64Probe(false)
    override val label = "Wine Lab · versão"
    override val environment = interpreter.environment + mapOf(
        "BOX64_LD_LIBRARY_PATH" to root.absolutePath,
        "BOX64_EMULATED_LIBS" to "liblzma.so.5:libunwind.so.8",
        "WINEDLLPATH" to root.absolutePath,
        "WINELOADER" to loader,
        "WINEPREFIX" to root.resolve("prefix").absolutePath,
    )
    override fun accepts(result: ProcessResult) = result.exitCode == 0 &&
        result.stdout == "wine-10.0 (Debian ${WinePackage.VERSION})\n" && interpreter.confirmedMode(result)
}
