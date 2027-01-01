package dev.easyexe.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import dev.easyexe.service.runtime.Box64Package
import dev.easyexe.service.runtime.WinePackage
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.easyexe.R
import dev.easyexe.BuildConfig
import dev.easyexe.data.Event
import dev.easyexe.data.Profile
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun Install(busy: Boolean, pick: () -> Unit) {
    Heading("Instalar")
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Column(
            Modifier.widthIn(max = 490.dp).fillMaxWidth().background(Panel, Shape)
                .border(1.dp, Line, Shape).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_import_file), null, tint = Mint)
                Spacer(Modifier.width(12.dp))
                Text("Importar do dispositivo", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(
                "Escolha um arquivo .exe ou .msi. Uma cópia ficará no prefixo privado do item. " +
                    "EXECUTAR simula. CONSOLE X64 usa Wine real para programas compatíveis.",
                fontSize = 14.sp, lineHeight = 21.sp, color = Muted,
            )
            Action(if (busy) "IMPORTANDO…" else "SELECIONAR ARQUIVO",
                primary = true, enabled = !busy, onClick = pick)
        }
    }
}

@Composable
internal fun DevEasy(workspace: String) {
    Heading("DevEasy")
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().background(Panel, Shape).border(1.dp, Line, Shape).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                SelectionContainer { Column { Field("WORKSPACE", workspace) } }
            }
            Tag("PRONTO")
        }
        Text("Ferramentas", fontWeight = FontWeight.SemiBold)
        Text("Catálogo de referência. Downloads indisponíveis nesta versão.", color = Muted, fontSize = 13.sp)
        listOf("Notepad++", "Git Portable", "Python Portable", "VS Code").forEach { name ->
            HorizontalDivider(color = Line)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), fontSize = 14.sp)
                if (name == "VS Code") Tag("META/PESADO", color = Muted)
                else Tag("BAIXAR", color = Muted)
            }
        }
    }
}

@Composable
internal fun Settings(state: UiState, model: MainViewModel) {
    Heading("Config")
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Perfil padrão", fontWeight = FontWeight.SemiBold)
        Text("Aplicado a novas importações. Os itens existentes mantêm o próprio perfil.",
            fontSize = 14.sp, color = Muted)
        Choices(listOf(Profile.SAFE, Profile.OPTIMIZED), state.library.defaultProfile, { it.name }, !state.busy, model::setDefault)
        HorizontalDivider(color = Line)
        Field("WINDOWS", "Console x64 experimental · EasyExe v${BuildConfig.VERSION_NAME}")
        RuntimePanel(state, model)
        HorizontalDivider(color = Line)
        Text("ATUALIZAÇÕES · GITHUB", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        val context = LocalContext.current
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("VERIFICAR ATUALIZAÇÕES", enabled = !state.busy, onClick = model::checkUpdates)
            state.releasePage?.let { page ->
                Action("ABRIR RELEASE", primary = true) {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, page.toUri()))
                    } catch (_: ActivityNotFoundException) {
                        model.report("Nenhum navegador disponível.", error = true)
                    }
                }
            }
        }
        Text(state.updateMessage ?: "Consulta manual. O Android pede confirmação para instalar.",
            color = Muted, fontSize = 12.sp)
        if (BuildConfig.DEBUG) Text("APK de teste · a assinatura pública pode ser diferente.",
            color = Muted, fontSize = 12.sp)
    }
}

@Composable
internal fun <T> Choices(
    choices: List<T>, selected: T, label: (T) -> String, enabled: Boolean = true, select: (T) -> Unit,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { option ->
            FilterChip(
                selected = option == selected, onClick = { select(option) }, enabled = enabled,
                label = { Text(label(option), fontSize = 12.sp) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Tint, selectedLabelColor = Mint),
            )
        }
    }
}

