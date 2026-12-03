package com.aura.mvp

import android.app.Application
import android.content.Intent
import android.provider.Settings
import com.aura.mvp.system.window.ConserjeAndroidService
import timber.log.Timber

class AuraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Solo en debug: los logs pueden incluir lo que dice la persona o lo que hay en su pantalla.
        if (BuildConfig.DEBUG) Timber.plant(Timber.DebugTree())
        Timber.d("AURA Application Started")
        com.aura.mvp.engine.AuraContainer.init(this)
        com.aura.mvp.system.notifications.ChatNotifications.init(this)

        // Arranca el FAB "Conserje" si el permiso de overlay ya está concedido.
        // Si no hay permiso, MainActivity guía al usuario para obtenerlo.
        if (Settings.canDrawOverlays(this)) {
            try {
                startService(Intent(this, ConserjeAndroidService::class.java))
                Timber.i("AuraApplication: ConserjeAndroidService iniciado")
            } catch (e: Exception) {
                Timber.e("AuraApplication: no se pudo iniciar ConserjeAndroidService (%s)", e::class.simpleName)
            }
        } else {
            Timber.w("AuraApplication: sin permiso SYSTEM_ALERT_WINDOW — ConserjeAndroidService no iniciado")
        }
    }
}
