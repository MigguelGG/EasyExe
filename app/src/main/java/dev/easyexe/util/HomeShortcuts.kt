package dev.easyexe.util

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import dev.easyexe.MainActivity
import dev.easyexe.R
import dev.easyexe.data.Target

object HomeShortcuts {
    const val TARGET_ID = "target_id"

    fun request(context: Context, target: Target): String {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            return "A tela inicial deste dispositivo não aceita atalhos fixados."
        }
        val intent = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(TARGET_ID, target.id)
        val shortcut = ShortcutInfoCompat.Builder(context, target.id)
            .setShortLabel(target.name)
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_easyexe))
            .setIntent(intent)
            .build()
        return if (ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)) {
            "Fixação solicitada à tela inicial."
        } else {
            "O sistema recusou o pedido de atalho."
        }
    }

    fun disable(context: Context, id: String) {
        ShortcutManagerCompat.disableShortcuts(context, listOf(id), "Item removido do EasyExe.")
    }
}