@Composable
internal fun Logs(events: List<Event>, clear: () -> Unit, stop: (() -> Unit)?) {
    Heading("Logs", events.size) {
        if (stop != null) TextButton(onClick = stop) { Text("ENCERRAR", color = Red) }
        TextButton(onClick = clear, enabled = events.isNotEmpty() && stop == null) { Text("LIMPAR") }
    }
    if (events.isEmpty()) Text("Nenhum evento nesta sessão.", Modifier.padding(18.dp), color = Muted)
    else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
        items(events.asReversed()) { event ->
            Box(Modifier.padding(vertical = 11.dp)) { EventLine(event) }
            HorizontalDivider(color = Line)
        }
    }
}

@Composable
internal fun QuickLog(events: List<Event>, open: () -> Unit) {
    HorizontalDivider(color = Line)
    Column(
        Modifier.fillMaxWidth().background(Panel).clickable(onClick = open)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text("LOG DE EVENTOS RÁPIDO", color = Ink, fontWeight = FontWeight.Bold, fontSize = 10.sp)
        Spacer(Modifier.height(4.dp))
        Column(Modifier.fillMaxWidth().background(Base, Shape).border(1.dp, Line, Shape)
            .padding(horizontal = 9.dp, vertical = 5.dp)) {
            if (events.isEmpty()) Text("Log vazio", fontSize = 12.sp, color = Muted, fontFamily = Mono)
            events.takeLast(3).forEach { EventLine(it, compact = true) }
        }
    }
}

private val clock = DateTimeFormatter.ofPattern("HH:mm:ss")

@Composable
private fun EventLine(event: Event, compact: Boolean = false) {
    val time = Instant.ofEpochMilli(event.timestamp).atZone(ZoneId.systemDefault()).format(clock)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("[$time]", color = Muted, fontFamily = Mono, fontSize = 11.sp, lineHeight = 17.sp)
        Text(
            event.message, Modifier.weight(1f), color = if (event.error) Red else Ink, fontFamily = Mono,
            fontSize = if (compact) 11.sp else 12.sp, lineHeight = 17.sp,
            maxLines = if (compact) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
        )
        event.exitCode?.let { Text("exit=$it", color = Mint, fontFamily = Mono, fontSize = 11.sp, lineHeight = 17.sp) }
    }
}

