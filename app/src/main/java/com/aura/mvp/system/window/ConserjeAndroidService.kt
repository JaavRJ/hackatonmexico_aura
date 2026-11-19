package com.aura.mvp.system.window

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.provider.Settings
import timber.log.Timber

/**
 * Servicio Android que arranca y gestiona el ciclo de vida del [ConserjeOverlayService].
 *
 * Al iniciarse, verifica el permiso de overlay y muestra el FAB "Conserje".
 * Se inicia desde [com.aura.mvp.AuraApplication] al arrancar la app.
 */
class ConserjeAndroidService : Service() {

    companion object {
        const val EXTRA_GOAL = "goal"
        const val ACTION_OPEN_ASSISTANT = "com.aura.mvp.OPEN_ASSISTANT"
        /** Referencia global al overlay activo para que otras clases puedan llamar show/hide. */
        @Volatile
        var overlay: ConserjeOverlayService? = null
            private set
    }

    override fun onCreate() {
        super.onCreate()
        Timber.i("ConserjeAndroidService: iniciado")

        if (!Settings.canDrawOverlays(this)) {
            Timber.w("ConserjeAndroidService: sin permiso SYSTEM_ALERT_WINDOW — FAB no se mostrará")
            return
        }

        overlay = ConserjeOverlayService(applicationContext)
        overlay?.showFab()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Settings.canDrawOverlays(this) && overlay == null) {
            overlay = ConserjeOverlayService(applicationContext)
            overlay?.showFab()
        }
        if (intent?.action == ACTION_OPEN_ASSISTANT) {
            val goal = intent.getStringExtra(EXTRA_GOAL)
            if (goal.isNullOrBlank()) overlay?.showBottomSheet() else overlay?.submitGoal(goal)
        }
        return START_STICKY // Se reinicia si el sistema lo mata
    }

    override fun onDestroy() {
        overlay?.removeAll()
        overlay = null
        Timber.i("ConserjeAndroidService: destruido")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
