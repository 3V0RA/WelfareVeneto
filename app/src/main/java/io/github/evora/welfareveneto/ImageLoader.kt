package io.github.evora.welfareveneto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Caricamento leggero delle immagini dei buoni, con cache in memoria e su disco. */
object ImageLoader {
    private val pool = Executors.newFixedThreadPool(4)
    private val main = Handler(Looper.getMainLooper())
    private val memory = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 16).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun load(c: Context, url: String?, view: ImageView, sizePx: Int) {
        view.tag = url
        view.setImageDrawable(null)
        if (url == null || !url.startsWith("https://")) return
        memory.get(url)?.let { view.setImageBitmap(it); return }
        val dir = File(c.cacheDir, "img").apply { mkdirs() }
        pool.execute {
            val bmp = try {
                val f = File(dir, hash(url))
                if (!f.exists()) {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10_000; readTimeout = 15_000
                    }
                    try {
                        if (conn.responseCode in 200..299) conn.inputStream.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                    } finally {
                        conn.disconnect()
                    }
                }
                if (f.exists()) decode(f, sizePx) else null
            } catch (e: Exception) {
                null
            }
            if (bmp != null) {
                memory.put(url, bmp)
                main.post { if (view.tag == url) view.setImageBitmap(bmp) }
            }
        }
    }

    private fun decode(f: File, size: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= size && bounds.outHeight / (sample * 2) >= size) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun hash(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
