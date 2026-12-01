package com.jarvis.openbot

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Pantalla de configuración: servidor, permisos, fotos de los agentes y encendido. */
class MainActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var status: TextView
    private lateinit var agentsBox: LinearLayout
    private var pickingFor: String? = null
    private val d by lazy { resources.displayMetrics.density }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (28 * d).toInt(), (20 * d).toInt(), (40 * d).toInt())
            setBackgroundColor(Color.rgb(11, 18, 32))
        }
        setContentView(ScrollView(this).apply { addView(col); setBackgroundColor(Color.rgb(11, 18, 32)) })

        col.addView(title("Jarvis para OpenBot", 26f))
        col.addView(text("Di \"oye\" + el nombre de un agente (por ejemplo \"oye Jorge\") y te responde ese agente."))

        col.addView(title("1. Servidor", 18f))
        val server = input("URL del puente (ej. http://100.x.y.z:8787)", Prefs.serverUrl(this))
        val token = input("Token de la app", Prefs.appToken(this), secret = true)
        val pin = input("PIN del celular (opcional, solo se guarda aquí, cifrado)", Prefs.pin(this), secret = true, number = true)
        val prefix = CheckBox(this).apply {
            text = "Exigir \"oye/hey\" antes del nombre (menos falsas alarmas)"
            setTextColor(Color.WHITE)
            isChecked = Prefs.requirePrefix(this@MainActivity)
        }
        listOf(server, token, pin, prefix).forEach(col::addView)
        col.addView(button("Guardar y probar conexión") {
            Prefs.save(this, server.text.toString(), token.text.toString(), pin.text.toString(), prefix.isChecked)
            refreshAgents()
        })

        col.addView(title("2. Permisos", 18f))
        col.addView(button("Micrófono y notificaciones") {
            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
            requestPermissions(perms.toTypedArray(), 1)
        })
        col.addView(button("Control del celular (Accesibilidad)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            say("Busca \"Jarvis: control del celular\" en Apps instaladas y actívalo.")
        })
        col.addView(button("Mostrar la isla sobre otras apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        col.addView(button("Que la batería no la apague") {
            val pm = getSystemService(PowerManager::class.java)
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } else say("Ya está.")
        })
        if (Build.VERSION.SDK_INT >= 34) col.addView(button("Permitir aparecer en pantalla bloqueada") {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
        })

        col.addView(title("3. Voz offline para \"oye <nombre>\"", 18f))
        col.addView(button("Descargar modelo de voz en español (40 MB)") {
            scope.launch {
                runCatching { VoskModel.download(this@MainActivity) { p -> runOnUiThread { say("Descargando… $p%") } } }
                    .onSuccess { say("Modelo listo.") }
                    .onFailure { say("No se pudo descargar: ${it.message}") }
            }
        })

        col.addView(title("4. Agentes y sus fotos", 18f))
        agentsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(agentsBox)

        col.addView(title("5. Encender", 18f))
        col.addView(button("Encender Jarvis") {
            if (!VoskModel.isReady(this)) { say("Primero descarga el modelo de voz (paso 3)."); return@button }
            WakeService.start(this)
            say("Escuchando. Di \"oye\" + el nombre de tu agente.")
        })
        col.addView(button("Probar ahora sin decir el nombre") {
            WakeService.pause()
            val a = Prefs.agents(this).firstOrNull() ?: "Jarvis"
            WakeService.launchIsland(this, a)
        })
        col.addView(button("Apagar") { WakeService.start(this, WakeService.ACTION_STOP); say("Apagado.") })

        status = text("").apply { setTextColor(Color.rgb(56, 189, 248)); setPadding(0, (16 * d).toInt(), 0, 0) }
        col.addView(status)

        renderAgents(Prefs.agents(this))
    }

    private fun refreshAgents() {
        say("Conectando…")
        scope.launch {
            try {
                val list = Prefs.client(this@MainActivity).agents()
                Prefs.saveAgents(this@MainActivity, list)
                renderAgents(list)
                say(if (list.isEmpty()) "Conectado, pero ningún agente tiene \"Local scripts\" activado en OpenBot."
                    else "Conectado. Agentes: ${list.joinToString()}")
            } catch (e: BridgeException) {
                say(e.speech)
            }
        }
    }

    private fun renderAgents(list: List<String>) {
        agentsBox.removeAllViews()
        if (list.isEmpty()) { agentsBox.addView(text("(prueba la conexión para ver tus agentes)")); return }
        for (a in list) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, (6 * d).toInt(), 0, (6 * d).toInt())
            }
            val img = ImageView(this).apply {
                setImageBitmap(Avatars.get(this@MainActivity, a).first)
                layoutParams = LinearLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt())
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) {
                        outline.setOval(0, 0, view.width, view.height)
                    }
                }
            }
            val label = text("  $a  ·  \"oye ${wakeName(a)}\"").apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val pick = Button(this).apply {
                text = "Foto"
                setOnClickListener {
                    pickingFor = a
                    startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_PHOTO)
                }
            }
            row.addView(img); row.addView(label); row.addView(pick)
            agentsBox.addView(row)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        val agent = pickingFor
        if (requestCode == REQ_PHOTO && resultCode == RESULT_OK && uri != null && agent != null) {
            runCatching { Avatars.saveFromUri(this, agent, uri) }
                .onSuccess { say("Foto de $agent guardada.") }
                .onFailure { say("No pude usar esa imagen.") }
            renderAgents(Prefs.agents(this))
        }
    }

    // ---------- UI helpers ----------
    private fun say(s: String) { status.text = s }

    private fun title(s: String, size: Float) = TextView(this).apply {
        text = s; textSize = size; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
        setPadding(0, (18 * d).toInt(), 0, (6 * d).toInt())
    }

    private fun text(s: String) = TextView(this).apply {
        text = s; textSize = 14f; setTextColor(Color.rgb(200, 205, 215))
    }

    private fun input(hint: String, value: String, secret: Boolean = false, number: Boolean = false) = EditText(this).apply {
        this.hint = hint
        setText(value)
        setTextColor(Color.WHITE)
        setHintTextColor(Color.rgb(120, 130, 150))
        inputType = when {
            number -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            secret -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object { private const val REQ_PHOTO = 7 }
}
