package io.github.evora.welfareveneto

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.URLDecoder

/** Salvataggio dei file scaricati dal sito (es. buoni in PDF generati dalla pagina). */
object Files {
    data class Saved(val uri: Uri, val mime: String, val name: String)

    fun saveDataUrl(c: Context, dataUrl: String, suggestedName: String): Saved {
        val comma = dataUrl.indexOf(',')
        if (!dataUrl.startsWith("data:") || comma < 0) throw IOException("Formato non valido")
        val header = dataUrl.substring(5, comma)
        val mime = header.substringBefore(';').ifBlank { "application/octet-stream" }
        val payload = dataUrl.substring(comma + 1)
        val bytes = if (header.contains(";base64")) Base64.decode(payload, Base64.DEFAULT)
        else URLDecoder.decode(payload, "UTF-8").toByteArray()
        val name = fixName(suggestedName, mime)
        return Saved(save(c, bytes, name, mime), mime, name)
    }

    fun fixName(name: String, mime: String): String {
        var n = name.ifBlank { "download" }.removeSuffix(".bin")
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
        if (ext != null && !n.lowercase().endsWith(".$ext")) n += ".$ext"
        return n.replace(Regex("[\\\\/:*?\"<>|]"), "_")
    }

    private fun save(c: Context, bytes: ByteArray, name: String, mime: String): Uri {
        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/WelfareVeneto")
            }
            val uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Impossibile creare il file")
            (c.contentResolver.openOutputStream(uri) ?: throw IOException("Impossibile scrivere il file"))
                .use { it.write(bytes) }
            uri
        } else {
            val dir = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: throw IOException("Memoria non disponibile")
            dir.mkdirs()
            val f = File(dir, name)
            f.writeBytes(bytes)
            FileProvider.getUriForFile(c, c.packageName + ".files", f)
        }
    }

    fun open(a: Activity, saved: Saved) {
        try {
            a.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(saved.uri, saved.mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(a, "Nessuna app per aprire ${saved.name}", Toast.LENGTH_LONG).show()
        }
    }
}
