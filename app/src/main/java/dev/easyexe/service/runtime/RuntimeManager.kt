package dev.easyexe.service.runtime

import dev.easyexe.data.Event
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream

/** A backend defines its prerequisites and protocol. It never receives a shell command from the UI. */
internal interface RuntimeBackend {
    val requires: Set<Component>
    fun command(catalog: NativeCatalog): List<String>
    fun accepts(result: ProcessResult): Boolean
}

internal object Arm64Probe : RuntimeBackend {
    const val version = "1"
    override val requires = setOf(Component.PROBE)
    override fun command(catalog: NativeCatalog) = listOf(catalog.file(Component.PROBE).absolutePath)
    override fun accepts(result: ProcessResult) = !result.timedOut && result.exitCode == 42 &&
        result.stdout == "easyexe-probe/$version arm64-v8a\n" &&
        result.stderr == "easyexe-probe: stderr ok\n"
}

data class ProbeResult(val passed: Boolean, val summary: String, val events: List<Event>)

internal class RuntimeManager(
    private val device: Device,
    private val catalog: NativeCatalog,
    private val storage: RuntimeStorage,
    private val runner: ProcessRunner = ProcessRunner(),
) {
    private val mutex = Mutex()

    suspend fun inspect(): RuntimeReport = withContext(Dispatchers.IO) {
        RuntimeReport(device, catalog.inspect(), storage.freeBytes(), storage.hasRemovableFiles())
    }

    suspend fun clearOptionalData() = mutex.withLock {
        withContext(Dispatchers.IO) { storage.clearOptionalData() }
    }

    suspend fun installData(pack: DataPack, open: () -> InputStream) = mutex.withLock {
        withContext(Dispatchers.IO) { storage.installData(pack, open) }
    }

    private suspend fun execute(backend: RuntimeBackend): ProcessResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val components = catalog.inspect()
            backend.requires.forEach { kind ->
                val status = components.getValue(kind)
                check(status.verified) { "${kind.label}: ${status.issue}" }
            }
            runner.run(backend.command(catalog), storage.startSession())
        }
    }

    suspend fun runProbe(): ProbeResult {
        val result = execute(Arm64Probe)
        val passed = Arm64Probe.accepts(result)
        val summary = when {
            result.timedOut -> "ARM64 · Tempo limite excedido"
            passed -> "ARM64 · Teste aprovado"
            else -> "ARM64 · Saída inesperada"
        }
        val events = buildList {
            fun stream(channel: String, value: String) {
                value.trimEnd().lineSequence().filter { it.isNotEmpty() }.take(10).forEach {
                    add(Event("[ARM64][$channel] $it", error = !passed && channel == "stderr"))
                }
            }
            stream("stdout", result.stdout)
            stream("stderr", result.stderr)
            add(Event(summary, exitCode = result.exitCode, error = !passed))
        }
        return ProbeResult(passed, "$summary · exit=${result.exitCode}", events)
    }
}
