package com.jarvis.openbot

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Servicio de Accesibilidad: es lo que permite que el agente toque la pantalla, escriba,
 * lea lo que se ve y abra chats. Se activa a mano en Ajustes > Accesibilidad > Apps instaladas.
 */
class PhoneControlService : AccessibilityService() {

    /** Cursor visible del agente (se ve moverse antes de cada toque). */
    val cursor by lazy { CursorOverlay(this) }

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { cursor.hide(); if (instance === this) instance = null; super.onDestroy() }

    // ---------- básicos ----------
    private fun roots(): List<AccessibilityNodeInfo> {
        val list = windows.mapNotNull { it.root }
        return list.ifEmpty { listOfNotNull(rootInActiveWindow) }
    }

    private fun clickNode(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        while (n != null) {
            if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            n = n.parent
        }
        return false
    }

    private fun center(node: AccessibilityNodeInfo): Pair<Float, Float> {
        val r = Rect(); node.getBoundsInScreen(r)
        return r.exactCenterX() to r.exactCenterY()
    }

    suspend fun tap(x: Float, y: Float): Boolean {
        cursor.moveTo(x, y)
        cursor.click()
        return gesture(Path().apply { moveTo(x, y) }, 60)
    }

    /** Lleva el cursor al elemento y luego lo activa (se ve como si el agente lo tocara). */
    private suspend fun press(node: AccessibilityNodeInfo): Boolean {
        val (x, y) = center(node)
        cursor.moveTo(x, y)
        cursor.click()
        return clickNode(node) || gesture(Path().apply { moveTo(x, y) }, 60)
    }