@Composable
private fun RuntimePanel(state: UiState, model: MainViewModel) {
    val runtime = state.runtime
    if (runtime == null) {
        Text("Diagnóstico nativo indisponível.", color = Muted, fontSize = 12.sp)
        return
    }
    var confirmCleanup by remember { mutableStateOf(false) }
    val probe = runtime.probe
    Column(
        Modifier.fillMaxWidth().background(Panel, Shape).border(1.dp, Line, Shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("DIAGNÓSTICO LINUX ARM64", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        val abi = runtime.device.abis.firstOrNull() ?: "ABI desconhecida"
        val bits = if (runtime.device.is64Bit) 64 else 32
        val binary = if (probe.verified) "ELF v${probe.version} verificado" else probe.issue
        Text("$abi · Processo de $bits bits · $binary", color = Muted, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.probeRunning) {
                Action("ENCERRAR", danger = true, onClick = model::stopProbe)
            } else {
                Action("TESTAR ARM64", primary = true, enabled = !state.busy && probe.verified,
                    onClick = model::runProbe)
            }
            Action("VER LOGS") { model.navigate(Tab.LOGS) }
        }
        Text("O teste usa apenas o binário do APK. O código esperado é 42.", color = Muted, fontSize = 12.sp)
        HorizontalDivider(color = Line)
        Box64Panel(state, model)
        HorizontalDivider(color = Line)
        val pickPack = rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
        ) { uri -> uri?.let(model::installGraphics) }
        var confirmEditor by remember { mutableStateOf(false) }
        Text("Notepad2 x64 · servidor 2D interno experimental", fontSize = 12.sp)
        if (!runtime.graphicsInstalled && !BuildConfig.OFFLINE_RUNTIME) {
            Action("IMPORTAR ZIP GRÁFICO", enabled = !state.busy) {
                pickPack.launch(arrayOf("*/*"))
            }
        } else {
            val blocked = when {
                !runtime.device.supportsArm64 -> "Requer Android ARM64 de 64 bits."
                !runtime.box64.verified -> runtime.box64.issue ?: "Instale o módulo Box64."
                !runtime.wineGuestRx -> "Atualize o Box64 para 0.4.4-6."
                !runtime.wineServerAvailable -> runtime.wineLab.issue ?: "Instale o Wine Lab 10.0-3."
                else -> null
            }
            Text(blocked ?: "O EasyExe prepara o editor, o Box64, o Wine e a tela automaticamente.",
                color = Muted, fontSize = 12.sp)
            Action("NOTEPAD2 X64", enabled = !state.busy && blocked == null) { confirmEditor = true }
            if (confirmEditor && blocked == null) AlertDialog(
                onDismissRequest = { confirmEditor = false },
                title = { Text("Abrir Notepad2 pelo Wine?") },
                text = { Text("O módulo opcional usa cerca de 113 MiB. A janela é experimental. " +
                    "O programa tem acesso aos dados do app e à rede. Salve editor.txt e feche antes de 10 min. " +
                    "Excluir o item apaga o documento.") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmEditor = false
                        model.runEditor()
                    }) { Text("ABRIR") }
                },
                dismissButton = { TextButton(onClick = { confirmEditor = false }) { Text("CANCELAR") } },
            )
        }
        state.diagnostic?.let { Text(it, fontSize = 12.sp) }
        HorizontalDivider(color = Line)
        Field("DEPENDÊNCIAS WINDOWS AUSENTES", runtime.missingForWindows.joinToString(" · "))
        Field("ESPAÇO LIVRE", "${runtime.freeBytes / (1024 * 1024)} MiB")
        if (runtime.removable) {
            Action("LIMPAR DADOS OPCIONAIS", enabled = !state.busy) { confirmCleanup = true }
        } else {
            Text("Sem componentes opcionais ou cache para remover.", color = Muted, fontSize = 12.sp)
        }
    }
    if (confirmCleanup) AlertDialog(
        onDismissRequest = { confirmCleanup = false },
        title = { Text("Limpar dados do runtime?") },
        text = { Text("Remove o módulo gráfico, a preparação e o cache. Os executáveis, prefixos e Workspace serão preservados.") },
        confirmButton = {
            TextButton(onClick = {
                confirmCleanup = false
                model.clearRuntimeData()
            }) { Text("LIMPAR", color = Red) }
        },
        dismissButton = { TextButton(onClick = { confirmCleanup = false }) { Text("CANCELAR") } },
    )
}

