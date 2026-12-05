package com.jarvis.openbot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.min
import kotlin.math.sin

/** Esfera animada estilo Jarvis: núcleo que respira, anillos HUD que giran y la foto del agente al centro. */
class OrbView(context: Context) : View(context) {
    enum class State { IDLE, LISTENING, SPEAKING, OFF }

    var state = State.IDLE
    var color: Int = Color.rgb(56, 189, 248)
        set(v) { field = v; shaderKey = -1f }
    private var level = 0f
    private var shownLevel = 0f
    private var avatar: Bitmap? = null
    private val start = System.nanoTime()
    private var shaderKey = -1f

    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val core = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val img = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()

    fun setAvatar(b: Bitmap?) { avatar = b; img.shader = null; invalidate() }

    /** Volumen del micrófono en dB de SpeechRecognizer (≈ -2..10). */
    fun setLevel(rmsDb: Float) { level = ((rmsDb + 2f) / 12f).coerceIn(0f, 1f) }

    override fun onDraw(c: Canvas) {
        val t = (System.nanoTime() - start) / 1e9f
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2; val cy = h / 2
        val r = min(w, h) / 2 * 0.92f
        val off = state == State.OFF
        val col = if (off) Color.rgb(90, 100, 120) else color

        if (state != State.LISTENING) level *= 0.9f
        shownLevel += (level - shownLevel) * 0.25f
        val speed = when (state) { State.SPEAKING -> 2.2f; State.LISTENING -> 1.6f; State.OFF -> 0.25f; else -> 1f }
        val breathe = when (state) {
            State.SPEAKING -> 0.06f * sin(t * 9f) + 0.04f * sin(t * 13f)
            State.LISTENING -> shownLevel * 0.18f
            State.OFF -> 0f
            else -> 0.03f * sin(t * 2f)
        }

        // Halo exterior
        val haloR = r * (1.0f + breathe)
        glow.shader = RadialGradient(cx, cy, haloR, intArrayOf(alpha(col, if (off) 30 else 90), alpha(col, 0)),
            floatArrayOf(0.35f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, haloR, glow)

        // Marcas HUD
        tick.color = alpha(col, if (off) 60 else 140); tick.strokeWidth = r * 0.008f
        c.save(); c.rotate(t * 6f * speed, cx, cy)
        for (i in 0 until 72) {
            val long = i % 6 == 0
            c.drawLine(cx, cy - r * 0.98f, cx, cy - r * (if (long) 0.91f else 0.94f), tick)
            c.rotate(5f, cx, cy)
        }
        c.restore()

        // Anillos que giran
        drawArc(c, cx, cy, r * 0.84f, r * 0.018f, t * 40f * speed, 110f, col, 220)
        drawArc(c, cx, cy, r * 0.84f, r * 0.018f, t * 40f * speed + 180f, 60f, col, 160)
        drawArc(c, cx, cy, r * 0.76f, r * 0.010f, -t * 70f * speed, 200f, col, 120)
        drawArc(c, cx, cy, r * 0.70f, r * 0.026f, t * 25f * speed + 90f, 40f, Color.WHITE, if (off) 40 else 170)

        // Núcleo
        val coreR = r * (0.58f + breathe)
        core.shader = RadialGradient(cx, cy, coreR,
            intArrayOf(Color.argb(if (off) 120 else 255, 255, 255, 255), alpha(col, 230), alpha(col, 0)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, coreR, core)

        // Foto del agente
        avatar?.let { b ->
            val ar = r * 0.40f * (1f + breathe * 0.5f)
            if (img.shader == null || shaderKey != ar) {
                val s = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                val m = Matrix()
                val scale = ar * 2 / min(b.width, b.height)
                m.setScale(scale, scale); m.postTranslate(cx - b.width * scale / 2, cy - b.height * scale / 2)
                s.setLocalMatrix(m); img.shader = s; shaderKey = ar
            }
            img.alpha = if (off) 120 else 255
            c.drawCircle(cx, cy, ar, img)
            ring.color = alpha(Color.WHITE, 200); ring.strokeWidth = r * 0.015f
            c.drawCircle(cx, cy, ar, ring)
        }
        postInvalidateOnAnimation()
    }

    private fun drawArc(c: Canvas, cx: Float, cy: Float, rr: Float, sw: Float, startDeg: Float, sweep: Float, col: Int, a: Int) {
        rect.set(cx - rr, cy - rr, cx + rr, cy + rr)
        ring.color = alpha(col, if (state == State.OFF) a / 3 else a); ring.strokeWidth = sw
        c.drawArc(rect, startDeg, sweep, false, ring)
    }

    private fun alpha(c: Int, a: Int) = Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
}
