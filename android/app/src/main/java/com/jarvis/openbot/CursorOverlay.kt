package com.jarvis.openbot

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.hypot
import kotlin.math.min

/**
 * Cursor propio del agente, dibujado encima de todo (capa de Accesibilidad, no bloquea toques).
 * Diseño: flecha estilizada blanca con borde fino, halo del color de la foto del agente,
 * se desliza con easing hasta el objetivo y hace una onda al tocar. Se desvanece al estar quieto.
 */
class CursorOverlay(private val ctx: Context) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var view: CursorView? = null

    var color: Int = Color.rgb(56, 189, 248)
        set(v) { field = v; view?.accent = v }

    private fun ensure(): CursorView {
        view?.let { return it }
        val v = CursorView(ctx).also { it.accent = color }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        wm.addView(v, lp)
        view = v
        return v
    }

    /** Mueve el cursor hasta (x, y) en coordenadas de pantalla y espera a que llegue. */
    suspend fun moveTo(x: Float, y: Float) {
        val v = runCatching { ensure() }.getOrNull() ?: return
        val arrived = CompletableDeferred<Unit>()
        v.glideTo(x, y) { arrived.complete(Unit) }
        withTimeoutOrNull(1_500) { arrived.await() }
    }

    fun click() { view?.ripple() }

    fun hide() { view?.let { runCatching { wm.removeView(it) } }; view = null }
}

private class CursorView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    var accent = Color.rgb(56, 189, 248)

    // posición (empieza en el centro, abajo)
    private var x = resources.displayMetrics.widthPixels / 2f
    private var y = resources.displayMetrics.heightPixels * 0.7f
    private var fromX = x; private var fromY = y
    private var toX = x; private var toY = y
    private var moveStart = 0L
    private var moveMs = 1L
    private var onArrive: (() -> Unit)? = null

    private var rippleStart = 0L
    private var lastActive = System.currentTimeMillis()
    private var alphaF = 0f

    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(14 * d, BlurMaskFilter.Blur.NORMAL) }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.4f * d; strokeJoin = Paint.Join.ROUND }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val trail = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arrow = Path()

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) } // necesario para BlurMaskFilter

    fun glideTo(tx: Float, ty: Float, done: () -> Unit) {
        fromX = x; fromY = y; toX = tx; toY = ty
        val dist = hypot(tx - x, ty - y)
        moveMs = (220 + dist / d * 0.9f).toLong().coerceIn(220, 750)
        moveStart = System.currentTimeMillis()
        onArrive = done
        lastActive = moveStart
        invalidate()
    }

    fun ripple() { rippleStart = System.currentTimeMillis(); lastActive = rippleStart; invalidate() }

    override fun onDraw(c: Canvas) {
        val now = System.currentTimeMillis()

        // movimiento con easeInOutCubic
        if (onArrive != null) {
            val t = min(1f, (now - moveStart) / moveMs.toFloat())
            val e = if (t < 0.5f) 4 * t * t * t else 1 - Math.pow((-2.0 * t + 2), 3.0).toFloat() / 2
            x = fromX + (toX - fromX) * e
            y = fromY + (toY - fromY) * e
            if (t >= 1f) { val cb = onArrive; onArrive = null; cb?.invoke() }
            lastActive = now
        }

        // aparece rápido, se desvanece tras 2.5 s quieto
        val target = if (now - lastActive < 2_500) 1f else 0f
        alphaF += (target - alphaF) * 0.15f
        val a = (alphaF * 255).toInt()
        if (a <= 2 && target == 0f) { postInvalidateOnAnimation(); return }

        // onda al tocar
        val rp = (now - rippleStart) / 450f
        if (rp in 0f..1f) {
            ring.color = accent
            ring.alpha = ((1 - rp) * 200).toInt()
            ring.strokeWidth = 3 * d * (1 - rp) + d
            c.drawCircle(x, y, 8 * d + 30 * d * rp, ring)
        }

        // halo de color
        halo.color = accent
        halo.alpha = (a * 0.55f).toInt()
        c.drawCircle(x, y, 13 * d, halo)

        // punto exacto del toque
        trail.color = accent
        trail.alpha = a
        c.drawCircle(x, y, 3.2f * d, trail)

        // flecha sleek (la punta está en el punto exacto)
        val s = d * 1.05f
        arrow.reset()
        arrow.moveTo(x, y)
        arrow.lineTo(x + 0 * s, y + 21 * s)
        arrow.lineTo(x + 5.5f * s, y + 16 * s)
        arrow.lineTo(x + 9.5f * s, y + 24.5f * s)
        arrow.lineTo(x + 12.5f * s, y + 23 * s)
        arrow.lineTo(x + 8.6f * s, y + 14.8f * s)
        arrow.lineTo(x + 15.5f * s, y + 14.8f * s)
        arrow.close()
        body.alpha = (a * 0.96f).toInt()
        c.drawPath(arrow, body)
        stroke.color = accent
        stroke.alpha = a
        c.drawPath(arrow, stroke)

        postInvalidateOnAnimation()
    }
}
