package dev.easyexe.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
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
import dev.easyexe.data.Architecture
import dev.easyexe.data.Profile
import dev.easyexe.data.Target

@Composable
internal fun ColumnScope.Installed(state: UiState, model: MainViewModel) {
    val targets = state.library.targets
    val install = { model.navigate(Tab.INSTALAR) }
    Heading("EXECUTÁVEIS", targets.size) {
        if (targets.isNotEmpty()) TextButton(onClick = install) {
            Icon(Icons.Default.Add, null, Modifier.size(17.dp))
            Text(" IMPORTAR", fontSize = 11.sp)
        }
    }
    val item = state.selected
    if (item == null) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(painterResource(R.drawable.ic_folder), null, Modifier.size(36.dp), tint = Mint)
            Text("Nenhum arquivo importado", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text("Escolha um .exe ou .msi para criar o primeiro prefixo.", color = Muted, fontSize = 11.sp)
            Action("IMPORTAR ARQUIVO", primary = true, onClick = install)
        }
    } else {
        Box(Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp)) { SystemIndicators(item) }
        val listState = rememberLazyListState()
        LaunchedEffect(item.id, targets.size) {
            val index = targets.indexOfFirst { it.id == item.id }
            if (index >= 0) listState.scrollToItem(index)
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(targets, key = { it.id }) { entry ->
                Column(Modifier.fillMaxWidth().background(Panel, Shape).border(1.dp, Line, Shape)) {
                    TargetRow(entry, entry.id == item.id) { model.select(entry.id) }
                    if (entry.id == item.id) key(entry.id) { Details(entry, state.busy, model) }
                }
            }
        }
    }
    QuickLog(state.events) { model.navigate(Tab.LOGS) }
}

@Composable
private fun TargetRow(item: Target, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(if (selected) Tint else Panel)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_file), null, Modifier.size(21.dp), tint = Mint)
            Spacer(Modifier.width(9.dp))
            Text(item.name, color = Ink, fontSize = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(8.dp))
        Tag(item.status.label.uppercase())
    }
    HorizontalDivider(color = Line)
}

@Composable
private fun Details(item: Target, busy: Boolean, model: MainViewModel) {
    var confirmConsole by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Action("EXECUTAR", Modifier.weight(1f), primary = true, enabled = !busy) { model.execute(item) }
            Action("CONFIG/PERFIL", Modifier.weight(1f), enabled = !busy) { editing = true }
            Action("ATALHO NA HOME", Modifier.weight(1f), enabled = !busy) { model.pin(item) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (item.path.endsWith(".exe")) {
                Action("CONSOLE X64", Modifier.weight(1f), enabled = !busy) { confirmConsole = true }
            }
            Action("VER LOGS", Modifier.weight(1f), enabled = !busy) { model.navigate(Tab.LOGS) }
            Action("DELETAR", Modifier.weight(1f), danger = true, enabled = !busy) { deleting = true }
        }
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Field("ARQUIVO", item.path)
                HorizontalDivider(color = Line)
                Field("PERFIL / ARQUITETURA", "${item.profile} · ${item.architecture.label}")
                Field("PREFIXO", item.prefix)
                Field("ID", item.id)
                Field("RUNTIME", "EXECUTAR · simulação / CONSOLE X64 · Wine experimental")
            }
        }
        HorizontalDivider(color = Line)

    }
    if (confirmConsole) AlertDialog(
        onDismissRequest = { confirmConsole = false },
        title = { Text("Executar código Windows real?") },
        text = {
            Text("${item.name}\n\nSomente console x64, sem teclado ou janelas. Em CONFIG, prepare o Box64 e teste o interpretador. " +
                "O programa usa as permissões do EasyExe e pode alterar seus dados e acessar a rede. " +
                "O prefixo não é uma barreira de segurança. Use apenas arquivos de confiança.",
                Modifier.verticalScroll(rememberScrollState()))
        },
        dismissButton = { TextButton(onClick = { confirmConsole = false }) { Text("CANCELAR") } },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                confirmConsole = false
                model.runConsole(item.id)
            }) { Text("EXECUTAR NO WINE") }
        },
    )
    if (editing) {
        var profile by remember { mutableStateOf(item.profile) }
        var arch by remember { mutableStateOf(item.architecture) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Configurar item", fontSize = 18.sp) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Perfil")
                    Choices(Profile.entries, profile, { it.name }) { profile = it }
                    Text("Arquitetura")
                    Choices(Architecture.entries, arch, { it.label }) { arch = it }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    model.configure(item.id, profile, arch)
                    editing = false
                }) { Text("SALVAR") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("CANCELAR") } },
        )
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Deletar item?") },
        text = {
            Text("A cópia local de ${item.name} e todo o prefixo serão apagados. O original será mantido.",
                Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            TextButton(onClick = {
                deleting = false
                model.delete(item)
            }) { Text("DELETAR", color = Red) }
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("CANCELAR") } },
    )
}

@Composable
private fun SystemIndicators(item: Target) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val memory = remember {
        runCatching {
            val manager = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val info = android.app.ActivityManager.MemoryInfo()
            manager.getMemoryInfo(info)
            val gib = 1024.0 * 1024.0 * 1024.0
            "%.1f / %.1f GiB".format(java.util.Locale.ROOT, (info.totalMem - info.availMem) / gib, info.totalMem / gib)
        }.getOrNull()
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("PREFIXO: ${item.id.take(8)}", color = Muted, fontSize = 10.sp, maxLines = 1)
        Text("MEM USADA / TOTAL (APROX.): ${memory ?: "INDISPONÍVEL"}", color = Muted, fontSize = 10.sp, maxLines = 1)
        Text("GPU: INDISPONÍVEL", color = Muted, fontSize = 10.sp, maxLines = 1)
        Text("WINDOWS: SIMULADO", color = Muted, fontSize = 10.sp, maxLines = 1)
    }
}