    private suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long = 300) =
        gesture(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, ms)

    private suspend fun gesture(path: Path, ms: Long): Boolean = suspendCancellableCoroutine { cont ->
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build()
        val ok = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { if (cont.isActive) cont.resume(true) }
            override fun onCancelled(d: GestureDescription?) { if (cont.isActive) cont.resume(false) }
        }, null)
        if (!ok && cont.isActive) cont.resume(false)
    }

    private fun findByText(text: String, editable: Boolean? = null): AccessibilityNodeInfo? {
        val q = norm(text)
        for (root in roots()) {
            val found = root.findAccessibilityNodeInfosByText(text)
                .filter { editable == null || it.isEditable == editable }
            val exact = found.firstOrNull {
                norm(it.text?.toString() ?: it.contentDescription?.toString() ?: "") == q
            }
            (exact ?: found.firstOrNull())?.let { return it }
        }
        return null
    }

    private fun findById(id: String): AccessibilityNodeInfo? =
        roots().firstNotNullOfOrNull { it.findAccessibilityNodeInfosByViewId(id).firstOrNull() }

    private fun findByDesc(vararg descs: String): AccessibilityNodeInfo? {
        val wanted = descs.map { norm(it) }
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            val d = norm(n.contentDescription?.toString() ?: "")
            if (d.isNotEmpty() && wanted.any { d == it || d.startsWith(it) }) return n
            for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
            return null
        }
        return roots().firstNotNullOfOrNull { walk(it) }
    }

    // ---------- acciones ----------
    suspend fun tapText(text: String): Boolean {
        val node = findByText(text, editable = false) ?: findByDesc(text) ?: return false
        return press(node)
    }

    suspend fun type(text: String): Boolean {
        val node = roots().firstNotNullOfOrNull { it.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }
            ?: return false
        val (cx, cy) = center(node)
        cursor.moveTo(cx, cy)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    suspend fun scroll(down: Boolean) {
        fun scrollable(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.isScrollable) return n
            for (i in 0 until n.childCount) scrollable(n.getChild(i))?.let { return it }
            return null
        }
        val node = rootInActiveWindow?.let { scrollable(it) }
        val action = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        if (node?.performAction(action) == true) return
        val m = resources.displayMetrics
        val x = m.widthPixels / 2f
        if (down) swipe(x, m.heightPixels * 0.75f, x, m.heightPixels * 0.3f)
        else swipe(x, m.heightPixels * 0.3f, x, m.heightPixels * 0.75f)
    }

    fun global(action: String) {
        val a = when (action) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "lock" -> if (android.os.Build.VERSION.SDK_INT >= 28) GLOBAL_ACTION_LOCK_SCREEN else return
            else -> return
        }
        performGlobalAction(a)
    }

    /** Texto visible en pantalla, con coordenadas, para que el agente "vea". */
    fun readScreen(): String {
        val sb = StringBuilder()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 40 || sb.length > 3000) return
            val t = n.text?.toString()?.takeIf { it.isNotBlank() }
                ?: n.contentDescription?.toString()?.takeIf { it.isNotBlank() }
            if (t != null && n.isVisibleToUser) {
                val r = Rect(); n.getBoundsInScreen(r)
                val kind = when {
                    n.isEditable -> "campo"
                    n.isClickable -> "botón"
                    else -> "texto"
                }
                sb.append("- [$kind @${r.centerX()},${r.centerY()}] ").append(t.take(120).replace('\n', ' ')).append('\n')
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        val pkg = rootInActiveWindow?.packageName ?: "?"
        sb.append("App en pantalla: $pkg\n")
        roots().forEach { walk(it, 0) }
        return sb.toString().take(3400)
    }

    // ---------- WhatsApp ----------
    suspend fun whatsappByName(ctx: Context, name: String, message: String, send: Boolean): String? {
        val launch = packageManager.getLaunchIntentForPackage("com.whatsapp")
            ?: return "[error] WhatsApp no está instalado"
        startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        delay(1800)
        val search = findById("com.whatsapp:id/menuitem_search")
            ?: findById("com.whatsapp:id/my_search_bar")
            ?: findByDesc("Buscar", "Search", "Pregunta a Meta AI o busca", "Preguntar a Meta AI o buscar")
            ?: return "[error] No encontré el buscador de WhatsApp"
        press(search)
        delay(800)
        if (!type(name)) return "[error] No pude escribir en el buscador"
        delay(1500)
        val result = findById("com.whatsapp:id/conversations_row_contact_name")
            ?.takeIf { norm(it.text?.toString() ?: "").contains(norm(name)) }
            ?: findByText(name, editable = false)
            ?: return "[error] No encontré el chat de $name"
        press(result)
        delay(1200)
        if (message.isNotBlank()) {
            val entry = findById("com.whatsapp:id/entry")
            if (entry != null) {
                entry.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                entry.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, message)
                })
                if (send) { delay(400); clickWhatsAppSend() }
            }
        }
        return null
    }

    suspend fun clickWhatsAppSend(): Boolean {
        val btn = findById("com.whatsapp:id/send") ?: findByDesc("Enviar", "Send") ?: return false
        return press(btn)
    }

    // ---------- Desbloqueo con PIN guardado en el celular ----------
    @Suppress("DEPRECATION")
    suspend fun unlock(pin: String): Boolean {
        val pm = getSystemService(PowerManager::class.java)
        val km = getSystemService(KeyguardManager::class.java)
        if (!pm.isInteractive) {
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "jarvis:unlock"
            )
            wl.acquire(3_000)
            delay(700)
        }
        if (!km.isKeyguardLocked) return true
        val m = resources.displayMetrics
        val x = m.widthPixels / 2f
        swipe(x, m.heightPixels * 0.85f, x, m.heightPixels * 0.3f, 250) // deslizar hacia arriba
        delay(900)
        for (digit in pin) {
            val key = findByText(digit.toString(), editable = false) ?: return false
            press(key)
            delay(120)
        }
        delay(300)
        if (km.isKeyguardLocked) { // algunos Samsung piden confirmar
            findByText("OK", false)?.let { clickNode(it) } ?: findByDesc("Intro", "Enter", "Aceptar")?.let { clickNode(it) }
            delay(800)
        }
        return !km.isKeyguardLocked
    }

    companion object {
        @Volatile var instance: PhoneControlService? = null
            private set
    }
}
