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
import android.widget.RadioButton
import android.widget.RadioGroup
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
    private val pinField by lazy {
        input("PIN del celular (opcional, solo se guarda aquí, cifrado)", Prefs.pin(this), secret = true, number = true)
    }
    private val prefix by lazy {
        CheckBox(this).apply {
            text = "Exigir \"oye/hey\" antes del nombre (menos falsas alarmas)"
            setTextColor(Color.WHITE)
            isChecked = Prefs.requirePrefix(this@MainActivity)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (28 * d).toInt(), (20 * d).toInt(), (40 * d).toInt())
            setBackgroundColor(Color.rgb(11, 18, 32))
        }
        setContentView(ScrollView(this).apply { addView(col); setBackgroundColor(Color.rgb(11, 18, 32)) })

        col.addView(title("Ajustes", 26f))
        col.addView(button("Repetir la configuración guiada (por voz)") {
            startActivity(Intent(this, SetupActivity::class.java)); finish()
        })

        // ---------- 1. Agentes ----------
        col.addView(title("1. Tus agentes", 18f))
        // El modo VPS queda escondido en "Avanzado" (al final).
        val advBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val directBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bridgeBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val modeGroup = RadioGroup(this)
        val rDirect = RadioButton(this).apply {
            id = View.generateViewId(); text = "Servidor de OpenBot (el que compras en la app de OpenBot)"; setTextColor(Color.WHITE)
        }
        val rBridge = RadioButton(this).apply {
            id = View.generateViewId(); text = "VPS propio con el puente Jarvis"; setTextColor(Color.WHITE)
        }
        modeGroup.addView(rDirect); modeGroup.addView(rBridge)
        advBox.addView(text("Tipo de servidor:"))
        advBox.addView(modeGroup)
        col.addView(directBox); advBox.addView(bridgeBox)
        fun showMode() {
            val direct = Prefs.mode(this) == Prefs.MODE_DIRECT
            directBox.visibility = if (direct) View.VISIBLE else View.GONE
            bridgeBox.visibility = if (direct) View.GONE else View.VISIBLE
            if (::agentsBox.isInitialized) renderAgents(Prefs.agents(this))
        }
        if (Prefs.mode(this) == Prefs.MODE_DIRECT) rDirect.isChecked = true else rBridge.isChecked = true
        modeGroup.setOnCheckedChangeListener { _, checked ->
            Prefs.setMode(this, if (checked == rDirect.id) Prefs.MODE_DIRECT else Prefs.MODE_BRIDGE)
            showMode()
        }

        // --- modo directo ---
        val owner = input("Tu nombre (para que el agente sepa quién es el dueño)", Prefs.ownerName(this))
        val pass = input(
            if (Prefs.hasPassphrase(this)) "Contraseña hablada: configurada ✓ (escribe otra para cambiarla)"
            else "Contraseña hablada (ej. la luna es de queso)", "", secret = true
        )
        directBox.addView(owner); directBox.addView(pass)
        directBox.addView(button("Guardar nombre y contraseña") {
            Prefs.setOwnerName(this, owner.text.toString())
            val p = pass.text.toString()
            if (p.isNotBlank()) {
                if (norm(p).length < 6) { say("La contraseña es muy corta: usa una frase de varias palabras."); return@button }
                Prefs.setPassphrase(this, p); pass.setText("")
                pass.hint = "Contraseña hablada: configurada ✓ (escribe otra para cambiarla)"
            }
            say("Guardado.")
        })
        directBox.addView(text("Canal privado de respuestas (no lo compartas):\n${Prefs.ntfyUrl(this)}").apply {
            setTextIsSelectable(true); setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
        })
        directBox.addView(text("Agregar un agente: en OpenBot, abre el chat del agente y pega las instrucciones (botón de abajo). " +
            "Él crea la routine y te muestra el enlace; en la tarjeta toca regenerar para ver el secreto. Pega ambos aquí."))
        val newName = input("Nombre del agente (ej. Jarvis)", "")
        directBox.addView(newName)
        directBox.addView(button("Copiar instrucciones para pegarle al agente") {
            val n = newName.text.toString().trim().ifBlank { "tu agente" }
            copy(setupMessage(n))
            say("Copiado. Pégalo en el chat de $n en OpenBot.")
        })
        val newUrl = input("Enlace del webhook (https://…)", "")
        val newSecret = input("Secreto del webhook (whsec_…)", "", secret = true)
        directBox.addView(newUrl); directBox.addView(newSecret)
        directBox.addView(button("Agregar agente") {
            val n = newName.text.toString().trim()
            val u = newUrl.text.toString().trim()
            val sec = newSecret.text.toString().trim()
            if (n.isBlank() || !u.startsWith("https://") || sec.isBlank()) {
                say("Falta el nombre, el enlace (https://…) o el secreto."); return@button
            }
            val list = Prefs.directAgents(this).filter { norm(it.name) != norm(n) } + DirectAgent(n, u, sec)
            Prefs.saveDirectAgents(this, list)
            newName.setText(""); newUrl.setText(""); newSecret.setText("")
            renderAgents(Prefs.agents(this))
            say("$n agregado. Di \"oye ${wakeName(n)}\".")
        })

        // --- modo VPS ---
        val server = input("URL del puente (ej. http://100.x.y.z:8787)", Prefs.serverUrl(this))
        val token = input("Token de la app", Prefs.appToken(this), secret = true)
        bridgeBox.addView(server); bridgeBox.addView(token)
        bridgeBox.addView(button("Guardar y probar conexión") {
            Prefs.save(this, server.text.toString(), token.text.toString(), pinField.text.toString(), prefix.isChecked)
            refreshAgents()
        })

        // ---------- Opciones ----------
        col.addView(title("Opciones", 18f))
        col.addView(pinField); col.addView(prefix)
        col.addView(button("Guardar opciones") {
            Prefs.save(this, Prefs.serverUrl(this), Prefs.appToken(this), pinField.text.toString(), prefix.isChecked)
            say("Opciones guardadas.")
        })
        showMode()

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
            Prefs.setEnabled(this, true)
            WakeService.start(this)
            say("Escuchando. Di \"oye\" + el nombre de tu agente.")
        })
        col.addView(button("Probar ahora sin decir el nombre") {
            WakeService.pause()
            val a = Prefs.agents(this).firstOrNull() ?: "Jarvis"
            WakeService.launchIsland(this, a)
        })
        col.addView(button("Apagar") { Prefs.setEnabled(this, false); WakeService.start(this, WakeService.ACTION_STOP); say("Apagado.") })

        col.addView(button("Avanzado ▸") {
            advBox.visibility = if (advBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        })
        col.addView(advBox)

        status = text("").apply { setTextColor(Color.rgb(56, 189, 248)); setPadding(0, (16 * d).toInt(), 0, 0) }
        col.addView(status)

        renderAgents(Prefs.agents(this))

    }

    private fun setupMessage(agent: String): String {
        val owner = Prefs.ownerName(this).ifBlank { "mi dueño" }
        return "Crea para ti una routine llamada \"Jarvis\" con disparador Webhook (sin tipo de evento ni filtros), " +
            "usando openbot.create_webhook_routine, con exactamente estas instrucciones:\n\n" +
            DirectBackend.routineInstructions(agent, owner, Prefs.ntfyUrl(this)) +
            "\n\nCuando la crees, muéstrame el enlace del webhook."
    }

    private fun copy(text: String) {
        val cm = getSystemService(android.content.ClipboardManager::class.java)
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Jarvis", text))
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
        if (list.isEmpty()) { agentsBox.addView(text("(todavía no hay agentes: agrégalos en el paso 1)")); return }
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
            if (Prefs.mode(this) == Prefs.MODE_DIRECT) row.addView(Button(this).apply {
                text = "Quitar"
                setOnClickListener {
                    Prefs.saveDirectAgents(this@MainActivity, Prefs.directAgents(this@MainActivity).filter { it.name != a })
                    renderAgents(Prefs.agents(this@MainActivity))
                }
            })
            agentsBox.addView(row)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        val agent = pickingFor
        if (requestCode == REQ_PHOTO && resultCode == RESULT_OK && uri != null && agent != null) {
            startActivity(Intent(this, CropActivity::class.java).setData(uri).putExtra(CropActivity.EXTRA_AGENT, agent)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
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

    override fun onResume() { super.onResume(); if (::agentsBox.isInitialized) renderAgents(Prefs.agents(this)) }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object { private const val REQ_PHOTO = 7 }
}
