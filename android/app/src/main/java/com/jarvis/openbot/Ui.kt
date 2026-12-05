package com.jarvis.openbot

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView

/** Estilo común de las pantallas tipo Jarvis. */
object Ui {
    val BG = Color.rgb(5, 9, 18)
    val ACCENT = Color.rgb(56, 189, 248)
    val DIM = Color.rgb(140, 150, 170)

    fun dp(ctx: Context, v: Number) = (v.toFloat() * ctx.resources.displayMetrics.density).toInt()

    fun text(ctx: Context, s: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(ctx).apply {
        text = s; textSize = size; setTextColor(color); gravity = Gravity.CENTER
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setLineSpacing(0f, 1.15f)
    }

    /** Botón grande en forma de píldora. */
    fun primary(ctx: Context, s: String, onClick: () -> Unit) = text(ctx, s, 18f, Color.rgb(3, 12, 24), true).apply {
        background = GradientDrawable().apply { cornerRadius = dp(ctx, 32).toFloat(); setColor(ACCENT) }
        setPadding(dp(ctx, 28), dp(ctx, 16), dp(ctx, 28), dp(ctx, 16))
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** Enlace pequeño de texto. */
    fun link(ctx: Context, s: String, onClick: () -> Unit) = text(ctx, s, 15f, DIM).apply {
        setPadding(dp(ctx, 12), dp(ctx, 12), dp(ctx, 12), dp(ctx, 12))
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** Botón redondo del micrófono. */
    fun mic(ctx: Context, onClick: () -> Unit) = text(ctx, "🎤", 30f).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(Color.argb(40, 56, 189, 248)); setStroke(dp(ctx, 2), ACCENT)
        }
        val s = dp(ctx, 76)
        width = s; height = s
        isClickable = true
        setOnClickListener { onClick() }
    }
}
