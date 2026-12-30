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
    Heading("Instalados", targets.size) {
        if (targets.isNotEmpty()) TextButton(onClick = install) {
            Icon(Icons.Default.Add, null, Modifier.size(17.dp))
            Text(" IMPORTAR", fontSize = 12.sp)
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
            Text("Nenhum arquivo importado", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            Text("Escolha um .exe ou .msi para criar o primeiro prefixo.", color = Muted, fontSize = 13.sp)
            Action("IMPORTAR ARQUIVO", primary = true, onClick = install)
        }
    } else {
        Row(Modifier.weight(1f).fillMaxWidth()) {
            val list = rememberLazyListState()
            LaunchedEffect(item.id) {
                val index = targets.indexOfFirst { it.id == item.id }
                if (index >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                    list.scrollToItem(index)
                }
            }
            LazyColumn(Modifier.fillMaxHeight().fillMaxWidth(0.34f), state = list) {
                items(targets, key = { it.id }) { entry ->
                    TargetRow(entry, entry.id == item.id) { model.select(entry.id) }
                }
            }
            VerticalDivider(color = Line)
            key(item.id) { Details(item, state.busy, model) }
        }
    }
    QuickLog(state.events) { model.navigate(Tab.LOGS) }
}

@Composable
private fun TargetRow(item: Target, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(if (selected) Tint else Base)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_file), null, Modifier.size(21.dp), tint = if (selected) Mint else Muted)
        Spacer(Modifier.width(9.dp))
        Column {
            Text(item.name, color = if (selected) Mint else Ink, fontSize = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text("${item.profile} · ${item.architecture.label}", fontSize = 11.sp, color = Muted, fontFamily = Mono)
            Text(item.status.label, color = Muted, fontSize = 11.sp)
        }
    }
    HorizontalDivider(color = Line)
}

@Composable
private fun Details(item: Target, busy: Boolean, model: MainViewModel) {
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.name, Modifier.weight(1f).padding(end = 8.dp), fontWeight = FontWeight.Bold,
                fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Tag(item.status.label.uppercase())
        }
        Column {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action("EXECUTAR", Modifier.weight(1f), primary = true, enabled = !busy) { model.execute(item) }
                Action("CONFIG/PERFIL", Modifier.weight(1f), enabled = !busy) { editing = true }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action("ATALHO NA HOME", Modifier.weight(1f), enabled = !busy) { model.pin(item) }
                Action("DELETAR", Modifier.weight(1f), danger = true, enabled = !busy) { deleting = true }
            }
        }
        HorizontalDivider(color = Line)
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Field("PERFIL / ARQUITETURA", "${item.profile} · ${item.architecture.label}")
                Field("CAMINHO", item.path)
                Field("PREFIXO", item.prefix)
                Field("ID", item.id)
            }
        }
    }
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
