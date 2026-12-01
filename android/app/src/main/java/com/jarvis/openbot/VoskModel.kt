package com.jarvis.openbot

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Modelo de voz offline en español (~40 MB) que solo se usa para detectar
 * "oye <nombre>" sin mandar audio a ningún lado.
 */
object VoskModel {
    const val URL_ES = "https://alphacephei.com/vosk/models/vosk-model-small-es-0.42.zip"

    private fun root(ctx: Context) = File(ctx.filesDir, "vosk-es")

    /** Carpeta que contiene "am/" y "conf/" (el zip trae una carpeta adentro). */
    fun modelDir(ctx: Context): File? {
        val r = root(ctx)
        if (File(r, "am").isDirectory) return r
        return r.listFiles()?.firstOrNull { File(it, "am").isDirectory }
    }

    fun isReady(ctx: Context) = modelDir(ctx) != null

    suspend fun download(ctx: Context, progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val target = root(ctx)
        val tmp = File(ctx.cacheDir, "vosk.zip")
        val conn = URL(URL_ES).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        val total = conn.contentLengthLong.coerceAtLeast(1)
        conn.inputStream.use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var read = 0L
                var lastPct = -1
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    read += n
                    val pct = (read * 100 / total).toInt()
                    if (pct != lastPct) { lastPct = pct; progress(pct) }
                }
            }
        }
        target.deleteRecursively()
        target.mkdirs()
        ZipInputStream(tmp.inputStream().buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val f = File(target, e.name)
                if (!f.canonicalPath.startsWith(target.canonicalPath)) continue // zip-slip
                if (e.isDirectory) f.mkdirs() else {
                    f.parentFile?.mkdirs()
                    f.outputStream().use { zip.copyTo(it) }
                }
            }
        }
        tmp.delete()
    }
}
