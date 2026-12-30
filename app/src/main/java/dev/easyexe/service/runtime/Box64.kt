package dev.easyexe.service.runtime

import java.io.File
import java.util.Properties

/** Paths are resolved from a matching signed package for every operation, never from an Intent. */
internal class Box64Package(directory: File, manifest: Properties) {
    private val engine = File(directory, Component.BOX64.filename)
    private val guest = File(directory, "libeasyexe_x64.so")
    private val version = manifest.getProperty("version")
    private val engineHash = manifest.getProperty("sha256")
    private val guestHash = manifest.getProperty("guestSha256")
    private val activation = "box64/$version/$engineHash/$guestHash".toByteArray()
    val stamp = DataPack("box64", "1", activation.size.toLong(), activation.inputStream().digest())

    fun prepare(storage: RuntimeStorage) = storage.installData(stamp) { activation.inputStream() }

    fun verify() {
        check(version == VERSION) { "Versão do módulo incompatível." }
        fun validate(file: File, hash: String?, x64: Boolean) {
            check(file.isFile && file.canExecute()) { "${file.name} ausente ou sem permissão de execução." }
            check(file.matchesElf(x64)) { "ABI ou formato ELF inválido em ${file.name}." }
            check(file.inputStream().use { it.digest() } == hash) { "SHA-256 divergente em ${file.name}." }
        }
        validate(engine, engineHash, false)
        validate(guest, guestHash, true)
    }

    fun command() = listOf(engine.absolutePath, guest.absolutePath)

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

    override fun accepts(result: ProcessResult): Boolean {
        val lines = result.stderr.lineSequence().toSet()
        return !result.timedOut && result.exitCode == 37 && result.stdout == "easyexe-x86_64/1\n" &&
            !result.stderr.endsWith(" [truncado]") && "EasyExe: fallback" !in lines &&
            ("EasyExe: dispatch arm64" in lines) == dynarec &&
            ("EasyExe: interpreter" in lines) != dynarec
    }
}
