package dev.easyexe.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.easyexe.service.runtime.SoftX11

private val modifiers = mapOf("Ctrl" to 37, "Alt" to 64, "Shift" to 50, "Win" to 133)
private val special = mapOf(
    "Esc" to 9, "Tab" to 23, "Enter" to 36, "Espaço" to 65, "⌫" to 22,
    "←" to 113, "↓" to 116, "↑" to 111, "→" to 114, "Home" to 110, "End" to 115,
    "PgUp" to 112, "PgDn" to 117, "Ins" to 118, "Del" to 119, "PrtSc" to 107,
) + (1..12).associate { "F$it" to if (it <= 10) it + 66 else it + 84 }

private val shortcuts = mapOf("Ctrl+C" to (54 to 37), "Ctrl+V" to (55 to 37),
    "Ctrl+S" to (39 to 37), "Alt+F4" to (70 to 64))

private fun letters(row: String) = row.map { it.toString() }
private val standard = listOf(
    letters("qwertyuiop") + "⌫",
    letters("asdfghjkl") + "Enter",
    listOf("Shift") + letters("zxcvbnm") + listOf(",", ".", "/"),
    listOf("Ctrl", "Alt", "Win", "Tab", "Espaço", "←", "↑", "↓", "→", "Fn"),
)
private val extended = listOf(
    (1..12).map { "F$it" },
    letters("1234567890-="),
    listOf("Esc", "Home", "End", "PgUp", "PgDn", "Ins", "Del", "PrtSc", "⌫"),
    listOf("Ctrl", "Alt", "Shift", "Win", "Ctrl+C", "Ctrl+V", "Ctrl+S", "Alt+F4", "ABC"),
)

/** Modifiers latch for one chord. No key is held across a layout change or dismissal. */
@Composable
internal fun WindowsKeyboard(send: (Int, IntArray) -> Unit) {
    var fn by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(emptySet<Int>()) }
    Column(Modifier.fillMaxWidth().background(Color(0xff202126)).padding(2.dp)) {
        for (row in if (fn) extended else standard) {
            Row(Modifier.fillMaxWidth().weight(1f)) {
                for (label in row) {
                    val mod = modifiers[label]
                    val active = mod != null && mod in held
                    val shifted = 50 in held && label.length == 1
                    val text = if (shifted) {
                        val i = "1234567890-=,./".indexOf(label)
                        if (i < 0) label.uppercase() else "!@#$%^&*()_+<>?"[i].toString()
                    } else label
                    Box(Modifier.weight(if (label == "Espaço") 2.5f else if (label.length > 3) 1.4f else 1f)
                        .fillMaxHeight().padding(1.dp)
                        .background(if (active) Color(0xff6953c6) else Color(0xff42444c), RoundedCornerShape(4.dp))
                        .semantics { selected = active }.clickable(role = Role.Button) {
                            when {
                                label == "Fn" || label == "ABC" -> fn = !fn
                                mod != null -> held = if (active) held - mod else held + mod
                                else -> {
                                    val shortcut = shortcuts[label]
                                    val key = shortcut?.first ?: special[label] ?: SoftX11.key(label.first().code)
                                    send(key, (shortcut?.let { setOf(it.second) } ?: held).toIntArray())
                                    held = emptySet()
                                }
                            }
                        }, contentAlignment = Alignment.Center) {
                        Text(text, color = Color.White, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
