package dev.easyexe.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.easyexe.BuildConfig
import dev.easyexe.data.Architecture
import dev.easyexe.data.Event
import dev.easyexe.data.Library
import dev.easyexe.data.Profile
import dev.easyexe.data.Target
import dev.easyexe.data.TargetRepository
import dev.easyexe.service.MockRunner
import dev.easyexe.service.Releases
import dev.easyexe.service.runtime.Diagnostics
import dev.easyexe.service.runtime.EditorTrace
import dev.easyexe.service.runtime.SessionHistory
import dev.easyexe.service.runtime.Diagnostics.DisplayStage
import dev.easyexe.service.runtime.Hardware
import dev.easyexe.service.runtime.Measurement
import dev.easyexe.service.runtime.RuntimeReport
import dev.easyexe.service.runtime.TestMode
import dev.easyexe.service.runtime.WindowsProgram
import dev.easyexe.service.runtime.SoftX11
import dev.easyexe.service.runtime.AndroidX11
import dev.easyexe.service.runtime.GraphicsPack
import dev.easyexe.service.runtime.androidRuntime
import dev.easyexe.util.HomeShortcuts
import dev.easyexe.util.documentName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

enum class Tab { INSTALADOS, INSTALAR, DEVEASY, LOGS, CONFIG }

