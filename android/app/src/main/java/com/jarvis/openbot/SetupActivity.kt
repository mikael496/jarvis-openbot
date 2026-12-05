package com.jarvis.openbot

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Primer arranque guiado por voz: Jarvis habla y pregunta, una cosa por pantalla.
 * Nombre → frase secreta → permisos (en cadena) → conectar el agente (lee el portapapeles) → listo.
 */
class SetupActivity : Activity() {
    private enum class Step { HELLO, NAME, PASS, PERMS, AGENT, PHOTO, DONE }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var orb: OrbView
    private lateinit var speech: TextView
    private lateinit var heard: TextView
    private lateinit var content: LinearLayout
    private lateinit var listener: Listener
    private var step = Step.HELLO
    private var stepJob: Job? = null
    private var listenJob: Job? = null

    // permisos
    private var walkingPerms = false
    private var permIndex = 0
    private var permRows: LinearLayout? = null

    // agente
    private var agentName = ""
    private var setupMsg = ""
    private var foundUrl: String? = null
    private var foundSecret: String? = null
    private var agentRows: LinearLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        listener = Listener(this)
        VoiceDownload.ensure(this)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Ui.dp(this@SetupActivity, 24), Ui.dp(this@SetupActivity, 36), Ui.dp(this@SetupActivity, 24), Ui.dp(this@SetupActivity, 32))
        }
        orb = OrbView(this)
        col.addView(orb, LinearLayout.LayoutParams(Ui.dp(this, 240), Ui.dp(this, 240)))
        speech = Ui.text(this, "", 23f, bold = true).apply { setPadding(0, Ui.dp(this@SetupActivity, 18), 0, 0) }
        heard = Ui.text(this, "", 19f, Ui.ACCENT).apply { setPadding(0, Ui.dp(this@SetupActivity, 12), 0, Ui.dp(this@SetupActivity, 8)) }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(speech, matchWrap()); col.addView(heard, matchWrap()); col.addView(content, matchWrap())
        setContentView(ScrollView(this).apply { isFillViewport = true; setBackgroundColor(Ui.BG); addView(col) })

        go(if (intent.getStringExtra(EXTRA_STEP) == "agent") Step.AGENT else Step.HELLO)
    }

    private fun matchWrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    private fun space(h: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, Ui.dp(this@SetupActivity, h)) }

    // ---------------------------------------------------------------- pasos

    private fun go(s: Step) {
        stepJob?.cancel(); listenJob?.cancel(); listener.cancel(); Speaker.stop()
        step = s
        content.removeAllViews(); heard.text = ""; orb.state = OrbView.State.IDLE
        stepJob = scope.launch {
            when (s) {
                Step.HELLO -> hello()
                Step.NAME -> name()
                Step.PASS -> pass()
                Step.PERMS -> perms()
                Step.AGENT -> agent()
                Step.PHOTO -> photo()
                Step.DONE -> done()
            }
        }
    }

    private suspend fun hello() {
        content.addView(space(24))
        content.addView(Ui.primary(this, "Empezar") {
            val need = mutableListOf<String>()
            if (!granted(Manifest.permission.RECORD_AUDIO)) need += Manifest.permission.RECORD_AUDIO
            if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) need += Manifest.permission.POST_NOTIFICATIONS
            if (need.isEmpty()) go(Step.NAME) else requestPermissions(need.toTypedArray(), REQ_MIC)
        })
        jarvis("Hola, soy Jarvis.\nToca Empezar y te hago unas preguntas rápidas.")
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == REQ_MIC && step == Step.HELLO) go(Step.NAME)
    }

    private suspend fun name() {
        var n = ""
        var q = "¿Cómo te llamas?"
        while (n.isBlank()) { n = cleanName(ask(q)); q = "Perdona, ¿cómo te llamas?" }
        Prefs.setOwnerName(this, n)
        heard.text = n
        jarvis("Mucho gusto, $n.")
        go(Step.PASS)
    }

    private suspend fun pass() {
        var q = "Ahora inventa una frase secreta, por ejemplo: la luna es de queso.\nAsí sabré que eres tú. Dímela."
        while (true) {
            val p1 = ask(q, secret = true)
            q = "Dime tu frase secreta."
            if (norm(p1).length < 6) { jarvis("Es muy corta. Usa varias palabras."); continue }
            val p2 = ask("Repítela una vez más.", secret = true)
            if (norm(p1) != norm(p2)) { jarvis("No coincidió. Probemos otra vez."); continue }
            Prefs.setPassphrase(this, p1)
            heard.text = "Frase guardada ✓"
            jarvis("Perfecto. La guardé cifrada en tu celular.")
            go(Step.PERMS); return
        }
    }

    // ---------- permisos en cadena ----------
    private data class Perm(val label: String, val hint: String, val ok: () -> Boolean, val open: () -> Unit)

    private val permList: List<Perm> by lazy {
        val l = mutableListOf(
            Perm("Aparecer sobre otras apps", "Activa Jarvis y regresa.",
                { Settings.canDrawOverlays(this) },
                { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }),
            Perm("Que la batería no me apague", "Toca Permitir.",
                { getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) },
                { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) }),
        )
        if (Build.VERSION.SDK_INT >= 34) l += Perm("Aparecer con la pantalla bloqueada", "Activa Jarvis y regresa.",
            { getSystemService(NotificationManager::class.java).canUseFullScreenIntent() },
            { startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName"))) })
        l += Perm("Controlar el celular por ti",
            "Toca Jarvis, control del celular, actívalo y acepta. Si no lo ves, entra en Aplicaciones instaladas.",
            { accessibilityOn() }, { openAccessibility() })
        l
    }

    private fun accessibilityOn(): Boolean {
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return s.contains("$packageName/")
    }

    private fun openAccessibility() {
        val cn = ComponentName(this, PhoneControlService::class.java).flattenToString()
        val direct = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
            .putExtra(Intent.EXTRA_COMPONENT_NAME, cn)
        if (runCatching { startActivity(direct) }.isFailure) startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun renderPermRows() {
        val box = permRows ?: return
        box.removeAllViews()
        for (p in permList) {
            val ok = p.ok()
            box.addView(Ui.text(this, (if (ok) "✓  " else "○  ") + p.label, 17f, if (ok) Ui.ACCENT else Color.WHITE).apply {
                gravity = Gravity.START; setPadding(0, Ui.dp(this@SetupActivity, 6), 0, Ui.dp(this@SetupActivity, 6))
            })
        }
    }

    private suspend fun perms() {
        if (permList.all { it.ok() }) { go(Step.AGENT); return }
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(this@SetupActivity, 24), 0, 0, 0) }
        permRows = rows
        content.addView(rows, matchWrap())
        renderPermRows()
        content.addView(space(20))
        content.addView(Ui.primary(this, "Dar permisos") { walkingPerms = true; permIndex = 0; nextPerm() })
        content.addView(Ui.link(this, "Ahora no") { go(Step.AGENT) })
        jarvis("Necesito unos permisos para escucharte aunque la pantalla esté apagada.\nTe llevo a cada uno.")
    }

    private fun nextPerm() {
        renderPermRows()
        val i = (permIndex until permList.size).firstOrNull { !permList[it].ok() }
        if (i == null) {
            walkingPerms = false
            stepJob?.cancel()
            stepJob = scope.launch {
                jarvis(if (permList.all { it.ok() }) "Listo, ya tengo todo." else "Bien. Lo que falte lo puedes activar luego en ajustes.")
                go(Step.AGENT)
            }
            return
        }
        permIndex = i + 1
        val p = permList[i]
        stepJob?.cancel()
        stepJob = scope.launch {
            jarvis(p.hint)
            runCatching { p.open() }.onFailure { nextPerm() }
        }
    }

    override fun onResume() {
        super.onResume()
        if (step == Step.PERMS && walkingPerms) { Speaker.stop(); nextPerm() }
    }

    // ---------- conectar el agente ----------
    private suspend fun agent() {
        intent.getStringExtra(EXTRA_AGENT_NAME)?.let { agentAsk(it); return }
        var n = ""
        var q = "Ahora conectemos tu agente de OpenBot, el que ya tienes. ¿Cómo se llama?\nSi todavía no tienes ninguno, di: Jarvis."
        while (n.isBlank()) { n = cleanName(ask(q, default = "Jarvis")); q = "Perdona, ¿cómo se llama tu agente?" }
        agentAsk(n)
    }

    /** Por defecto el agente se llama Jarvis; si el usuario tiene otro, lo pregunta. */
    private suspend fun agentAsk(a: String) {
        content.removeAllViews()
        agentName = a; foundUrl = null; foundSecret = null
        heard.text = a
        setupMsg = setupMessage(a)
        copy(setupMsg)

        content.addView(Ui.text(this,
            "1. Abre el chat de $a en OpenBot y pégale el mensaje. Ya lo copié.\n" +
            "2. Copia el enlace que te dé. Luego, en la tarjeta de la routine, toca Regenerar y copia el secreto.\n" +
            "3. Vuelve aquí. Yo los leo solo.", 16f, Ui.DIM).apply { gravity = Gravity.START }, matchWrap())
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(this@SetupActivity, 24), Ui.dp(this@SetupActivity, 12), 0, Ui.dp(this@SetupActivity, 12)) }
        agentRows = rows
        content.addView(rows, matchWrap())
        renderAgentRows()
        content.addView(Ui.primary(this, "Abrir OpenBot") { openOpenBot() })
        content.addView(Ui.link(this, "Copiar el mensaje otra vez") { copy(setupMsg); heard.text = "Copiado ✓" })
        content.addView(Ui.link(this, "Pegar a mano") { manualAgent() })
        content.addView(Ui.link(this, "Hacerlo después") { go(Step.DONE) })
        jarvis("Copié un mensaje para $a. Abre OpenBot, entra a su chat y pégaselo. Copia el enlace y el secreto, y vuelve. Yo los leo solo.")
    }

    private fun renderAgentRows() {
        val box = agentRows ?: return
        box.removeAllViews()
        listOf("Enlace" to foundUrl, "Secreto" to foundSecret).forEach { (label, v) ->
            box.addView(Ui.text(this, (if (v != null) "✓  " else "○  ") + label, 17f, if (v != null) Ui.ACCENT else Color.WHITE).apply {
                gravity = Gravity.START; setPadding(0, Ui.dp(this@SetupActivity, 4), 0, Ui.dp(this@SetupActivity, 4))
            })
        }
    }

    private fun openOpenBot() {
        val i = packageManager.getLaunchIntentForPackage(OPENBOT_PKG)
        if (i != null) startActivity(i)
        else runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$OPENBOT_PKG"))) }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android solo deja leer el portapapeles cuando la app tiene el foco.
        if (hasFocus && step == Step.AGENT && agentName.isNotBlank()) readClipboard()
    }

    private fun readClipboard() {
        val clip = runCatching {
            getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
        }.getOrNull() ?: return
        if (clip == setupMsg) return
        val hadUrl = foundUrl != null; val hadSecret = foundSecret != null
        Regex("https://[^\\s\"'<>()\\[\\]`]+").findAll(clip).map { it.value.trimEnd('.', ',', ';') }
            .firstOrNull { !it.startsWith(Prefs.ntfyServer(this)) }?.let { foundUrl = it }
        Regex("whsec_[A-Za-z0-9+/=_-]+").find(clip)?.let { foundSecret = it.value }
        if (foundUrl != null && !hadUrl || foundSecret != null && !hadSecret) {
            renderAgentRows()
            stepJob?.cancel()
            stepJob = scope.launch {
                when {
                    foundUrl != null && foundSecret != null -> finishAgent(foundUrl!!, foundSecret!!)
                    foundUrl != null -> jarvis("Tengo el enlace. Ahora copia el secreto y vuelve.")
                    else -> jarvis("Tengo el secreto. Ahora copia el enlace y vuelve.")
                }
            }
        }
    }

    private suspend fun finishAgent(url: String, secret: String) {
        val list = Prefs.directAgents(this).filter { norm(it.name) != norm(agentName) } + DirectAgent(agentName, url, secret)
        Prefs.saveDirectAgents(this, list)
        Prefs.setMode(this, Prefs.MODE_DIRECT)
        heard.text = "$agentName conectado ✓"
        jarvis("Listo, $agentName está conectado.")
        go(Step.PHOTO)
    }

    private fun manualAgent() {
        content.removeAllViews()
        val url = field("Enlace (https://…)", false)
        val sec = field("Secreto (whsec_…)", true)
        content.addView(url, matchWrap()); content.addView(sec, matchWrap())
        content.addView(space(12))
        content.addView(Ui.primary(this, "Guardar") {
            val u = url.text.toString().trim(); val s = sec.text.toString().trim()
            if (!u.startsWith("https://") || s.isBlank()) { heard.text = "Falta el enlace (https://…) o el secreto"; return@primary }
            stepJob?.cancel(); stepJob = scope.launch { finishAgent(u, s) }
        })
        content.addView(Ui.link(this, "Hacerlo después") { go(Step.DONE) })
    }

    private fun setupMessage(agent: String): String {
        val owner = Prefs.ownerName(this).ifBlank { "mi dueño" }
        return "Crea para ti una routine llamada \"Jarvis\" con disparador Webhook (sin tipo de evento ni filtros), " +
            "usando openbot.create_webhook_routine, con exactamente estas instrucciones:\n\n" +
            DirectBackend.routineInstructions(agent, owner, Prefs.ntfyUrl(this)) +
            "\n\nCuando la crees, muéstrame el enlace del webhook (y su secreto whsec_… si lo puedes ver)."
    }

    // ---------- foto del agente ----------
    private suspend fun photo() {
        if (agentName.isBlank()) { go(Step.DONE); return }
        content.addView(space(12))
        content.addView(Ui.primary(this, "Elegir foto") {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_PICK)
        })
        content.addView(Ui.link(this, "Ahora no") { go(Step.DONE) })
        jarvis("Ahora ponle su foto a $agentName.\nEn OpenBot toma una captura donde se vea su foto y elígela aquí. Luego la recortas.")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == REQ_PICK && resultCode == RESULT_OK && uri != null) {
            startActivityForResult(Intent(this, CropActivity::class.java).setData(uri)
                .putExtra(CropActivity.EXTRA_AGENT, agentName).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), REQ_CROP)
        } else if (requestCode == REQ_CROP && step == Step.PHOTO) {
            if (resultCode == RESULT_OK) { orb.setAvatar(Avatars.get(this, agentName).first); orb.color = Avatars.get(this, agentName).second }
            go(Step.DONE)
        }
    }

    // ---------- listo ----------
    private suspend fun done() {
        if (!VoskModel.isReady(this)) {
            orb.state = OrbView.State.SPEAKING
            speech.text = "Un momento, estoy preparando mi oído…"
            Speaker.say("Un momento, estoy preparando mi oído.")
            VoiceDownload.ensure(this)
            while (!VoskModel.isReady(this)) {
                val err = VoiceDownload.error
                if (err != null && !VoiceDownload.running) {
                    content.removeAllViews()
                    heard.text = "No pude descargar (¿hay internet?)"
                    val retry = CompletableDeferred<Unit>()
                    content.addView(Ui.primary(this, "Reintentar") { retry.complete(Unit) })
                    retry.await()
                    content.removeAllViews()
                    VoiceDownload.ensure(this)
                }
                heard.text = "${VoiceDownload.progress.coerceAtLeast(0)}%"
                delay(400)
            }
        }
        Prefs.setSetupDone(this, true)
        Prefs.setEnabled(this, true)
        HomeActivity.startListening(this)
        val owner = Prefs.ownerName(this)
        val ag = Prefs.agents(this).firstOrNull()
        heard.text = ""
        jarvis(if (ag != null) "Todo listo, $owner.\nCuando me necesites, di: oye ${wakeName(ag).replaceFirstChar { it.titlecase() }}."
            else "Todo listo, $owner.\nCuando conectes tu agente podrás llamarlo por su nombre.")
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    // ---------------------------------------------------------------- voz

    private suspend fun jarvis(text: String) {
        speech.text = text
        orb.state = OrbView.State.SPEAKING
        Speaker.say(text.replace("\n", " "))
        orb.state = OrbView.State.IDLE
    }

    /** Pregunta en voz alta y espera la respuesta (hablada o escrita). */
    private suspend fun ask(question: String, secret: Boolean = false, default: String? = null): String {
        content.removeAllViews()
        heard.text = ""
        jarvis(question)
        val answer = CompletableDeferred<String>()
        val typeBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val input = field(if (secret) "Escríbela aquí" else "Escribe aquí", secret)
        val submit = {
            val t = input.text.toString().trim()
            if (t.isNotBlank()) { listenJob?.cancel(); listener.cancel(); answer.complete(t) }
        }
        input.imeOptions = EditorInfo.IME_ACTION_DONE
        input.setOnEditorActionListener { _, _, _ -> submit(); true }
        typeBox.addView(input, matchWrap())
        typeBox.addView(Ui.primary(this, "Listo") { submit() })

        content.addView(space(8))
        content.addView(Ui.mic(this) { startListen(answer, secret) }, LinearLayout.LayoutParams(Ui.dp(this, 76), Ui.dp(this, 76)))
        content.addView(Ui.link(this, "⌨  Prefiero escribir") {
            listenJob?.cancel(); listener.cancel(); orb.state = OrbView.State.IDLE; heard.text = ""
            typeBox.visibility = View.VISIBLE
            input.requestFocus()
        })
        content.addView(typeBox, matchWrap())
        if (default != null) content.addView(Ui.link(this, "Usar \"$default\"") {
            listenJob?.cancel(); listener.cancel(); answer.complete(default)
        })
        startListen(answer, secret)
        val r = answer.await()
        content.removeAllViews()
        return r
    }

    private fun startListen(answer: CompletableDeferred<String>, secret: Boolean) {
        listenJob?.cancel(); listener.cancel()
        listenJob = scope.launch {
            orb.state = OrbView.State.LISTENING
            heard.text = "Te escucho…"
            val r = listener.listen(
                onLevel = { orb.setLevel(it) },
                onPartial = { heard.text = if (secret) "•".repeat(it.length.coerceAtMost(24)) else it },
            )
            orb.state = OrbView.State.IDLE
            if (r != null) {
                heard.text = if (secret) "••••••" else r
                answer.complete(r)
            } else heard.text = "No te escuché. Toca el micrófono 🎤"
        }
    }

    private fun field(hint: String, secret: Boolean) = EditText(this).apply {
        this.hint = hint
        setTextColor(Color.WHITE); setHintTextColor(Ui.DIM); textSize = 18f
        inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun copy(text: String) =
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Jarvis", text))

    override fun onDestroy() { scope.cancel(); listener.destroy(); Speaker.stop(); super.onDestroy() }

    companion object {
        const val EXTRA_STEP = "step"
        const val EXTRA_AGENT_NAME = "agentName"
        private const val REQ_MIC = 3
        private const val REQ_PICK = 4
        private const val REQ_CROP = 5
        const val OPENBOT_PKG = "run.openbot.mobile"
    }
}
