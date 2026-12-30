package dev.easyexe.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.easyexe.R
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
                    "Nesta versão, EXECUTAR apenas registra uma simulação.",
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
        Text("Catálogo de referência. Downloads indisponíveis na v0.1.", color = Muted, fontSize = 13.sp)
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
internal fun Settings(default: Profile, busy: Boolean, setDefault: (Profile) -> Unit) {
    Heading("Config")
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Perfil padrão", fontWeight = FontWeight.SemiBold)
        Text("Aplicado a novas importações. Os itens existentes mantêm o próprio perfil.",
            fontSize = 14.sp, color = Muted)
        Choices(listOf(Profile.SAFE, Profile.OPTIMIZED), default, { it.name }, !busy, setDefault)
        HorizontalDivider(color = Line)
        Field("EXECUÇÃO", "Simulada · EasyExe v0.1")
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
internal fun Logs(events: List<Event>, clear: () -> Unit) {
    Heading("Logs", events.size) {
        TextButton(onClick = clear, enabled = events.isNotEmpty()) { Text("LIMPAR") }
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