data class UiState(
    val tab: Tab = Tab.INSTALADOS,
    val library: Library = Library(),
    val selectedId: String? = null,
    val screen: SoftX11? = null,
    val events: List<Event> = emptyList(),
    val busy: Boolean = false,
    val ready: Boolean = false,
    val runtime: RuntimeReport? = null,
    val probeRunning: Boolean = false,
    val diagnostic: String? = null,
    val interpreter: String = "sem teste",
    val dynarec: String = "sem teste",
    val unix: String = "sem teste",
    val wine: String = "sem teste",
    val server: String = "sem teste",
    val prefix: String = "sem teste",
    val prefixDynarec: String = "sem teste",
    val dynarecPassed: Boolean = false,
    val updateMessage: String? = null,
    val releasePage: String? = null,
    val canExport: Boolean = false,
    val interpreterPassed: Boolean = false,
) {
    val selected: Target? get() = library.targets.find { it.id == selectedId }
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = TargetRepository(app.filesDir)
    private val runner = MockRunner()
    private val runtime by lazy { androidRuntime(app) }
    private val diagnostics = Diagnostics()
    private val journal = dev.easyexe.service.runtime.EditorJournal(app.noBackupFilesDir)
    private var recovered: ByteArray? = null
    @Volatile private var savingFailed = false

    private suspend fun checkpoint(status: String, history: ByteArray = byteArrayOf(), rotate: Boolean = false) {
        val available = current.runtime ?: return
        diagnostics.session = "$status · ${System.currentTimeMillis()} ms UTC"
        val data = diagnostics.export(available)
        withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
            try {
                journal.save(data, history, rotate)
            } catch (_: IOException) {
                savingFailed = true
            }
        }
    }
    private var probeJob: Job? = null
    private val mutableState = MutableStateFlow(UiState())
    val state = mutableState.asStateFlow()
    val workspace = repository.workspace.path
    private val notifications = Channel<String>(Channel.BUFFERED)
    val messages = notifications.receiveAsFlow()
    private var pendingShortcut: String? = null
    private var current: UiState
        get() = mutableState.value
        set(value) { mutableState.value = value }

    init { load() }

    fun load() = perform {
        val library = withContext(Dispatchers.IO) { repository.load() }
        refreshRuntime()
        recovered = withContext(Dispatchers.IO) { runCatching { journal.read() }.getOrNull() }
        if (recovered != null) {
            current = current.copy(canExport = true)
            record(Event("[X11] Diagnóstico anterior recuperado · CONFIG → EXPORTAR RELATÓRIO"))
        }
        current = current.copy(library = library, ready = true, selectedId = library.targets.firstOrNull()?.id)
        record(Event("EasyExe ${BuildConfig.VERSION_NAME} · Execução Windows simulada em EXECUTAR · CONSOLE X64 real mediante confirmação."))
    }

    private suspend fun refreshRuntime() {
        try {
            val snapshot = withContext(Dispatchers.IO) { runtime.inspect() }
            if (!snapshot.prepared && current.runtime?.prepared == true) {
                diagnostics.resetBox64()
                updateMeasurements()
                current = current.copy(diagnostic = null)
            }
            if (snapshot.wineLab != current.runtime?.wineLab ||
                snapshot.wineServerAvailable != current.runtime?.wineServerAvailable) {
                diagnostics.resetWine()
                updateMeasurements()
            }
            current = current.copy(runtime = snapshot)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            current = current.copy(runtime = null)
            record(Event("Diagnóstico indisponível: ${e.message}", error = true))
        }
    }

    private fun updateMeasurements() {
        val states = diagnostics.states()
        current = current.copy(
            interpreter = states.getValue(TestMode.INTERPRETER),
            interpreterPassed = diagnostics.interpreterPassed,
            dynarec = states.getValue(TestMode.DYNAREC),
            unix = states.getValue(TestMode.UNIX),
            wine = states.getValue(TestMode.WINE),
            server = states.getValue(TestMode.SERVER),
            prefix = states.getValue(TestMode.PREFIX),
            prefixDynarec = states.getValue(TestMode.PREFIX_DYNAREC),
            dynarecPassed = diagnostics.dynarecPassed,
        )
    }

    private suspend fun logDevice() {
        refreshRuntime()
        val snapshot = checkNotNull(current.runtime) { "Runtime indisponível." }
        val info = withContext(Dispatchers.IO) { Hardware.read(getApplication()) }
        diagnostics.deviceLines(info, snapshot).forEach { record(Event("[Sistema] $it")) }
        current = current.copy(canExport = true)
    }

    private val graphics by lazy { GraphicsPack(getApplication<Application>().assets.open("graphics.sha256")) }

    fun installGraphics(uri: Uri) = perform {
        val app = getApplication<Application>()
        withContext(Dispatchers.IO) {
            runtime.installGraphics(graphics) {
                checkNotNull(app.contentResolver.openInputStream(uri)) { "Falha ao abrir ZIP gráfico." }
            }
        }
        refreshRuntime()
        selectEditor()
        report("ZIP verificado · Notepad2 cadastrado em INSTALADOS e selecionado.")
    }

    private suspend fun selectEditor(): String {
        val (library, id) = runtime.registerEditor(graphics, repository, current.library)
        current = current.copy(library = library, selectedId = id)
        return id
    }

    fun runEditor() = perform {
        probeJob = currentCoroutineContext().job
        current = current.copy(tab = Tab.LOGS, probeRunning = true)
        var outcome = "Falha na sessão gráfica"
        var started = false
        val history = SessionHistory()
        var recent = byteArrayOf()
        val trace = EditorTrace()
        savingFailed = false
        try {
            logDevice()
            record(Event(diagnostics.display(DisplayStage.PREPARE, 0, 0)))
            recovered = null
            started = true
            checkpoint("Preparação iniciada", rotate = true)
            if (BuildConfig.OFFLINE_RUNTIME && current.runtime?.graphicsInstalled != true) {
                record(Event("[Notepad2] Preparando módulo gráfico integrado."))
                withContext(Dispatchers.IO) {
                    runtime.installGraphics(graphics) { getApplication<Application>().assets.open("graphics.zip") }
                }
            }
            val id = selectEditor()
            val item = current.library.targets.single { it.id == id }
            val snapshot = checkNotNull(current.runtime)
            if (!snapshot.prepared) {
                record(Event("[Box64] Preparando módulo para o editor."))
                runtime.prepareBox64()
            }
            if (!snapshot.interpreterApproved) {
                val probe = runtime.runBox64(false)
                diagnostics.record(TestMode.INTERPRETER, Measurement(probe))
                updateMeasurements()
                probe.events.forEach(::record)
                check(probe.passed) { "Falha no interpretador Box64. Veja LOGS." }
            }
            val program = withContext(Dispatchers.IO) {
                WindowsProgram.fromImport(getApplication<Application>().filesDir, item, notepad = true)
            }
            record(Event(diagnostics.display(DisplayStage.CONNECT, 0, 0)))
            val (result, count) = kotlinx.coroutines.coroutineScope {
                AndroidX11().use { bridge ->
                    current = current.copy(screen = bridge.screen)
                    fun stage(value: DisplayStage) {
                        record(Event(diagnostics.display(value, bridge.connections, bridge.accepted)))
                    }
                    fun stats(): String {
                        val x = bridge.screen
                        return "X11 · sockets=${bridge.connections} · aceitas=${bridge.accepted} · " +
                            "Notepad2 mapeado=${x.editorMapped} · pixels=${x.editorPixels} · imagens=${x.images} · " +
                            "erros=${x.errors} · opcode=${x.lastError} · transporte=${x.transportErrors} · " +
                            "Android(toque/combo/fechar)=${x.touches}/${x.chords}/${x.closeRequests} " +
                            "X11(clique/tecla)=${x.clicks}/${x.keyPresses} fila=${x.queued} " +
                            "escritos=${x.written} semDestino=${x.missing} req=${x.requests} op=${x.lastOp} " +
                            "xid(editor/foco/toque)=${x.liveEditor}/${x.focus}/${x.inputWindow} " +
                            "fonte(cursor/glyph)=${x.fontOpens}/${x.cursorCreates} " +
                            trace.snapshot(x.editorPid)
                    }
                    fun sample(line: String): ByteArray {
                        val x = bridge.screen
                        val details = buildString {
                            appendLine("X11 editorXid=${x.editorWindow} cursor fid=${x.lastFont} pid=${x.lastFontPid} glyph=${x.lastGlyph}")
                            if (x.errors.get() > 0) appendLine("X11 erro=${x.errorCode} op=${x.lastError} pid=${x.errorPid} xid/valor=${x.errorResource} seq=${x.errorSequence}")
                            append(trace.details())
                        }
                        return history.sample(line, details)
                    }
                    stage(DisplayStage.BRIDGE)
                    checkpoint("Sessão iniciada · sem encerramento registrado")
                    val header = diagnostics.export(snapshot)
                    val sampler = launch(Dispatchers.IO) {
                        while (true) {
                            kotlinx.coroutines.delay(1500)
                            try {
                                journal.save(header, sample(stats()))
                            } catch (_: IOException) {
                                savingFailed = true
                            }
                        }
                    }
                    val observer = launch {
                        var last = DisplayStage.BRIDGE
                        while (true) {
                            kotlinx.coroutines.delay(2500)
                            val state = when {
                                bridge.connections == 0 -> DisplayStage.BRIDGE
                                bridge.accepted == 0 -> DisplayStage.CLIENT
                                else -> try {
                                    if (bridge.screen.editorPixels) DisplayStage.VISIBLE
                                    else DisplayStage.AUTH
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    DisplayStage.UNAVAILABLE
                                }
                            }
                            if (state != last) stage(state)
                            last = state
                        }
                    }
                    try {
                        runtime.runEditor(program, graphics, bridge.display, bridge.cookie, trace) to bridge.accepted
                    } finally {
                        observer.cancel()
                        sampler.cancel()
                        withContext(kotlinx.coroutines.NonCancellable) { sampler.join() }
                        val line = stats()
                        recent = sample(line)
                        diagnostics.frameStats = line
                        record(Event(line))
                    }
                }
            }
            result.events.forEach(::record)
            diagnostics.recordEditor(result, count)
            outcome = if (result.passed) "Sessão com edição confirmada" else "Sessão encerrada · edição não confirmada"
            result.process.wineTrace?.let { record(Event("[Notepad2] ${it.graphics()}")) }
            record(Event("[X11] Conexões aceitas pelo servidor: $count · confirme a janela no aparelho.", error = count == 0))
        } catch (cancelled: CancellationException) {
            outcome = "Sessão cancelada"
            record(Event("[Notepad2] Cancelado. Alterações não salvas podem ter sido perdidas."))
            throw cancelled
        } finally {
            if (started) checkpoint(outcome, recent)
            if (savingFailed) record(Event("[X11] Falha ao gravar diagnóstico local.", error = true))
            probeJob = null
            current = current.copy(probeRunning = false, screen = null)
            withContext(kotlinx.coroutines.NonCancellable) { refreshRuntime() }
        }
    }

    fun checkRuntime() = perform {
        logDevice()
        val snapshot = checkNotNull(current.runtime)
        record(Event("[Box64] ${snapshot.box64.issue ?: "Arquivos verificados"}"))
        record(Event("[Box64] Interpretador · ${current.interpreter} / Dynarec · ${current.dynarec} / Unix · ${current.unix}"))
    }

    fun prepareBox64() = perform {
        try {
            runtime.prepareBox64()
            diagnostics.resetBox64()
            updateMeasurements()
            current = current.copy(diagnostic = null)
            report("Box64 preparado. Teste o interpretador.")
        } finally {
            refreshRuntime()
        }
    }

    fun checkUpdates() = perform {
        current = current.copy(updateMessage = "Consultando o GitHub…", releasePage = null)
        val update = withContext(Dispatchers.IO) { Releases.check(BuildConfig.VERSION_NAME) }
        current = current.copy(updateMessage = update.message, releasePage = update.page)
    }

    fun runServer() = runDiagnostic(TestMode.SERVER)
    fun runPrefixDynarec() = runDiagnostic(TestMode.PREFIX_DYNAREC)
    fun runPrefix() = runDiagnostic(TestMode.PREFIX)
    fun removePrefix() = perform {
        runtime.removeLabPrefix()
        diagnostics.resetWine()
        updateMeasurements()
        current = current.copy(diagnostic = null)
        refreshRuntime()
        report("Prefixo experimental removido.")
    }

    fun runWine() = runDiagnostic(TestMode.WINE)
    fun runUnix() = runDiagnostic(TestMode.UNIX)
    fun runProbe() = runDiagnostic(TestMode.ARM64)
    fun runBox64(dynarec: Boolean) =
        runDiagnostic(if (dynarec) TestMode.DYNAREC else TestMode.INTERPRETER)

    private fun runDiagnostic(mode: TestMode) = perform {
        probeJob = currentCoroutineContext().job
        current = current.copy(probeRunning = true, diagnostic = null)
        record(Event("[${mode.label}] Iniciando diagnóstico."))
        try {
            logDevice()
            val result = when (mode) {
                TestMode.SERVER -> runtime.runWineServer()
                TestMode.PREFIX -> runtime.runWinePrefix()
                TestMode.PREFIX_DYNAREC -> runtime.runWinePrefix(dynarec = true)
                TestMode.WINE -> runtime.runWineVersion()
                TestMode.ARM64 -> runtime.runProbe()
                TestMode.UNIX -> runtime.runUnix()
                else -> runtime.runBox64(dynarec = mode == TestMode.DYNAREC)
            }
            diagnostics.record(mode, Measurement(result))
            result.events.forEach(::record)
            current = current.copy(diagnostic = result.summary)
        } catch (cancelled: CancellationException) {
            diagnostics.record(mode, Measurement(Measurement.Status.CANCELLED))
            current = current.copy(diagnostic = "Teste cancelado.")
            record(Event("[${mode.label}] Teste cancelado."))
            throw cancelled
        } catch (e: Exception) {
            diagnostics.record(mode, Measurement(Measurement.Status.ERROR))
            val message = "[${mode.label}] ${e.message ?: "Falha no diagnóstico."}"
            current = current.copy(diagnostic = message)
            report(message, error = true)
        } finally {
            probeJob = null
            current = current.copy(probeRunning = false)
            updateMeasurements()
            withContext(kotlinx.coroutines.NonCancellable) { refreshRuntime() }
        }
    }

    fun exportReport(uri: Uri) = perform {
        refreshRuntime()
        val saved = withContext(Dispatchers.IO) { runCatching { journal.read() }.getOrNull() }
        val bytes = diagnostics.bundle(current.runtime, saved ?: recovered)
        withContext(Dispatchers.IO) {
            val resolver = getApplication<Application>().contentResolver
            val stream = resolver.openOutputStream(uri, "wt") ?: throw IOException("Falha ao salvar relatório.")
            stream.use { it.write(bytes) }
        }
        report("Relatório técnico exportado · ${bytes.size} bytes")
    }

    fun stopProbe() { probeJob?.cancel() }

    fun clearRuntimeData() = perform {
        runtime.clearOptionalData()
        diagnostics.resetBox64()
        updateMeasurements()
        current = current.copy(diagnostic = null)
        refreshRuntime()
        report("Cache e componentes opcionais removidos.")
    }

    // As ações começam na thread principal. Só há uma alteração em disco por vez.
    private fun perform(block: suspend () -> Unit) {
        if (current.busy) return
        current = current.copy(busy = true)
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(e.message ?: "Falha ao processar a operação.", error = true)
            } finally {
                current = current.copy(busy = false)
                if (current.ready) pendingShortcut?.let { openShortcut(it) }
            }
        }
    }

    fun navigate(tab: Tab) {
        current = current.copy(tab = tab)
        if (tab == Tab.CONFIG) recheckModule()
    }

    fun recheckModule() {
        if (current.tab == Tab.CONFIG && current.ready) perform { refreshRuntime() }
    }

    fun select(id: String) { current = current.copy(selectedId = id) }

    fun openShortcut(id: String) {
        if (!current.ready || current.busy) {
            pendingShortcut = id
            return
        }
        pendingShortcut = null
        navigate(Tab.INSTALADOS)
        val item = current.library.targets.find { it.id == id }
        if (item == null) report("O item deste atalho não existe mais.", error = true)
        else {
            select(id)
            record(Event("Atalho aberto · ${item.name}"))
        }
    }

    fun importFile(uri: Uri) = perform {
        val resolver = getApplication<Application>().contentResolver
        val library = withContext(Dispatchers.IO) {
            repository.importFile(resolver.documentName(uri)) {
                resolver.openInputStream(uri) ?: throw IOException("Falha ao ler o documento.")
            }
        }
        val item = library.targets.first()
        refreshRuntime()
        current = current.copy(library = library, selectedId = item.id, tab = Tab.INSTALADOS)
        record(Event("Importado · ${item.name}"))
    }

    fun configure(id: String, profile: Profile, arch: Architecture) = perform {
        val library = withContext(Dispatchers.IO) { repository.configure(id, profile, arch) }
        current = current.copy(library = library)
        record(Event("Perfil salvo · $profile · ${arch.label}"))
    }

    fun setDefault(profile: Profile) = perform {
        val library = withContext(Dispatchers.IO) { repository.setDefault(profile) }
        current = current.copy(library = library)
        record(Event("Novo padrão · $profile"))
    }

    fun execute(item: Target) = perform {
        val events = runner.run(item)
        events.forEach(::record)
        val library = withContext(Dispatchers.IO) { repository.markSimulated(item.id) }
        current = current.copy(library = library)
    }

    fun runConsole(id: String) = perform {
        val item = current.library.targets.single { it.id == id }
        probeJob = currentCoroutineContext().job
        current = current.copy(tab = Tab.LOGS, probeRunning = true)
        try {
            val program = withContext(Dispatchers.IO) {
                WindowsProgram.fromImport(getApplication<Application>().filesDir, item)
            }
            record(Event("[Console x64] ${item.name} · Wine experimental · interpretador"))
            val result = runtime.runConsole(program)
            result.events.forEach(::record)
            val library = withContext(Dispatchers.IO) { repository.markConsole(id, result.passed) }
            current = current.copy(library = library)
        } catch (cancelled: CancellationException) {
            record(Event("[Console x64] Cancelado."))
            throw cancelled
        } finally {
            probeJob = null
            current = current.copy(probeRunning = false, screen = null)
            withContext(kotlinx.coroutines.NonCancellable) { refreshRuntime() }
        }
    }

    fun pin(item: Target) = perform {
        report(HomeShortcuts.request(getApplication(), item))
    }

    fun delete(item: Target) = perform {
        val (library, removed) = withContext(Dispatchers.IO) { repository.delete(item.id) }
        current = current.copy(library = library, selectedId = library.targets.firstOrNull()?.id)
        record(Event("Removido · ${item.name}"))
        if (!removed) report("Restaram arquivos em ${item.prefix}.", error = true)
        HomeShortcuts.disable(getApplication(), item.id)
        refreshRuntime()
    }

    fun clearLogs() = perform {
        withContext(Dispatchers.IO) { journal.clear() }
        recovered = null
        diagnostics.clear()
        updateMeasurements()
        current = current.copy(events = emptyList(), canExport = false, diagnostic = null)
    }

    fun report(message: String, error: Boolean = false) {
        record(Event(message, error = error))
        notifications.trySend(message)
    }

    private fun record(event: Event) {
        current = current.copy(events = (current.events + event).takeLast(500))
    }
}
