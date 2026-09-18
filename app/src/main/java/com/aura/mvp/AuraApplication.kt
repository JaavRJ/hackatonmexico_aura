package com.aura.mvp

import android.app.Application
import timber.log.Timber

class AuraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Timber.plant(Timber.DebugTree())
        Timber.d("AURA Application Started")
    }
}
