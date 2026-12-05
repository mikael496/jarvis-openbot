package com.jarvis.openbot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Foto (pfp) de cada agente, guardada en el celular, y su color dominante para las barritas. */
object Avatars {
    private val cache = HashMap<String, Pair<Bitmap, Int>>()

    private fun file(ctx: Context, agent: String) =
        File(ctx.filesDir, "avatars/${wakeName(agent)}.png")

    fun get(ctx: Context, agent: String): Pair<Bitmap, Int> = cache.getOrPut(wakeName(agent)) {
        val f = file(ctx, agent)
        val bmp = if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
        val b = bmp ?: placeholder(agent)
        b to dominantColor(b)
    }

    fun hasPhoto(ctx: Context, agent: String) = file(ctx, agent).exists()

    /** Copia la imagen elegida, recortada al centro en cuadrado de 256 px. */
    fun saveFromUri(ctx: Context, agent: String, uri: Uri) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (min(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 256) sample *= 2
        val src = ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return
        val side = min(src.width, src.height)
        val sq = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val out = Bitmap.createScaledBitmap(sq, 256, 256, true)
        val f = file(ctx, agent)
        f.parentFile?.mkdirs()
        f.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        cache.remove(wakeName(agent))
    }

    fun saveBitmap(ctx: Context, agent: String, b: Bitmap) {
        val f = file(ctx, agent)
        f.parentFile?.mkdirs()
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        cache.remove(wakeName(agent))
    }

    private fun placeholder(agent: String): Bitmap {
        val color = Color.rgb(14, 60, 90) // azul oscuro neutro hasta que pongas su foto
        val b = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(color)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.WHITE
            textSize = 140f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val letter = agent.trim().take(1).uppercase()
        c.drawText(letter, 128f, 128f - (p.descent() + p.ascent()) / 2, p)
        return b
    }

    /** Color más "vivo" y frecuente de la foto (por cubetas de tono, pesado por saturación). */
    fun dominantColor(b: Bitmap): Int {
        val s = Bitmap.createScaledBitmap(b, 32, 32, true)
        val buckets = Array(12) { FloatArray(4) } // peso, r, g, b
        val hsv = FloatArray(3)
        for (y in 0 until 32) for (x in 0 until 32) {
            val c = s.getPixel(x, y)
            Color.colorToHSV(c, hsv)
            val w = hsv[1] * hsv[2] * hsv[2]
            if (w < 0.05f) continue
            val k = (hsv[0] / 30f).toInt().coerceIn(0, 11)
            buckets[k][0] += w
            buckets[k][1] += Color.red(c) * w
            buckets[k][2] += Color.green(c) * w
            buckets[k][3] += Color.blue(c) * w
        }
        val best = buckets.maxByOrNull { it[0] }
        if (best == null || best[0] < 0.5f) return Color.rgb(56, 189, 248) // celeste por defecto
        val col = Color.rgb((best[1] / best[0]).toInt(), (best[2] / best[0]).toInt(), (best[3] / best[0]).toInt())
        // Asegura que se vea sobre negro
        Color.colorToHSV(col, hsv)
        hsv[1] = max(hsv[1], 0.55f)
        hsv[2] = max(hsv[2], 0.85f)
        return Color.HSVToColor(hsv)
    }
}
