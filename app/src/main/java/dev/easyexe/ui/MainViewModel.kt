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
import dev.easyexe.service.runtime.Hardware
import dev.easyexe.service.runtime.Measurement
import dev.easyexe.service.runtime.RuntimeReport
import dev.easyexe.service.runtime.TestMode
import dev.easyexe.service.runtime.WindowsProgram
import dev.easyexe.service.runtime.X11Probe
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

    fun testDisplay(key: String) = perform {
        val result = try {
            withContext(Dispatchers.IO) { X11Probe.run(key) }
        } catch (_: IOException) {
            report("[X11] Sem resposta. Confira o servidor local e a chave.", error = true)
            return@perform
        }
        report("[X11] $result")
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
        val bytes = diagnostics.export(checkNotNull(current.runtime))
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
            current = current.copy(probeRunning = false)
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

    fun clearLogs() {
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
