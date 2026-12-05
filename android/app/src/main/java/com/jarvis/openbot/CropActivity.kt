package com.jarvis.openbot

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.LinearLayout
import kotlin.math.max
import kotlin.math.min

/** Recorta la foto del agente: mueve el círculo con un dedo y agrándalo/achícalo con dos. */
class CropActivity : Activity() {
    private lateinit var crop: CropView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG; window.navigationBarColor = Ui.BG
        val agent = intent.getStringExtra(EXTRA_AGENT) ?: run { finish(); return }
        val uri = intent.data ?: run { finish(); return }
        val bmp = runCatching { load(uri) }.getOrNull() ?: run { finish(); return }
        crop = CropView(this, bmp)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setBackgroundColor(Ui.BG)
            setPadding(0, Ui.dp(this@CropActivity, 24), 0, Ui.dp(this@CropActivity, 24))
        }
        col.addView(Ui.text(this, "Pon el círculo sobre la foto de $agent", 18f, bold = true))
        col.addView(Ui.text(this, "Arrastra con un dedo · pellizca para cambiar el tamaño", 14f, Ui.DIM))
        col.addView(crop, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        col.addView(Ui.primary(this, "Usar esta foto") {
            runCatching { Avatars.saveBitmap(this, agent, crop.result()) }
            setResult(RESULT_OK); finish()
        })
        setContentView(col)
    }

    private fun load(uri: Uri): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= 1600) sample *= 2
        return contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }

    companion object { const val EXTRA_AGENT = "agent" }
}

private class CropView(ctx: Context, private val bmp: Bitmap) : View(ctx) {
    private val dst = RectF()
    private var cx = -1f; private var cy = -1f; private var r = 0f
    private var lastX = 0f; private var lastY = 0f
    private val shade = Paint().apply { color = Color.argb(170, 0, 0, 0) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Ui.ACCENT; strokeWidth = 6f }
    private val img = Paint(Paint.FILTER_BITMAP_FLAG)
    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            r = (r * d.scaleFactor).coerceIn(40f, min(dst.width(), dst.height()) / 2); clamp(); invalidate(); return true
        }
    })

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val s = min(w.toFloat() / bmp.width, h.toFloat() / bmp.height)
        val bw = bmp.width * s; val bh = bmp.height * s
        dst.set((w - bw) / 2, (h - bh) / 2, (w + bw) / 2, (h + bh) / 2)
        cx = dst.centerX(); cy = dst.centerY(); r = min(bw, bh) / 3
    }

    private fun clamp() {
        cx = cx.coerceIn(dst.left + r, dst.right - r); cy = cy.coerceIn(dst.top + r, dst.bottom - r)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y }
            MotionEvent.ACTION_MOVE -> if (!scaler.isInProgress && e.pointerCount == 1) {
                cx += e.x - lastX; cy += e.y - lastY; lastX = e.x; lastY = e.y; clamp(); invalidate()
            }
            MotionEvent.ACTION_POINTER_UP -> { lastX = e.x; lastY = e.y }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        c.drawBitmap(bmp, null, dst, img)
        val hole = Path().apply { fillType = Path.FillType.EVEN_ODD; addRect(dst, Path.Direction.CW); addCircle(cx, cy, r, Path.Direction.CW) }
        c.drawPath(hole, shade)
        c.drawCircle(cx, cy, r, ring)
    }

    fun result(): Bitmap {
        val s = bmp.width / dst.width()
        val side = (2 * r * s).toInt().coerceAtLeast(1)
        val left = ((cx - r - dst.left) * s).toInt().coerceIn(0, bmp.width - 1)
        val top = ((cy - r - dst.top) * s).toInt().coerceIn(0, bmp.height - 1)
        val w = min(side, bmp.width - left); val h = min(side, bmp.height - top)
        val sq = Bitmap.createBitmap(bmp, left, top, min(w, h), min(w, h))
        return Bitmap.createScaledBitmap(sq, 256, 256, true)
    }
}
