package dev.easyexe.service.runtime

import dev.easyexe.BuildConfig

internal enum class TestMode(val label: String) {
    ARM64("ARM64"), INTERPRETER("Interpretador"), DYNAREC("Dynarec"), UNIX("Unix dinâmico"),
    WINE("Wine Lab · versão")
}

/** The export schema cannot contain paths, log entries, process streams or exception messages. */
internal data class Measurement(
    val status: Status,
    val elapsedMs: Long? = null,
    val exit: Int? = null,
    val timeout: Boolean? = null,
) {
    enum class Status(val label: String) {
        PASSED("aprovado"), FAILED("não confirmado"), CANCELLED("cancelado"), ERROR("erro no diagnóstico")
    }

    constructor(result: ProbeResult) : this(
        if (result.passed) Status.PASSED else Status.FAILED,
        result.process.elapsedMs, result.process.exitCode, result.process.timedOut,
    )

    fun describe(): String = buildString {
        append(status.label)
        if (exit != null) append(" · exit=$exit · $elapsedMs ms · timeout=$timeout")
    }
}

internal class Diagnostics {
    private val measurements = mutableMapOf<TestMode, Measurement>()
    private var hardware: Hardware? = null

    fun record(mode: TestMode, measurement: Measurement) {
        if (mode == TestMode.INTERPRETER) resetBox64()
        measurements[mode] = measurement
    }

    fun resetBox64() {
        measurements.remove(TestMode.INTERPRETER)
        measurements.remove(TestMode.DYNAREC)
        measurements.remove(TestMode.UNIX)
        measurements.remove(TestMode.WINE)
    }

    fun clear() {
        hardware = null
        measurements.clear()
    }

    fun deviceLines(info: Hardware, report: RuntimeReport): List<String> {
        hardware = info
        return listOf(
            "${info.model} · Android ${info.android} · ${abi(report)} · ${info.cpu}",
            "GPU ${info.gpu} · RAM ${info.ramMiB?.let { "$it MiB" } ?: "indisponível"} · " +
                "Livre ${report.freeBytes / 1048576} MiB",
            "Wine Lab ${report.wineLab.version ?: "indisponível"} · somente carregador",
            "Box64 ${report.box64.version ?: "indisponível"} · " +
                if (report.prepared) "preparado" else "sem preparação",
        )
    }

    private fun abi(report: RuntimeReport) = report.device.abis.firstOrNull()?.takeIf {
        it in setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64", "riscv64")
    } ?: "ABI indisponível"

    val interpreterPassed get() = measurements[TestMode.INTERPRETER]?.status == Measurement.Status.PASSED

    fun states() = TestMode.entries.associateWith {
        measurements[it]?.describe() ?: "sem teste"
    }

    fun export(report: RuntimeReport): ByteArray {
        val info = checkNotNull(hardware) { "Verifique o runtime antes de exportar." }
        return buildString {
            appendLine("EasyExe ${BuildConfig.VERSION_NAME} · Diagnóstico local")
            deviceLines(info, report).forEach { appendLine(it) }
            states().forEach { (mode, status) -> appendLine("${mode.label} · $status") }
        }.toByteArray().also { check(it.size <= 4096) { "Relatório excede 4 KiB." } }
    }
}
