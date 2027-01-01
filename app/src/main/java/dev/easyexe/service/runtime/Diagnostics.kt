package dev.easyexe.service.runtime

import dev.easyexe.BuildConfig

internal enum class TestMode(val label: String) {
    ARM64("ARM64"), INTERPRETER("Interpretador"), DYNAREC("Dynarec"), UNIX("Unix dinâmico"),
    WINE("Wine Lab · versão"), SERVER("wineserver · versão"), PREFIX("Prefixo de teste"),
    PREFIX_DYNAREC("Prefixo Dynarec")
}

/** The export schema cannot contain paths, log entries, process streams or exception messages. */
internal data class Measurement(
    val status: Status,
    val elapsedMs: Long? = null,
    val exit: Int? = null,
    val timeout: Boolean? = null,
    val serverExit: Int? = null,
    val serverTimeout: Boolean? = null,
    val registry: Boolean? = null,
    val serverMs: Long? = null,
    val socketObserved: Boolean? = null,
    val clientStarted: Boolean? = null,
    val stoppedForServer: Boolean = false,
    val winebootFailed: Boolean = false,
    private val serverTrace: String? = null,
    private val clientTrace: String? = null,
) {
    enum class Status(val label: String) {
        PASSED("aprovado"), FAILED("não confirmado"), CANCELLED("cancelado"), ERROR("erro no diagnóstico")
    }

    constructor(result: ProbeResult) : this(
        if (result.passed) Status.PASSED else Status.FAILED,
        result.process.elapsedMs, result.process.exitCode, result.process.timedOut,
        result.serverProcess?.exitCode, result.serverProcess?.timedOut, result.prefixRegistry,
        result.serverProcess?.elapsedMs, result.socketObserved, result.clientStarted, result.process.stoppedForServer,
        result.serverProcess != null && (result.process.wineTrace?.bootFailed == true ||
            "failed to start wineboot" in result.process.stderr),
        result.serverProcess?.let { it.wineTrace?.describe(true, it.exitCode) },
        if (result.clientStarted == true) result.process.wineTrace?.describe(false, result.process.exitCode) else null,
    )

    fun details() = listOfNotNull(serverTrace, clientTrace)

    fun describe(): String = buildString {
        append(if (registry == true && status == Status.FAILED) "parcial · registro presente" else status.label)
        if (serverExit != null) {
            append(" · servidor=$serverExit · $serverMs ms · timeout=$serverTimeout")
            append(" · socket=$socketObserved · registro=$registry")
        }
        if (clientStarted == false) append(" · cliente não iniciado")
        else if (exit != null) append(" · exit=$exit · $elapsedMs ms · timeout=$timeout")
        if (stoppedForServer) append(" · cliente interrompido por falha do servidor")
        if (winebootFailed) append(" · wineboot incompleto")
    }
}

internal class Diagnostics {
    private val measurements = mutableMapOf<TestMode, Measurement>()
    private var hardware: Hardware? = null
    var session: String? = null
    private var editor: String? = null
    var frameStats: String? = null
    private var displayStage: String? = null

    enum class DisplayStage(val label: String) {
        PREPARE("Verificando módulos e editor"),
        CONNECT("Conectando ao X11 local"),
        PROBE("Janela de teste mapeada"),
        BRIDGE("Servidor interno aberto · aguardando Wine"),
        CLIENT("Wine conectado ao socket local"),
        AUTH("Servidor aceitou a sessão X11 do Wine"),
        VISIBLE("Notepad2 mapeado com pixels · confirme a janela no celular"),
        UNAVAILABLE("Consulta da janela X11 falhou"),
    }

    fun display(stage: DisplayStage, attempts: Int, replies: Int): String {
        if (stage == DisplayStage.PREPARE) {
            editor = null
            frameStats = null
        }
        val line = "[X11] ${stage.label} · conexões=$attempts · aceitas=$replies"
        displayStage = line
        return line
    }

