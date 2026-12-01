package com.jarvis.openbot

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class JarvisApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_LISTEN, "Escuchando el nombre del agente", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_WAKE, "Agente activado", NotificationManager.IMPORTANCE_HIGH)
        )
        Speaker.init(this)
    }

    companion object {
        const val CH_LISTEN = "listen"
        const val CH_WAKE = "wake"
        lateinit var instance: JarvisApp
            private set
        /** Corre trabajo que debe sobrevivir a que se cierre la isla (acciones en el celular). */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }
}
