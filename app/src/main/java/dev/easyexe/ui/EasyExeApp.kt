package dev.easyexe.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.easyexe.BuildConfig
import dev.easyexe.R

internal val Base = Color(0xFF141128)
internal val Panel = Color(0xFF201A3E)
internal val Line = Color(0xFF403666)
internal val Muted = Color(0xFFA7A0C3)
internal val Ink = Color(0xFFE9E6F5)
internal val Mint = Color(0xFF886BFF)
internal val Tint = Color(0xFF30265B)
internal val Red = Color(0xFFFF928B)
internal val Mono = FontFamily(Font(R.font.technical_mono), Font(R.font.technical_mono_bold, FontWeight.Bold))
internal val Shape = RoundedCornerShape(7.dp)

@Composable
fun EasyExeApp(state: UiState, model: MainViewModel, pick: () -> Unit) {
    val typography = Typography().let { t ->
        Typography(
            displayLarge = t.displayLarge.copy(fontFamily = Mono), displayMedium = t.displayMedium.copy(fontFamily = Mono), displaySmall = t.displaySmall.copy(fontFamily = Mono),
            headlineLarge = t.headlineLarge.copy(fontFamily = Mono), headlineMedium = t.headlineMedium.copy(fontFamily = Mono), headlineSmall = t.headlineSmall.copy(fontFamily = Mono),
            titleLarge = t.titleLarge.copy(fontFamily = Mono), titleMedium = t.titleMedium.copy(fontFamily = Mono), titleSmall = t.titleSmall.copy(fontFamily = Mono),
            bodyLarge = t.bodyLarge.copy(fontFamily = Mono), bodyMedium = t.bodyMedium.copy(fontFamily = Mono), bodySmall = t.bodySmall.copy(fontFamily = Mono),
            labelLarge = t.labelLarge.copy(fontFamily = Mono), labelMedium = t.labelMedium.copy(fontFamily = Mono), labelSmall = t.labelSmall.copy(fontFamily = Mono),
        )
    }
    MaterialTheme(
        typography = typography,
        colorScheme = darkColorScheme(
            primary = Mint, onPrimary = Base, surface = Panel, background = Base,
            onSurface = Ink, onBackground = Ink, outline = Line, error = Red,
        ),
    ) {
        if (state.screen != null) {
            BackHandler { model.stopProbe() }
            EditorScreen(state.screen, model)
            return@MaterialTheme
        }
        BackHandler(state.tab != Tab.INSTALADOS) { model.navigate(Tab.INSTALADOS) }
        Surface(Modifier.fillMaxSize(), color = Base) {
            Row(Modifier.safeDrawingPadding()) {
                Sidebar(state.tab, model::navigate)
                VerticalDivider(color = Line)
                Column(Modifier.fillMaxSize()) {
                    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                    if (!state.ready) {
                        if (!state.busy) ErrorScreen(model::load)
                    } else when (state.tab) {
                        Tab.INSTALADOS -> Installed(state, model)
                        Tab.INSTALAR -> Install(state.busy, pick)
                        Tab.DEVEASY -> DevEasy(model.workspace)
                        Tab.LOGS -> Logs(state.events, model::clearLogs, if (state.probeRunning) model::stopProbe else null)
                        Tab.CONFIG -> Settings(state, model)
                    }
                }
            }
        }
    }
}

@Composable
private fun Sidebar(active: Tab, select: (Tab) -> Unit) {
    BoxWithConstraints(Modifier.width(168.dp).fillMaxHeight().background(Panel)) {
        val tall = maxHeight >= 375.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(
                Modifier.height(if (tall) 72.dp else 52.dp).padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(painterResource(R.drawable.ic_easyexe), null, Modifier.size(27.dp))
                Spacer(Modifier.width(9.dp))
                Column {
                    Text("EASYEXE", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("v${BuildConfig.VERSION_NAME} / LAB", fontSize = 8.sp, color = Muted)
                }
            }
            Tab.entries.forEach { tab ->
                val icon = when (tab) {
                    Tab.INSTALADOS -> R.drawable.ic_library
                    Tab.INSTALAR -> R.drawable.ic_import_file
                    Tab.DEVEASY -> R.drawable.ic_code
                    Tab.LOGS -> R.drawable.ic_console
                    Tab.CONFIG -> R.drawable.ic_config
                }
                val selected = active == tab
                val color = if (selected) Mint else Muted
                Row(
                    Modifier.fillMaxWidth().height(if (tall) 52.dp else 46.dp)
                        .selectable(selected, role = Role.Tab) { select(tab) }
                        .background(if (selected) Tint else Color.Transparent),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(3.dp).height(25.dp).background(if (selected) Mint else Color.Transparent))
                    Spacer(Modifier.width(13.dp))
                    Icon(painterResource(icon), null, Modifier.size(18.dp), tint = color)
                    Spacer(Modifier.width(10.dp))
                    Text(tab.name, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (tall) Text(
            "WINDOWS / SIMULADO", Modifier.align(Alignment.BottomStart).padding(16.dp),
            fontFamily = Mono, fontSize = 11.sp, color = Muted,
        )
    }
}

@Composable
internal fun Heading(title: String, count: Int? = null, action: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        if (count != null) {
            Spacer(Modifier.width(10.dp))
            Tag(count.toString())
        }
        Spacer(Modifier.weight(1f))
        action()
    }
    HorizontalDivider(color = Line)
}

@Composable
internal fun Tag(text: String, color: Color = Mint) {
    Text(
        text, Modifier.background(color.copy(alpha = 0.10f), RoundedCornerShape(4.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        color = color, fontSize = 11.sp, lineHeight = 14.sp, fontFamily = Mono, maxLines = 1,
    )
}

@Composable
internal fun Action(
    label: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val color = when {
        danger -> Red
        primary -> Ink
        else -> Ink
    }
    Button(
        onClick, modifier.heightIn(min = 44.dp), enabled = enabled, shape = Shape,
        border = if (primary) null else BorderStroke(1.dp, if (danger) Red.copy(alpha = 0.45f) else Line),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) Mint else Panel,
            contentColor = color,
        ),
        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 6.dp),
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun Field(label: String, value: String) {
    Text(label, color = Muted, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Medium)
    Text(value, fontFamily = Mono, fontSize = 12.sp, lineHeight = 17.sp)
}

@Composable
private fun ErrorScreen(retry: () -> Unit) {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Não foi possível abrir a biblioteca local.")
        Action("TENTAR NOVAMENTE", onClick = retry)
    }
}
