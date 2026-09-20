package com.aura.mvp.system.intents

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import timber.log.Timber
import java.text.Normalizer

/**
 * Result of an app launch attempt.
 */
sealed class AppLaunchResult {
    data class Launched(val packageName: String, val appLabel: String) : AppLaunchResult()
    data class RedirectedToStore(val appName: String, val storeUri: String) : AppLaunchResult()
    data class Failed(val reason: String) : AppLaunchResult()
}

/**
 * Resolves natural language app names (in Spanish/English) to Android packages
 * and launches them directly, or redirects to Google Play Store if not installed.
 */
class AppLauncher(private val context: Context) {

    companion object {
        /**
         * Curated dictionary of common app names/aliases to Android package names or system intents.
         */
        private val KNOWN_APP_PACKAGES = mapOf(
            "whatsapp" to "com.whatsapp",
            "facebook" to "com.facebook.katana",
            "instagram" to "com.instagram.android",
            "youtube" to "com.google.android.youtube",
            "tiktok" to "com.zhiliaoapp.musically",
            "spotify" to "com.spotify.music",
            "netflix" to "com.netflix.mediaclient",
            "uber" to "com.ubercab",
            "didi" to "com.didiglobal.passenger",
            "mercado libre" to "com.mercadolibre",
            "mercadolibre" to "com.mercadolibre",
            "amazon" to "com.amazon.mShop.android.shopping",
            "gmail" to "com.google.android.gm",
            "correo" to "com.google.android.gm",
            "maps" to "com.google.android.apps.maps",
            "google maps" to "com.google.android.apps.maps",
            "fotos" to "com.google.android.apps.photos",
            "google fotos" to "com.google.android.apps.photos",
            "galeria" to "com.google.android.apps.photos",
            "chrome" to "com.android.chrome",
            "navegador" to "com.android.chrome",
            "internet" to "com.android.chrome",
            "calculadora" to "com.google.android.calculator"
        )
    }

    /**
     * Resolves the given [appName] and launches it.
     */
    fun launchApp(appName: String): AppLaunchResult {
        val cleanName = normalizeString(appName)
        Timber.d("AppLauncher: resolving app '$appName' (normalized: '$cleanName')")

        // 1. Check system settings and direct system actions
        if (cleanName in listOf("ajustes", "configuracion", "settings")) {
            return launchSystemIntent(Intent(Settings.ACTION_SETTINGS), "Ajustes")
        }
        if (cleanName in listOf("camara", "camera", "tomar foto")) {
            return launchSystemIntent(Intent(MediaStore.ACTION_IMAGE_CAPTURE), "Cámara")
        }
        if (cleanName in listOf("telefono", "llamadas", "marcador", "llamar")) {
            return launchSystemIntent(Intent(Intent.ACTION_DIAL), "Teléfono")
        }
        if (cleanName in listOf("mensajes", "sms", "mensajeria")) {
            val smsIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
            return launchSystemIntent(smsIntent, "Mensajes")
        }
        if (cleanName in listOf("contactos", "agenda")) {
            return launchSystemIntent(Intent(Intent.ACTION_VIEW, Uri.parse("content://contacts/people")), "Contactos")
        }
        if (cleanName in listOf("reloj", "alarma", "alarmas")) {
            return launchSystemIntent(Intent(AlarmClock.ACTION_SHOW_ALARMS), "Reloj")
        }

        // 2. Check curated dictionary
        val knownPackage = KNOWN_APP_PACKAGES[cleanName]
        if (knownPackage != null && isPackageInstalled(knownPackage)) {
            return launchPackage(knownPackage)
        }

        // 3. Search among installed apps by app label or package match
        val matchedPackage = findInstalledPackageByLabel(cleanName)
        if (matchedPackage != null) {
            return launchPackage(matchedPackage)
        }

        // 4. App not installed: Redirect to Google Play Store
        val targetPackage = knownPackage ?: cleanName
        return redirectToPlayStore(appName, targetPackage)
    }

    /**
     * Checks if a package is currently installed.
     */
    fun isPackageInstalled(packageName: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun launchPackage(packageName: String): AppLaunchResult {
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage(packageName)
        return if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val appInfo = pm.getApplicationInfo(packageName, 0)
            val appLabel = pm.getApplicationLabel(appInfo).toString()
            context.startActivity(intent)
            Timber.i("AppLauncher: launched '$appLabel' ($packageName)")
            AppLaunchResult.Launched(packageName, appLabel)
        } else {
            Timber.w("AppLauncher: no launch intent for package '$packageName'")
            AppLaunchResult.Failed("No se encontró actividad de inicio para $packageName")
        }
    }

    private fun launchSystemIntent(intent: Intent, label: String): AppLaunchResult {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            Timber.i("AppLauncher: launched system intent for '$label'")
            AppLaunchResult.Launched(label, label)
        } catch (e: Exception) {
            Timber.e(e, "AppLauncher: failed to launch system intent for '$label'")
            AppLaunchResult.Failed("Error al abrir $label: ${e.message}")
        }
    }

    private fun findInstalledPackageByLabel(searchQuery: String): String? {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = pm.queryIntentActivities(mainIntent, 0)

        // Exact match first
        for (info in resolveInfos) {
            val label = normalizeString(info.loadLabel(pm).toString())
            if (label == searchQuery) {
                return info.activityInfo.packageName
            }
        }

        // Partial match
        for (info in resolveInfos) {
            val label = normalizeString(info.loadLabel(pm).toString())
            if (label.contains(searchQuery) || searchQuery.contains(label)) {
                return info.activityInfo.packageName
            }
        }

        return null
    }

    private fun redirectToPlayStore(appName: String, packageOrQuery: String): AppLaunchResult {
        val uri = if (packageOrQuery.contains(".")) {
            Uri.parse("market://details?id=$packageOrQuery")
        } else {
            Uri.parse("https://play.google.com/store/search?q=${Uri.encode(appName)}&c=apps")
        }

        val storeIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            context.startActivity(storeIntent)
            Timber.i("AppLauncher: redirected to Play Store for '$appName'")
            AppLaunchResult.RedirectedToStore(appName, uri.toString())
        } catch (e: Exception) {
            // Fallback to browser URL if Play Store app is not installed
            val webUri = Uri.parse("https://play.google.com/store/apps/details?id=$packageOrQuery")
            val webIntent = Intent(Intent.ACTION_VIEW, webUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(webIntent)
                AppLaunchResult.RedirectedToStore(appName, webUri.toString())
            } catch (e2: Exception) {
                Timber.e(e2, "AppLauncher: failed to open Play Store")
                AppLaunchResult.Failed("No se pudo abrir Play Store: ${e2.message}")
            }
        }
    }

    private fun normalizeString(input: String): String {
        val decomposed = Normalizer.normalize(input.trim().lowercase(), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }
}