    fun recordEditor(result: ProbeResult, connections: Int) {
        val client = result.process
        val native = listOfNotNull(
            if (result.clientStarted == true) client.wineTrace?.nativeStatus(client.exitCode)?.let { "sessão gráfica: $it" } else null,
            result.serverProcess?.let { it.wineTrace?.nativeStatus(it.exitCode) }?.let { "servidor: $it" },
        ).joinToString(" · ")
        editor = native.takeIf { it.isNotEmpty() }?.plus("\n").orEmpty() + "Notepad2 · X11 aceitas=$connections · servidor=${result.serverProcess?.exitCode}" +
            if (result.clientStarted == true) {
                " · explorer=${client.exitCode} · timeout=${client.timedOut} · ${client.elapsedMs} ms" +
                    " · ${client.wineTrace?.graphics()} · documento alterado=${result.documentChanged}"
            } else " · cliente não iniciado"
    }

    fun record(mode: TestMode, measurement: Measurement) {
        if (mode == TestMode.INTERPRETER) resetBox64()
        if (mode == TestMode.DYNAREC) measurements.remove(TestMode.PREFIX_DYNAREC)
        measurements[mode] = measurement
    }

    fun resetBox64() {
        measurements.remove(TestMode.INTERPRETER)
        measurements.remove(TestMode.DYNAREC)
        measurements.remove(TestMode.UNIX)
        resetWine()
    }

    fun resetWine() {
        session = null
        editor = null
        displayStage = null
        frameStats = null
        measurements.remove(TestMode.WINE)
        measurements.remove(TestMode.SERVER)
        measurements.remove(TestMode.PREFIX)
        measurements.remove(TestMode.PREFIX_DYNAREC)
    }

    fun clear() {
        session = null
        editor = null
        displayStage = null
        frameStats = null
        hardware = null
        measurements.clear()
    }

    fun deviceLines(info: Hardware, report: RuntimeReport): List<String> {
        hardware = info
        return listOf(
            "${info.model} · Android ${info.android} · ${abi(report)} · ${info.cpu}",
            "GPU ${info.gpu} · RAM ${info.ramMiB?.let { "$it MiB" } ?: "indisponível"} · " +
                "Livre ${report.freeBytes / 1048576} MiB",
            "Wine Lab ${report.wineLab.version ?: "indisponível"} · servidor ${if (report.wineServerAvailable) "disponível" else "indisponível"}",
            "Box64 ${report.box64.version ?: "indisponível"} · sigaction glibc=${report.wineSignals} · RX=${report.wineGuestRx} · " +
                if (report.prepared) "preparado" else "sem preparação",
        )
    }

    private fun abi(report: RuntimeReport) = report.device.abis.firstOrNull()?.takeIf {
        it in setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64", "riscv64")
    } ?: "ABI indisponível"

    val dynarecPassed get() = measurements[TestMode.DYNAREC]?.status == Measurement.Status.PASSED
    val interpreterPassed get() = measurements[TestMode.INTERPRETER]?.status == Measurement.Status.PASSED

    fun states() = TestMode.entries.associateWith {
        measurements[it]?.describe() ?: "sem teste"
    }

    fun bundle(report: RuntimeReport?, recovered: ByteArray?): ByteArray {
        if (recovered == null) return export(checkNotNull(report))
        if (hardware == null || report == null) return recovered
        return recovered + "\n--- Verificação atual ---\n".toByteArray() + export(report)
    }

    fun export(report: RuntimeReport): ByteArray {
        val info = checkNotNull(hardware) { "Verifique o runtime antes de exportar." }
        return buildString {
            appendLine("EasyExe ${BuildConfig.VERSION_NAME} · Diagnóstico local")
            deviceLines(info, report).forEach { appendLine(it) }
            session?.let { appendLine(it) }
            displayStage?.let { appendLine(it) }
            frameStats?.let { appendLine(it) }
            editor?.let { appendLine(it) }
            states().forEach { (mode, status) ->
                appendLine("${mode.label} · $status")
                measurements[mode]?.details()?.forEach { detail ->
                    appendLine(if (detail.length > 520) detail.take(517) + "..." else detail)
                }
            }
        }.let { text ->
            val bytes = text.toByteArray()
            if (bytes.size <= 4096) bytes else {
                // Keep hardware and editor failure first, truncate only at a UTF-8 boundary.
                val note = "\n[relatório truncado]".toByteArray()
                var end = 4096 - note.size
                while ((bytes[end].toInt() and 0xc0) == 0x80) end--
                bytes.copyOf(end) + note
            }
        }
    }
}
