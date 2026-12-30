package dev.easyexe.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.easyexe.data.Architecture
import dev.easyexe.data.Event
import dev.easyexe.data.Library
import dev.easyexe.data.Profile
import dev.easyexe.data.Target
import dev.easyexe.data.TargetRepository
import dev.easyexe.service.MockRunner
import dev.easyexe.util.HomeShortcuts
import dev.easyexe.util.documentName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
) {
    val selected: Target? get() = library.targets.find { it.id == selectedId }
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = TargetRepository(app.filesDir)
    private val runner = MockRunner()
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
        current = current.copy(library = library, ready = true, selectedId = library.targets.firstOrNull()?.id)
        record(Event("EasyExe 0.1 · Modo de simulação ativo."))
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

    fun navigate(tab: Tab) { current = current.copy(tab = tab) }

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

    fun pin(item: Target) = perform {
        report(HomeShortcuts.request(getApplication(), item))
    }

    fun delete(item: Target) = perform {
        val (library, removed) = withContext(Dispatchers.IO) { repository.delete(item.id) }
        current = current.copy(library = library, selectedId = library.targets.firstOrNull()?.id)
        record(Event("Removido · ${item.name}"))
        if (!removed) report("Restaram arquivos em ${item.prefix}.", error = true)
        HomeShortcuts.disable(getApplication(), item.id)
    }

    fun clearLogs() { current = current.copy(events = emptyList()) }

    fun report(message: String, error: Boolean = false) {
        record(Event(message, error = error))
        notifications.trySend(message)
    }

    private fun record(event: Event) {
        current = current.copy(events = (current.events + event).takeLast(500))
    }
}
