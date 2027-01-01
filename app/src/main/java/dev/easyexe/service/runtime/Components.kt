package dev.easyexe.service.runtime

import java.io.DataInputStream
import java.io.File

enum class Component(val label: String, val filename: String) {
    PROBE("Diagnóstico ARM64", "libeasyexe_probe.so"),
    WINE("Wine", "libeasyexe_wine.so"),
    BOX64("Box64", "libeasyexe_box64.so"),
    FEX("FEX", "libeasyexe_fex.so"),
    DISPLAY("Servidor gráfico", "libeasyexe_display.so"),
    RENDERER("Backend gráfico", "libeasyexe_renderer.so"),
}

data class Device(val abis: List<String>, val is64Bit: Boolean) {
    val supportsArm64 get() = is64Bit && abis.firstOrNull() == "arm64-v8a"
}

internal data class NativeSpec(val version: String, val sha256: String)

data class ComponentStatus(val version: String? = null, val issue: String? = null) {
    val verified get() = version != null && issue == null
}

data class RuntimeReport(
    val device: Device,
    val components: Map<Component, ComponentStatus>,
    val freeBytes: Long,
    val removable: Boolean,
    val prepared: Boolean = false,
    val interpreterApproved: Boolean = false,
    val unixAvailable: Boolean = false,
    val wineLab: ComponentStatus = ComponentStatus(),
    val wineSupported: Boolean = false,
    val wineServerAvailable: Boolean = false,
    val labPrefix: Boolean = false,
    val wineSignals: Boolean = false,
    val wineGuestRx: Boolean = false,
    val graphicsInstalled: Boolean = false,
) {
    val box64 get() = components.getValue(Component.BOX64)
    val probe get() = components.getValue(Component.PROBE)
    val missingForWindows: List<String> get() = buildList {
        if (!components.getValue(Component.WINE).verified) add("Wine")
        if (!components.getValue(Component.FEX).verified) {
            add(if (box64.verified) "Tradutor Windows (Box64 só para diagnóstico)" else "Box64 ou FEX")
        }
        for (kind in listOf(Component.DISPLAY, Component.RENDERER)) {
            if (!components.getValue(kind).verified) add(kind.label)
        }
    }
}

/** Only files installed by Android and described by the signed package are candidates. */
internal class NativeCatalog(
    private val directory: File?,
    private val device: Device,
    private val specs: () -> Map<Component, NativeSpec>,
) {
    fun file(kind: Component) = File(checkNotNull(directory), kind.filename)

    fun inspect(): Map<Component, ComponentStatus> {
        val expected = runCatching(specs).getOrDefault(emptyMap())
        return Component.entries.associateWith { kind ->
            val spec = expected[kind]
            val binary = directory?.let { file(kind) }
            val issue = when {
                kind == Component.PROBE && !device.supportsArm64 -> "Requer processo ARM64."
                binary == null || !binary.isFile -> "Ausente"
                spec == null || spec.version.isBlank() -> "Sem versão confiável no APK."
                kind == Component.PROBE && spec.version != Arm64Probe.version -> "Versão incompatível."
                !device.supportsArm64 -> "ABI incompatível."
                !binary.canExecute() -> "Execução indisponível no diretório nativo."
                else -> runCatching {
                    when {
                        !binary.matchesElf() -> "ELF ARM64 inválido."
                        binary.inputStream().use { it.digest() } != spec.sha256 -> "SHA-256 divergente."
                        else -> null
                    }
                }.getOrElse { "Falha ao verificar o binário: ${it.message}" }
            }
            if (issue == null) ComponentStatus(version = spec?.version) else ComponentStatus(issue = issue)
        }
    }

}

// ELF64 little endian. Executable x86-64 guest or position-independent ARM64 host.
internal enum class ElfKind(val type: Byte, val machine: Byte) {
    HOST(3, 0xb7.toByte()), STATIC_X64(2, 62), DYNAMIC_X64(3, 62)
}

internal fun File.matchesElf(kind: ElfKind = ElfKind.HOST): Boolean {
    if (length() < 64) return false
    val header = ByteArray(20)
    DataInputStream(inputStream()).use { it.readFully(header) }
    val type = byteArrayOf(kind.type, 0, kind.machine, 0)
    return header.copyOfRange(0, 7).contentEquals(byteArrayOf(127, 69, 76, 70, 2, 1, 1)) &&
        header.copyOfRange(16, 20).contentEquals(type)
}