@Composable
private fun Box64Panel(state: UiState, model: MainViewModel) {
    val runtime = state.runtime ?: return
    val settings = rememberLauncherForActivityResult(StartActivityForResult()) { model.recheckModule() }
    val save = rememberLauncherForActivityResult(CreateDocument("text/plain")) { uri ->
        uri?.let(model::exportReport)
    }
    fun manage(id: String) {
        try {
            settings.launch(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", id, null)))
        } catch (_: ActivityNotFoundException) {
            model.report("Abra os detalhes do módulo nas configurações do Android.", error = true)
        }
    }
    val box = runtime.box64
    Text("BOX64 / LINUX x86-64 · EXPERIMENTAL", fontSize = 14.sp, fontWeight = FontWeight.Bold)
    val status = if (runtime.prepared) "preparado" else "aguarda preparação"
    Text(box.issue ?: "v${box.version} · ELF e hashes verificados · $status",
        color = Muted, fontSize = 12.sp)
    if (!box.verified && runtime.device.supportsArm64) {
        val space = if (runtime.freeBytes < 40L * 1024 * 1024) "Pouco espaço. " else ""
        Text("${space}Reserve cerca de 40 MiB para o módulo, extração e diagnóstico.",
            color = Muted, fontSize = 12.sp)
    }
    if (box.verified) {
        val unix = if (runtime.unixAvailable) state.unix else "atualize o módulo"
        Text("Interpretador · ${state.interpreter}\nDynarec · ${state.dynarec}\nUnix dinâmico · $unix", fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!runtime.prepared) {
                Action("PREPARAR BOX64", primary = true, enabled = !state.busy, onClick = model::prepareBox64)
            } else {
                Action("TESTAR x86-64", primary = true, enabled = !state.busy) { model.runBox64(false) }
                val ready = !state.busy && state.interpreterPassed && runtime.interpreterApproved
                Action("TESTAR DYNAREC", enabled = ready) { model.runBox64(true) }
                Action("TESTAR UNIX", enabled = ready && runtime.unixAvailable, onClick = model::runUnix)
            }
            if (!BuildConfig.OFFLINE_RUNTIME) Action("GERENCIAR MÓDULO", enabled = !state.busy) { manage(Box64Package.ID) }
        }
        Text("Teste x86-64 primeiro. Saídas esperadas de 37 no teste estático e 38 no Unix dinâmico.",
            color = Muted, fontSize = 12.sp)
    }
    if (box.verified) {
        HorizontalDivider(color = Line)
        Text("WINE LAB · x64", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        val wine = runtime.wineLab
        Text(when {
            !runtime.wineSupported -> "Atualize o módulo Box64 para testar o Wine."
            !wine.verified -> wine.issue ?: "Módulo opcional ausente."
            else -> "Debian ${wine.version} · teste de versão · ${state.wine}"
        }, color = Muted, fontSize = 12.sp)
        if (wine.verified) {
            val ready = !state.busy && state.interpreterPassed && runtime.interpreterApproved
            if (runtime.wineServerAvailable) {
                Text("wineserver · ${state.server}\nPrefixo · ${state.prefix}\nPrefixo Dynarec · ${state.prefixDynarec}", fontSize = 12.sp)
                Text(if (runtime.wineGuestRx) "Prefixo mínimo · console x64 de teste · sem wineboot completo."
                    else "Para testar o prefixo, atualize o Box64 para 0.4.4-6 e prepare o módulo.",
                    color = Muted, fontSize = 12.sp)
            } else Text("Atualize Wine Lab e Box64 para testar o servidor.", color = Muted, fontSize = 12.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action("TESTAR WINE", enabled = !state.busy && runtime.wineSupported &&
                    state.interpreterPassed && runtime.interpreterApproved, onClick = model::runWine)
                if (runtime.wineServerAvailable) {
                    Action("TESTAR SERVIDOR", enabled = ready, onClick = model::runServer)
                    Action("TESTAR PREFIXO", enabled = ready && runtime.wineGuestRx, onClick = model::runPrefix)
                    Action("PREFIXO DYNAREC", enabled = ready && runtime.wineGuestRx && state.dynarecPassed,
                        onClick = model::runPrefixDynarec)
                }
                if (!BuildConfig.OFFLINE_RUNTIME) Action("GERENCIAR WINE", enabled = !state.busy) { manage(WinePackage.ID) }
            }
        }
    }
    if (runtime.labPrefix) {
        var confirm by remember { mutableStateOf(false) }
        Action("REMOVER PREFIXO DE TESTE", danger = true, enabled = !state.busy) { confirm = true }
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Remover os prefixos de teste do Wine Lab?") },
            text = { Text("Os itens importados e o Workspace serão preservados.") },
            confirmButton = { TextButton(onClick = { confirm = false; model.removePrefix() }) { Text("REMOVER") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("CANCELAR") } },
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Action("VERIFICAR", enabled = !state.busy, onClick = model::checkRuntime)
        Action("EXPORTAR RELATÓRIO", enabled = !state.busy && state.canExport) {
            try {
                save.launch("EasyExe-diagnostico.txt")
            } catch (_: ActivityNotFoundException) {
                model.report("Seletor de documentos indisponível.", error = true)
            }
        }
    }
}
