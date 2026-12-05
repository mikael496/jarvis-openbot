package com.jarvis.openbot

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Pantalla principal: la esfera de Jarvis. Toca la esfera para hablar; los ajustes van detrás del engranaje. */
class HomeActivity : Activity() {
    private lateinit var orb: OrbView
    private lateinit var titleView: TextView
    private lateinit var sub: TextView
    private lateinit var power: TextView
    private lateinit var chips: LinearLayout
    private lateinit var connect: View
    private lateinit var photo: TextView
    private var current: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Prefs.setupDone(this)) {
            startActivity(Intent(this, SetupActivity::class.java)); finish(); return
        }
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG

        val root = FrameLayout(this).apply { setBackgroundColor(Ui.BG) }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(Ui.dp(this@HomeActivity, 24), 0, Ui.dp(this@HomeActivity, 24), 0)
        }
        orb = OrbView(this).apply {
            setOnClickListener { talk() }
            setOnLongClickListener { toggle(); true }
        }
        col.addView(orb, LinearLayout.LayoutParams(Ui.dp(this@HomeActivity, 300), Ui.dp(this@HomeActivity, 300)))
        titleView = Ui.text(this, "", 26f, bold = true).apply { setPadding(0, Ui.dp(this@HomeActivity, 20), 0, 0) }
        sub = Ui.text(this, "", 15f, Ui.DIM).apply { setPadding(0, Ui.dp(this@HomeActivity, 8), 0, 0) }
        col.addView(titleView); col.addView(sub)
        photo = Ui.link(this, "") {
            current?.let { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_PHOTO) }
        }
        col.addView(photo)
        connect = Ui.primary(this, "Conectar mi agente") {
            startActivity(Intent(this, SetupActivity::class.java).putExtra(SetupActivity.EXTRA_STEP, "agent"))
        }.also { b ->
            col.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(this@HomeActivity, 24)
            })
        }
        chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(this@HomeActivity, 28)
            })
        root.addView(col, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // Engranaje (ajustes) arriba a la derecha
        root.addView(Ui.text(this, "⚙", 26f, Ui.DIM).apply {
            setPadding(Ui.dp(this@HomeActivity, 18), Ui.dp(this@HomeActivity, 18), Ui.dp(this@HomeActivity, 18), Ui.dp(this@HomeActivity, 18))
            setOnClickListener { startActivity(Intent(this@HomeActivity, MainActivity::class.java)) }
        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            topMargin = Ui.dp(this@HomeActivity, 16)
        })
        // Encendido abajo
        power = Ui.text(this, "", 15f).apply {
            setPadding(Ui.dp(this@HomeActivity, 22), Ui.dp(this@HomeActivity, 10), Ui.dp(this@HomeActivity, 22), Ui.dp(this@HomeActivity, 10))
            setOnClickListener { toggle() }
        }
        root.addView(power, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = Ui.dp(this@HomeActivity, 36) })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (!Prefs.setupDone(this)) return
        startListening(this)
        render()
        orb.postDelayed({ if (!isFinishing) render() }, 600)
    }

    private fun render() {
        val agents = Prefs.agents(this)
        if (current == null || current !in agents) current = agents.firstOrNull()
        val a = current
        val on = Prefs.enabled(this) && WakeService.running
        if (a != null) {
            val (bmp, color) = Avatars.get(this, a)
            orb.setAvatar(bmp); orb.color = color
            titleView.text = "Di \"oye ${wakeName(a).replaceFirstChar { it.titlecase() }}\""
        } else {
            orb.setAvatar(null); orb.color = Ui.ACCENT
            titleView.text = "Hola${Prefs.ownerName(this).let { if (it.isBlank()) "" else ", $it" }}"
        }
        sub.text = when {
            a == null -> "Aún no tengo un agente conectado."
            !VoskModel.isReady(this) -> "Me falta descargar mi oído. Ábreme en ajustes."
            on -> "Te escucho aunque la pantalla esté apagada.\nO toca la esfera para hablar ahora."
            else -> "Estoy apagado. Toca la esfera para hablar."
        }
        connect.visibility = if (a == null) View.VISIBLE else View.GONE
        photo.visibility = if (a == null) View.GONE else View.VISIBLE
        if (a != null) photo.text = if (Avatars.hasPhoto(this, a)) "📷  Cambiar la foto de $a" else "📷  Ponle la foto de $a"
        orb.state = if (on || a == null) OrbView.State.IDLE else OrbView.State.OFF
        power.text = if (on) "●  Encendido" else "○  Apagado"
        power.setTextColor(if (on) Ui.ACCENT else Ui.DIM)
        power.background = GradientDrawable().apply {
            cornerRadius = Ui.dp(this@HomeActivity, 22).toFloat()
            setStroke(Ui.dp(this@HomeActivity, 1), if (on) Ui.ACCENT else Ui.DIM)
        }
        renderChips(agents)
    }

    private fun renderChips(agents: List<String>) {
        chips.removeAllViews()
        if (agents.size < 2) return
        for (a in agents) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(Ui.dp(this@HomeActivity, 10), 0, Ui.dp(this@HomeActivity, 10), 0)
                alpha = if (a == current) 1f else 0.55f
                setOnClickListener { current = a; render() }
            }
            item.addView(ImageView(this).apply {
                setImageBitmap(Avatars.get(this@HomeActivity, a).first)
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setOval(0, 0, view.width, view.height)
                }
            }, LinearLayout.LayoutParams(Ui.dp(this@HomeActivity, 52), Ui.dp(this@HomeActivity, 52)))
            item.addView(Ui.text(this, a, 13f, Color.WHITE))
            chips.addView(item)
        }
    }

    private fun talk() {
        val a = current ?: run {
            startActivity(Intent(this, SetupActivity::class.java).putExtra(SetupActivity.EXTRA_STEP, "agent")); return
        }
        WakeService.pause()
        WakeService.launchIsland(this, a)
    }

    private fun toggle() {
        if (Prefs.enabled(this) && WakeService.running) {
            Prefs.setEnabled(this, false)
            WakeService.start(this, WakeService.ACTION_STOP)
        } else {
            Prefs.setEnabled(this, true)
            if (!startListening(this)) sub.text = "No puedo encender: falta el micrófono o mi oído. Revisa ajustes."
        }
        orb.postDelayed({ render() }, 350)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data; val a = current
        if (requestCode == REQ_PHOTO && resultCode == RESULT_OK && uri != null && a != null) {
            startActivity(Intent(this, CropActivity::class.java).setData(uri).putExtra(CropActivity.EXTRA_AGENT, a)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
    }

    companion object {
        private const val REQ_PHOTO = 9
        /** Enciende la escucha de "oye <nombre>" si todo está listo. */
        fun startListening(ctx: Context): Boolean {
            if (!Prefs.setupDone(ctx) || !Prefs.enabled(ctx) || !VoskModel.isReady(ctx) || Prefs.agents(ctx).isEmpty()) return false
            if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false
            if (WakeService.running) return true
            return runCatching { WakeService.start(ctx) }.isSuccess
        }
    }
}
