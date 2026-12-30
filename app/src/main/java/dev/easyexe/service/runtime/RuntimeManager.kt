package dev.easyexe.service.runtime

import dev.easyexe.data.Event
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream

/** Each backend defines its protocol. Commands are built from verified packages only. */
internal interface RuntimeBackend {
    val label: String
    val environment: Map<String, String> get() = emptyMap()
    fun accepts(result: ProcessResult): Boolean
}

internal object Arm64Probe : RuntimeBackend {
    const val version = "1"
    override val label = "ARM64"
    override fun accepts(result: ProcessResult) = !result.timedOut && result.exitCode == 42 &&
        result.stdout == "easyexe-probe/$version arm64-v8a\n" &&
        result.stderr == "easyexe-probe: stderr ok\n"
}

internal data class ProbeResult(
    val passed: Boolean,
    val summary: String,
    val events: List<Event>,
    val process: ProcessResult,
)

internal class RuntimeManager(
    private val device: Device,
    private val catalog: NativeCatalog,
    private val storage: RuntimeStorage,
    private val runner: ProcessRunner = ProcessRunner(),
    private val discoverBox64: () -> Box64Package = { error("Módulo ausente.") },
) {
    private val mutex = Mutex()
    private var interpreted: DataPack? = null

    private fun verifiedModule(): Box64Package {
        check(device.supportsArm64) { "Box64 requer Android ARM64." }
        return discoverBox64().also { it.verify() }
    }

    suspend fun inspect(): RuntimeReport = mutex.withLock {
        withContext(Dispatchers.IO) {
            var prepared = false
            var unixAvailable = false
            val box64 = try {
                val module = verifiedModule()
                prepared = storage.contains(module.stamp)
                if (!prepared || interpreted != module.stamp) interpreted = null
                unixAvailable = module.hasUnix
                ComponentStatus(Box64Package.VERSION)
            } catch (e: Exception) {
                interpreted = null
                ComponentStatus(issue = e.message ?: "Módulo indisponível.")
            }
            RuntimeReport(device, catalog.inspect() + (Component.BOX64 to box64),
                storage.freeBytes(), storage.hasRemovableFiles(), prepared, interpreted != null, unixAvailable)
        }
    }

    suspend fun prepareBox64() = mutex.withLock {
        withContext(Dispatchers.IO) {
            interpreted = null
            verifiedModule().prepare(storage)
            Unit
        }
    }

    suspend fun clearOptionalData() = mutex.withLock {
        interpreted = null
        withContext(Dispatchers.IO) { storage.clearOptionalData() }
    }

    suspend fun installData(pack: DataPack, open: () -> InputStream) = mutex.withLock {
        withContext(Dispatchers.IO) { storage.installData(pack, open) }
    }

    suspend fun runProbe(): ProbeResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val status = catalog.inspect().getValue(Component.PROBE)
            check(status.verified) { "ARM64: ${status.issue}" }
            execute(Arm64Probe, listOf(catalog.file(Component.PROBE).absolutePath))
        }
    }

    suspend fun runBox64(dynarec: Boolean) = runGuest(Box64Probe(dynarec))

    suspend fun runUnix() = runGuest(UnixProbe)

    private suspend fun runGuest(backend: RuntimeBackend): ProbeResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val baseline = backend is Box64Probe && !backend.dynarec
            if (baseline) interpreted = null
            val module = verifiedModule()
            check(storage.contains(module.stamp)) { "Prepare o módulo Box64 primeiro." }
            check(baseline || interpreted == module.stamp) { "Valide o interpretador nesta sessão." }
            val command = if (backend === UnixProbe) module.unixCommand() else module.command()
            val result = execute(backend, command)
            if (baseline && result.passed) interpreted = module.stamp
            result
        }
    }

    private suspend fun execute(backend: RuntimeBackend, command: List<String>): ProbeResult {
        val result = runner.run(command, storage.startSession(), backend.environment)
        val passed = backend.accepts(result)
        val status = when {
            result.timedOut -> "Tempo limite excedido"
            passed -> "Teste aprovado"
            else -> "Saída ou modo não confirmado"
        }
        val summary = "${backend.label} · $status · ${result.elapsedMs} ms · timeout=${result.timedOut}"
        val events = buildList {
            fun stream(channel: String, value: String) {
                value.trimEnd().lineSequence().filter { it.isNotEmpty() }.take(16).forEach {
                    add(Event("[${backend.label}][$channel] $it", error = !passed && channel == "stderr"))
                }
            }
            stream("stdout", result.stdout)
            stream("stderr", result.stderr)
            add(Event(summary, exitCode = result.exitCode, error = !passed))
        }
        return ProbeResult(passed, "$summary · exit=${result.exitCode}", events, result)
    }
}
