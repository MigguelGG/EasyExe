package dev.easyexe.util

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.IOException

fun ContentResolver.documentName(uri: Uri): String {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT) { "Documento inválido." }
    return query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: throw IOException("O provedor não informou o nome do arquivo.")
}
