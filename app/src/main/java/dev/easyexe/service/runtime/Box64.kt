package dev.easyexe.service.runtime

import java.io.File
import java.util.Properties

/** Paths are resolved from a matching signed package for every operation, never from an Intent. */
internal class Box64Package(directory: File, manifest: Properties) {
    private val engine = File(directory, Component.BOX64.filename)
    private val guest = File(directory, "libeasyexe_x64.so")
    private val unix = File(directory, "libeasyexe_unix.so")
    private val shared = File(directory, "libeasyexe_shared.so")
    private val unixHash = manifest.getProperty("unixSha256")
    private val sharedHash = manifest.getProperty("sharedSha256")
    val hasUnix = unixHash != null || sharedHash != null
    val supportsWine = manifest.getProperty("wineLoader") == "1" && hasUnix
    val supportsWineServer = supportsWine && manifest.getProperty("wineServer") == "1"
    val supportsWineSignals = supportsWineServer && manifest.getProperty("wineSigaction") == "1"
    val supportsWineGuestRx = supportsWineSignals && manifest.getProperty("wineGuestRx") == "1"
    private val version = manifest.getProperty("version")
    private val engineHash = manifest.getProperty("sha256")
    private val guestHash = manifest.getProperty("guestSha256")
    // Keep legacy modules usable for the static test. Bind a new activation to the entire set.
    private val activation = if (hasUnix) {
        "$version/$engineHash/$guestHash/$unixHash/$sharedHash".byteInputStream().digest().toByteArray()
    } else "box64/$version/$engineHash/$guestHash".toByteArray()
    val stamp = DataPack("box64", "1", activation.size.toLong(), activation.inputStream().digest())

    fun prepare(storage: RuntimeStorage) = storage.installData(stamp) { activation.inputStream() }

    fun verify() {
        check(version == VERSION) { "Versão do módulo incompatível." }
        fun validate(file: File, hash: String?, kind: ElfKind) {
            check(file.isFile && file.canExecute()) { "${file.name} ausente ou sem permissão de execução." }
            check(file.matchesElf(kind)) { "ABI ou formato ELF inválido em ${file.name}." }
            check(file.inputStream().use { it.digest() } == hash) { "SHA-256 divergente em ${file.name}." }
        }
        validate(engine, engineHash, ElfKind.HOST)
        validate(guest, guestHash, ElfKind.STATIC_X64)
        if (hasUnix) {
            validate(unix, unixHash, ElfKind.DYNAMIC_X64)
            validate(shared, sharedHash, ElfKind.DYNAMIC_X64)
        }
    }

    fun command() = listOf(engine.absolutePath, guest.absolutePath)

    fun wineCommand(test: WineVersion): List<String> {
        check(supportsWine) { "Atualize o módulo Box64 para testar o carregador Wine." }
        return listOf(engine.absolutePath, test.loader, "--version")
    }

    fun wineServerCommand(test: WineVersion, versionOnly: Boolean): List<String> {
        check(supportsWineServer) { "Atualize o Box64 para testar o servidor." }
        return listOf(engine.absolutePath, test.server) +
            if (versionOnly) listOf("--version") else listOf("-f", "-p0", "-d1")
    }

    fun wineConsoleCommand(test: WineVersion, external: Boolean = false): List<String> {
        check(supportsWineServer)
        return listOf(engine.absolutePath, test.loader, if (external) "C:\\target.exe" else "C:\\ping.exe")
    }

    fun unixCommand(): List<String> {
        check(hasUnix) { "Atualize o módulo Box64 para testar o ELF dinâmico." }
        return listOf(engine.absolutePath, unix.absolutePath, shared.absolutePath)
    }

    companion object {
        const val VERSION = "0.4.4"
        const val ID = "dev.easyexe.box64"
    }
}

internal class Box64Probe(val dynarec: Boolean) : RuntimeBackend {
    override val label = if (dynarec) "Box64 · Dynarec" else "Box64 · Interpretador"
    override val environment = mapOf(
        "BOX64_DYNAREC" to if (dynarec) "1" else "0",
        "BOX64_NORCFILES" to "1",
        "BOX64_DYNACACHE" to "0",
        "BOX64_SYSINFO_CACHED" to "1", // Prevent the optional external lscpu lookup.
        "BOX64_NOBANNER" to "1",
        "BOX64_LOG" to "0",
        "BOX64_TRACE_FILE" to "stderr",
    )

    override fun accepts(result: ProcessResult) = result.exitCode == 37 &&
        result.stdout == "easyexe-x86_64/1\n" && confirmedMode(result)

    fun confirmedMode(result: ProcessResult): Boolean {
        result.wineTrace?.let { return !result.timedOut && it.confirms(dynarec) }
        val lines = result.stderr.lineSequence().toSet()
        return !result.timedOut && !result.stderr.endsWith(" [truncado]") && "EasyExe: fallback" !in lines &&
            ("EasyExe: dispatch arm64" in lines) == dynarec &&
            ("EasyExe: interpreter" in lines) != dynarec
    }
}

internal object UnixProbe : RuntimeBackend {
    private val interpreter = Box64Probe(dynarec = false)
    override val label = "Unix · ELF dinâmico"
    override val environment = interpreter.environment
    override fun accepts(result: ProcessResult) = result.exitCode == 38 &&
        result.stdout == "easyexe-unix/1\n" && interpreter.confirmedMode(result)
}
