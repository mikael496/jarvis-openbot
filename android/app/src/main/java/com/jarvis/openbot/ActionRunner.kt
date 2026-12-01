package com.jarvis.openbot

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Ejecuta las acciones que pidió el agente. Si pidió "read_screen", le manda lo que hay en
 * pantalla y sigue con su nueva respuesta (máx. 4 vueltas). Mientras trabaja, si la app tiene
 * permiso de "mostrarse sobre otras apps", deja la isla visible arriba.
 */
object ActionRunner {
    @Volatile var busy = false
        private set

    fun run(ctx: Context, agent: String, first: JSONArray) {
        busy = true
        JarvisApp.scope.launch {
            val overlay = IslandOverlay(ctx, agent)
            overlay.show()
            PhoneControlService.instance?.cursor?.color = Avatars.get(ctx, agent).second
            try {
                var actions = first
                var round = 0
                while (actions.length() > 0 && round < 4) {
                    round++
                    val screen = StringBuilder()
                    for (i in 0 until actions.length()) {
                        val a = actions.optJSONObject(i) ?: continue
                        overlay.status(describe(a))
                        val out = execute(ctx, a)
                        if (out != null) screen.append(out).append('\n')
                        delay(350)
                    }
                    if (screen.isEmpty() || !Session.valid()) break
                    overlay.status("Pensando…")
                    val r = Prefs.client(ctx).askAndWait(
                        agent, "Aquí está el resultado de tus acciones. Continúa con la tarea.", screen.toString()
                    )
                    overlay.speaking(r.optString("speech"))
                    Speaker.say(r.optString("speech"))
                    actions = r.optJSONArray("actions") ?: JSONArray()
                }
            } catch (e: BridgeException) {
                Speaker.say(e.speech)
            } catch (e: Exception) {
                Speaker.say("No pude terminar la acción.")
            } finally {
                overlay.hide()
                PhoneControlService.instance?.cursor?.hide()
                busy = false
                WakeService.resume(ctx)
            }
        }
    }

    private fun describe(a: JSONObject) = when (a.optString("type")) {
        "open_app" -> "Abriendo ${a.optString("name")}"
        "whatsapp_chat" -> "WhatsApp: ${a.optString("name", a.optString("phone"))}"
        "read_screen" -> "Mirando la pantalla"
        "unlock" -> "Desbloqueando"
        else -> a.optString("type")
    }

    /** Devuelve texto para el agente (solo read_screen o errores), o null. */
    private suspend fun execute(ctx: Context, a: JSONObject): String? {
        val pc = PhoneControlService.instance
        fun needA11y(): String? =
            if (pc == null) "[error] El control del celular (Accesibilidad) está desactivado." else null

        return when (a.optString("type")) {
            "open_app" -> if (Phone.openApp(ctx, a.optString("name"))) null else "[error] No encontré la app ${a.optString("name")}"
            "open_url" -> { Phone.openUrl(ctx, a.optString("url")); null }
            "dial" -> { Phone.dial(ctx, a.optString("phone")); null }
            "whatsapp_chat" -> {
                val phone = a.optString("phone")
                if (phone.isNotBlank()) {
                    Phone.whatsappByPhone(ctx, phone, a.optString("message"))
                    if (a.optBoolean("send") && pc != null) { delay(2500); pc.clickWhatsAppSend() }
                    null
                } else needA11y() ?: pc!!.whatsappByName(ctx, a.optString("name"), a.optString("message"), a.optBoolean("send"))
            }
            "tap_text" -> needA11y() ?: if (pc!!.tapText(a.optString("text"))) null else "[error] No vi \"${a.optString("text")}\" en pantalla"
            "tap" -> needA11y() ?: run { pc!!.tap(a.optDouble("x").toFloat(), a.optDouble("y").toFloat()); null }
            "type" -> needA11y() ?: if (pc!!.type(a.optString("text"))) null else "[error] No hay un campo de texto activo"
            "scroll" -> needA11y() ?: run { pc!!.scroll(a.optString("direction", "down") == "down"); null }
            "global" -> needA11y() ?: run { pc!!.global(a.optString("action")); null }
            "wait" -> { delay(a.optLong("ms", 1000).coerceIn(0, 10_000)); null }
            "read_screen" -> needA11y() ?: ("[pantalla]\n" + pc!!.readScreen())
            "unlock" -> {
                val pin = Prefs.pin(ctx)
                when {
                    !Session.isOwner -> "[error] Solo el dueño puede desbloquear."
                    pin.isBlank() -> "[error] No hay PIN guardado en la app."
                    else -> needA11y() ?: if (pc!!.unlock(pin)) null else "[error] No pude desbloquear."
                }
            }
            else -> "[error] Acción desconocida: ${a.optString("type")}"
        }
    }
}

/** Acciones que no necesitan Accesibilidad. */
object Phone {
    fun openApp(ctx: Context, name: String): Boolean {
        val pm = ctx.packageManager
        val q = norm(name)
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        ).map { it.activityInfo.packageName to norm(it.loadLabel(pm).toString()) }
        val pkg = apps.firstOrNull { it.second == q }?.first
            ?: apps.firstOrNull { it.second.startsWith(q) }?.first
            ?: apps.firstOrNull { it.second.contains(q) || q.contains(it.second) }?.first
            ?: return false
        val i = pm.getLaunchIntentForPackage(pkg) ?: return false
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    fun openUrl(ctx: Context, url: String) {
        if (!url.startsWith("http")) return
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun dial(ctx: Context, phone: String) {
        ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone.filter { it.isDigit() || it == '+' }))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun whatsappByPhone(ctx: Context, phone: String, message: String) {
        val digits = phone.filter { it.isDigit() }
        val uri = Uri.parse("https://wa.me/$digits" + if (message.isNotBlank()) "?text=" + Uri.encode(message) else "")
        val i = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(Intent(i).setPackage("com.whatsapp")) }
            .onFailure { ctx.startActivity(i) }
    }
}

/** La misma isla, pero flotando sobre otras apps mientras el agente trabaja. */
class IslandOverlay(private val ctx: Context, private val agent: String) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var view: IslandView? = null

    fun show() {
        if (!Settings.canDrawOverlays(ctx)) return
        val v = IslandView(ctx)
        val (bmp, color) = Avatars.get(ctx, agent)
        v.agentName = agent
        v.setAvatar(bmp, color)
        v.mode = IslandView.Mode.THINKING
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP
            y = (6 * ctx.resources.displayMetrics.density).toInt()
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        runCatching { wm.addView(v, lp); view = v }
    }

    fun status(text: String) { view?.apply { subtitle = text; mode = IslandView.Mode.THINKING } }
    fun speaking(text: String) { view?.apply { subtitle = text; mode = IslandView.Mode.BOT } }
    fun hide() { view?.let { runCatching { wm.removeView(it) } }; view = null }
}
