package com.aura.mvp.engine.local

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.aura.mvp.engine.contracts.NetworkMonitor

/** Consulta puntual: hay red activa con internet validado. Sin callbacks. */
class AndroidNetworkMonitor(context: Context) : NetworkMonitor {
    private val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    override fun isOnline(): Boolean = try {
        val caps = manager?.getNetworkCapabilities(manager.activeNetwork)
        caps != null &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    } catch (e: SecurityException) {
        false
    }
}
