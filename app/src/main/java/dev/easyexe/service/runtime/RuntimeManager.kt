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
    val serverProcess: ProcessResult? = null,
    val prefixRegistry: Boolean? = null,
    val socketObserved: Boolean? = null,
    val clientStarted: Boolean? = null,
    val documentChanged: Boolean? = null,
)

internal class RuntimeManager(
    private val device: Device,
    private val catalog: NativeCatalog,
    private val storage: RuntimeStorage,
    private val runner: ProcessRunner = ProcessRunner(),
    private val discoverWine: () -> WinePackage = { error("Wine Lab ausente.") },
    private val discoverBox64: () -> Box64Package = { error("Módulo ausente.") },
) {
    private val mutex = Mutex()
    private var interpreted: DataPack? = null
    private var dynarecChecked: DataPack? = null

    private fun verifiedModule(): Box64Package {
        check(device.supportsArm64) { "Box64 requer Android ARM64." }
        return discoverBox64().also { it.verify() }
    }

    suspend fun inspect(): RuntimeReport = mutex.withLock {
        withContext(Dispatchers.IO) {
            var prepared = false
            var unixAvailable = false
            var wineSupported = false
            var serverSupported = false
            var wineSignals = false
            var wineGuestRx = false
            val box64 = try {
                val module = verifiedModule()
                prepared = storage.contains(module.stamp)
                if (!prepared || interpreted != module.stamp) interpreted = null
                unixAvailable = module.hasUnix
                wineSupported = module.supportsWine
                serverSupported = module.supportsWineServer
                wineSignals = module.supportsWineSignals
                wineGuestRx = module.supportsWineGuestRx
                ComponentStatus(Box64Package.VERSION)
            } catch (e: Exception) {
                interpreted = null
                ComponentStatus(issue = e.message ?: "Módulo indisponível.")
            }
            val wine = try {
                val pkg = discoverWine()
                pkg.verify()
                serverSupported = serverSupported && pkg.hasServer
                ComponentStatus(WinePackage.VERSION)
            } catch (e: Exception) {
                ComponentStatus(issue = e.message ?: "Wine Lab indisponível.")
            }
            RuntimeReport(device, catalog.inspect() + (Component.BOX64 to box64),
                storage.freeBytes(), storage.hasRemovableFiles(), prepared, interpreted != null, unixAvailable,
                wine, wineSupported, serverSupported && wine.verified && box64.verified, storage.hasLabPrefix(),
                wineSignals = wineSignals, wineGuestRx = wineGuestRx, graphicsInstalled = storage.hasGraphics())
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

    suspend fun runWineVersion() = wineTest { module, test ->
        execute(test, module.wineCommand(test), test.root)
    }

    suspend fun runWineServer() = wineTest(server = true) { module, test ->
        execute(WineServerVersion(test), module.wineServerCommand(test, versionOnly = true), test.root)
    }

    suspend fun runWinePrefix(dynarec: Boolean = false) = wineTest(server = true, prefix = true) { module, test ->
        check(module.supportsWineGuestRx) { "Atualize o Box64 para 0.4.4-6 e prepare o módulo novamente." }
        check(!dynarec || dynarecChecked == module.stamp) { "Valide o Dynarec nesta sessão." }
        storage.withWineHome(dynarec) { prefix, temp -> WinePrefix(prefix, dynarec, temp).attempt(test, module, runner) }
    }

    suspend fun runConsole(program: WindowsProgram) = wineTest(server = true, prefix = true) { module, test ->
        check(module.supportsWineGuestRx) { "Atualize o Box64 para 0.4.4-6." }
        storage.withProgramHome(program) { prefix, temp ->
            WinePrefix(prefix, false, temp, program).attempt(test, module, runner)
        }
    }

    suspend fun installGraphics(pack: GraphicsPack, open: () -> InputStream) = mutex.withLock {
        withContext(Dispatchers.IO) { pack.install(storage.graphicsDirectory(), storage, open) }
    }

    suspend fun registerEditor(pack: GraphicsPack, repository: dev.easyexe.data.TargetRepository,
        library: dev.easyexe.data.Library) = mutex.withLock {
        withContext(Dispatchers.IO) { pack.registerEditor(storage.graphicsDirectory(), repository, library) }
    }

    suspend fun runEditor(program: WindowsProgram, pack: GraphicsPack, display: Int, cookie: ByteArray,
        trace: EditorTrace = EditorTrace()) =
        wineTest(server = true, prefix = true, graphics = true) { module, wine ->
            check(module.supportsWineGuestRx) { "Atualize o Box64 para 0.4.4-6." }
            val root = storage.graphicsDirectory()
            val mounted = pack.mount(root, wine)
            storage.withEditorHome(program, recover = { prefix, temp ->
                runner.run(listOf(module.command().first(), mounted.server, "-k"), temp,
                    mounted.environment + ("WINEPREFIX" to prefix.absolutePath), timeoutMillis = 5_000)
            }) { prefix, temp ->
                WinePrefix(prefix, false, temp, program, GraphicsSession(root, display, cookie, trace))
                    .attempt(mounted, module, runner)
            }
        }

    suspend fun removeLabPrefix() = mutex.withLock {
        withContext(Dispatchers.IO) { storage.removeLabPrefix() }
    }

    private suspend fun wineTest(
        server: Boolean = false, prefix: Boolean = false, graphics: Boolean = false,
        run: suspend (Box64Package, WineVersion) -> ProbeResult,
    ) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val module = verifiedModule()
            check(storage.contains(module.stamp) && interpreted == module.stamp) {
                "Prepare o Box64 e valide o interpretador nesta sessão."
            }
            val wine = discoverWine()
            check(!server || (module.supportsWineServer && wine.hasServer)) { "Atualize Box64 e Wine Lab." }
            wine.inSession(storage.startSession(), if (prefix) storage else null, graphics) { test -> run(module, test) }
        }
    }

    suspend fun runUnix() = runGuest(UnixProbe)

    private suspend fun runGuest(backend: RuntimeBackend): ProbeResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val baseline = backend is Box64Probe && !backend.dynarec
            if (backend is Box64Probe) dynarecChecked = null
            if (baseline) interpreted = null
            val module = verifiedModule()
            check(storage.contains(module.stamp)) { "Prepare o módulo Box64 primeiro." }
            check(baseline || interpreted == module.stamp) { "Valide o interpretador nesta sessão." }
            val command = if (backend === UnixProbe) module.unixCommand() else module.command()
            val result = execute(backend, command)
            if (baseline && result.passed) interpreted = module.stamp
            if (backend is Box64Probe && backend.dynarec && result.passed) dynarecChecked = module.stamp
            result
        }
    }

    private suspend fun execute(
        backend: RuntimeBackend, command: List<String>, directory: java.io.File = storage.startSession(),
    ): ProbeResult {
        val result = runner.run(command, directory, backend.environment)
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
