package com.jarvis.openbot

import android.animation.ArgbEvaluator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * La "isla": píldora negra arriba (alrededor de la cámara del Galaxy A54) con la foto del
 * agente a la izquierda y barritas de audio a la derecha.
 *  - Barritas del color de la foto cuando habla el agente.
 *  - Barritas blancas cuando hablas tú.
 *  - El color cambia en 20 frames (no de golpe).
 * Tocar la isla la expande para ver el texto.
 */
class IslandView(context: Context) : View(context) {

    enum class Mode { THINKING, USER, BOT }

    private val d = resources.displayMetrics.density
    private val argb = ArgbEvaluator()

    // ---- estado público ----
    var agentName: String = ""
        set(v) { field = v; invalidate() }
    var subtitle: String = ""
        set(v) { field = v; layoutCache = null; invalidate() }
    var expanded = false
        set(v) { field = v; requestLayout() }

    private var avatar: Bitmap? = null
    private var botColor = Color.rgb(56, 189, 248)

    fun setAvatar(bitmap: Bitmap, color: Int) {
        avatar = bitmap
        botColor = color
        avatarShader = null
        if (mode == Mode.BOT) setTargetColor(color)
        invalidate()
    }

    var mode: Mode = Mode.THINKING
        set(v) {
            field = v
            setTargetColor(
                when (v) {
                    Mode.BOT -> botColor
                    Mode.USER -> Color.WHITE
                    Mode.THINKING -> Color.argb(255, 120, 120, 130)
                }
            )
        }

    /** Volumen del micrófono (dB de SpeechRecognizer.onRmsChanged, aprox. -2..10). */
    fun setUserLevel(rmsDb: Float) { userLevel = ((rmsDb + 2f) / 12f).coerceIn(0f, 1f) }

    // ---- transición de color en 20 frames ----
    private val colorFrames = 20
    private var colorFrom = Color.argb(255, 120, 120, 130)
    private var colorTo = colorFrom
    private var colorFrame = colorFrames
    private var currentColor = colorFrom

    private fun setTargetColor(c: Int) {
        if (c == colorTo) return
        colorFrom = currentColor
        colorTo = c
        colorFrame = 0
    }

    // ---- barritas ----
    private val barCount = 5
    private val bars = FloatArray(barCount) { 0.15f }
    private var userLevel = 0f
    private var t = 0f

    // ---- expansión animada ----
    private var expandAnim = 0f

    // ---- pinturas ----
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val avatarPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var avatarShader: BitmapShader? = null
    private val namePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 15 * d; isFakeBoldText = true
    }
    private val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 230, 230, 235); textSize = 13 * d
    }
    private var layoutCache: StaticLayout? = null
    private val rect = RectF()

    private val collapsedW get() = 210 * d
    private val collapsedH get() = 38 * d
    private val expandedH get() = 128 * d

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (expandedH + 4 * d).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        step()
        val e = expandAnim
        val maxW = width - 16 * d
        val w = collapsedW + (maxW - collapsedW) * e
        val h = collapsedH + (expandedH - collapsedH) * e
        val left = (width - w) / 2f
        rect.set(left, 0f, left + w, h)
        val radius = collapsedH / 2f + (22 * d - collapsedH / 2f) * e
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        // Foto del agente
        val av = 28 * d + 20 * d * e
        val pad = 5 * d + 9 * d * e
        val cx = left + pad + av / 2f
        val cy = pad + av / 2f
        drawAvatar(canvas, cx, cy, av / 2f)

        // Anillo de color alrededor de la foto mientras alguien habla
        val level = bars.average().toFloat()
        ringPaint.color = currentColor
        ringPaint.alpha = (80 + 175 * level).toInt().coerceIn(0, 255)
        ringPaint.strokeWidth = 2 * d
        canvas.drawCircle(cx, cy, av / 2f + 2.5f * d, ringPaint)

        // Barritas
        barPaint.color = currentColor
        val bw = 3.2f * d
        val gap = 3 * d
        val totalBars = barCount * bw + (barCount - 1) * gap
        val bx0 = rect.right - pad - totalBars - 4 * d
        val bcy = cy
        val maxBar = av * 0.8f
        for (i in 0 until barCount) {
            val bh = max(bw, maxBar * bars[i])
            val x = bx0 + i * (bw + gap)
            canvas.drawRoundRect(x, bcy - bh / 2, x + bw, bcy + bh / 2, bw / 2, bw / 2, barPaint)
        }

        // Texto (solo expandido)
        if (e > 0.6f) {
            val alpha = ((e - 0.6f) / 0.4f * 255).toInt()
            val tx = cx + av / 2f + 12 * d
            val textW = (bx0 - tx - 8 * d).toInt().coerceAtLeast(10)
            namePaint.alpha = alpha
            canvas.drawText(agentName, tx, cy - 2 * d, namePaint)
            subPaint.alpha = alpha
            val lay = layoutCache?.takeIf { it.width == textW } ?: StaticLayout.Builder
                .obtain(subtitle, 0, subtitle.length, subPaint, textW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(4)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build().also { layoutCache = it }
            canvas.save()
            canvas.translate(tx, cy + 6 * d)
            lay.draw(canvas)
            canvas.restore()
        }

        postInvalidateOnAnimation()
    }

    private fun drawAvatar(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val bmp = avatar ?: return
        val sh = avatarShader ?: BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { avatarShader = it }
        val m = Matrix()
        val scale = (2 * r) / min(bmp.width, bmp.height)
        m.setScale(scale, scale)
        m.postTranslate(cx - bmp.width * scale / 2, cy - bmp.height * scale / 2)
        sh.setLocalMatrix(m)
        avatarPaint.shader = sh
        canvas.drawCircle(cx, cy, r, avatarPaint)
    }

    /** Avanza un frame: color (20 frames), barritas y expansión. */
    private fun step() {
        t += 1f / 60f
        if (colorFrame < colorFrames) {
            colorFrame++
            currentColor = argb.evaluate(colorFrame / colorFrames.toFloat(), colorFrom, colorTo) as Int
        }
        val target = if (expanded) 1f else 0f
        expandAnim += (target - expandAnim) * 0.18f
        if (abs(target - expandAnim) < 0.002f) expandAnim = target

        for (i in 0 until barCount) {
            val goal = when (mode) {
                Mode.USER -> {
                    val shape = 0.55f + 0.45f * sin(t * 9f + i * 1.3f)
                    (0.12f + userLevel * shape).coerceIn(0.1f, 1f)
                }
                Mode.BOT -> {
                    val wave = 0.5f + 0.5f * sin(t * 7f + i * (PI.toFloat() / 2.5f))
                    (0.25f + 0.6f * wave * (0.6f + 0.4f * Random.nextFloat())).coerceIn(0.1f, 1f)
                }
                Mode.THINKING -> 0.18f + 0.12f * (0.5f + 0.5f * sin(t * 4f - i * 0.8f))
            }
            bars[i] += (goal - bars[i]) * 0.25f
        }
    }
}
