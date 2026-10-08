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
            "whats" to "com.whatsapp",
            "wasap" to "com.whatsapp",
            "guasap" to "com.whatsapp",
            "facebook" to "com.facebook.katana",
            "feis" to "com.facebook.katana",
            "face" to "com.facebook.katana",
            "instagram" to "com.instagram.android",
            "insta" to "com.instagram.android",
            "youtube" to "com.google.android.youtube",
            "yutu" to "com.google.android.youtube",
            "yutub" to "com.google.android.youtube",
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
            "google photos" to "com.google.android.apps.photos",
            "google fotos" to "com.google.android.apps.photos",
            "photos" to "com.google.android.apps.photos",
            "fotos" to "com.google.android.apps.photos",
            "galeria" to "com.google.android.apps.photos",
            "mis fotos" to "com.google.android.apps.photos",
            "chrome" to "com.android.chrome",
            "gugul" to "com.android.chrome",
            "google" to "com.android.chrome",
            "navegador" to "com.android.chrome",
            "internet" to "com.android.chrome",
            "calculadora" to "com.google.android.calculator",
            "play store" to "com.android.vending",
            "google play" to "com.android.vending",
            "tienda" to "com.android.vending",
            "discord" to "com.discord",
            "disco" to "com.discord",
            "telegram" to "org.telegram.messenger",
            "twitter" to "com.twitter.android",
            "x" to "com.twitter.android",
            "zoom" to "us.zoom.videomeetings",
            "mercado pago" to "com.mercadopago.wallet",
            "mercadopago" to "com.mercadopago.wallet"
        )

        private val GALLERY_FALLBACK_PACKAGES = listOf(
            "com.google.android.apps.photos",
            "com.miui.gallery",
            "com.sec.android.gallery3d",
            "com.android.gallery3d",
            "com.coloros.gallery3d",
            "com.huawei.photos"
        )
    }

    /**
     * Resolves the given [appName] or full user command and launches it.
     */
    fun launchApp(rawInput: String): AppLaunchResult {
        val normalizedInput = normalizeString(rawInput)
        Timber.d("AppLauncher: resolving input '$rawInput' (normalized: '$normalizedInput')")

        // 1. Check for keyword matches in the sentence for essential apps/settings
        if (containsAnyWord(normalizedInput, listOf("ajuste", "ajustes", "configuracion", "settings"))) {
            return launchSystemIntent(Intent(Settings.ACTION_SETTINGS), "Ajustes")
        }
        if (containsAnyWord(normalizedInput, listOf("camara", "camera", "tomar foto", "sacar foto", "hacer foto", "tomar una foto", "sacar una foto", "capturar foto"))) {
            return launchSystemIntent(Intent(MediaStore.ACTION_IMAGE_CAPTURE), "Cámara")
        }
        if (containsAnyWord(normalizedInput, listOf("google photos", "google fotos", "photos", "fotos", "galeria", "mis fotos", "ver fotos", "album de fotos"))) {
            val galleryPkg = GALLERY_FALLBACK_PACKAGES.firstOrNull { isPackageInstalled(it) }
            if (galleryPkg != null) {
                return launchPackage(galleryPkg)
            }
        }
        if (containsAnyWord(normalizedInput, listOf("linterna", "flashlight", "luz", "antorcha"))) {
            val isOff = containsAnyWord(normalizedInput, listOf("apaga", "apagar", "desactiva", "desactivar", "off"))
            val manager = com.aura.mvp.system.settings.SystemSettingsManager(context)
            val success = manager.toggleFlashlight(!isOff)
            return if (success) {
                AppLaunchResult.Launched("Linterna", if (isOff) "Linterna apagada" else "Linterna encendida")
            } else {
                AppLaunchResult.Failed("No se pudo encender la linterna del dispositivo")
            }
        }
        if (containsAnyWord(normalizedInput, listOf("telefono", "llamada", "llamadas", "marcador", "llamar"))) {
            return launchSystemIntent(Intent(Intent.ACTION_DIAL), "Teléfono")
        }
        if (containsAnyWord(normalizedInput, listOf("mensaje", "mensajes", "sms", "mensajeria"))) {
            val smsIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
            return launchSystemIntent(smsIntent, "Mensajes")
        }
        if (containsAnyWord(normalizedInput, listOf("contacto", "contactos", "agenda"))) {
            return launchSystemIntent(Intent(Intent.ACTION_VIEW, Uri.parse("content://contacts/people")), "Contactos")
        }
        if (containsAnyWord(normalizedInput, listOf("reloj", "alarma", "alarmas", "despertador"))) {
            return launchSystemIntent(Intent(AlarmClock.ACTION_SHOW_ALARMS), "Reloj")
        }

        // 2. Extract potential app name candidates from the sentence
        val candidates = extractCandidateNames(normalizedInput)

        // 3. Check known dictionary against all candidates
        for (candidate in candidates) {
            val knownPackage = KNOWN_APP_PACKAGES[candidate]
            if (knownPackage != null) {
                val effectivePackage = if (knownPackage == "com.google.android.apps.photos" && !isPackageInstalled(knownPackage)) {
                    GALLERY_FALLBACK_PACKAGES.firstOrNull { isPackageInstalled(it) } ?: knownPackage
                } else {
                    knownPackage
                }
                if (isPackageInstalled(effectivePackage)) {
                    return launchPackage(effectivePackage)
                }
            }
        }

        // 4. Search installed launcher activities by candidate labels
        for (candidate in candidates) {
            val matchedPackage = findInstalledPackageByLabel(candidate)
            if (matchedPackage != null) {
                return launchPackage(matchedPackage)
            }
        }

        // 5. Fallback: Search among installed apps for any keyword
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = pm.queryIntentActivities(mainIntent, 0)
        for (candidate in candidates) {
            if (candidate.length >= 3) {
                for (info in resolveInfos) {
                    val label = normalizeString(info.loadLabel(pm).toString())
                    if (label.contains(candidate) || candidate.contains(label)) {
                        return launchPackage(info.activityInfo.packageName)
                    }
                }
            }
        }

        // 6. App not installed: Redirect to Google Play Store using the best candidate
        val bestCandidate = candidates.firstOrNull() ?: normalizedInput
        val targetPackage = KNOWN_APP_PACKAGES[bestCandidate] ?: bestCandidate
        return redirectToPlayStore(bestCandidate, targetPackage)
    }

    private fun containsAnyWord(text: String, words: List<String>): Boolean {
        val tokenList = text.split(" ", ",", ".", ";")
        return words.any { word -> tokenList.contains(word) || text.contains(word) }
    }

    private fun extractCandidateNames(input: String): List<String> {
        val candidates = mutableListOf<String>()

        // Check if any known app name is contained directly in the input.
        // Sort by length descending so longer phrases ("google photos", "google maps") match before short prefixes ("google").
        val sortedKnown = KNOWN_APP_PACKAGES.keys.sortedByDescending { it.length }
        for (known in sortedKnown) {
            if (input.contains(known)) {
                if (known == "google" && (input.contains("google photos") || input.contains("google fotos") || input.contains("google maps"))) {
                    continue
                }
                candidates.add(known)
            }
        }

        // Strip trigger verbs and noise words
        val cleaned = input
            .replace(Regex("^(abre|abrir|inicia|iniciar|lanza|lanzar|pon|poner|open|launch)\\s+"), "")
            .replace(Regex("^(el|la|los|las|un|una|mi)\\s+"), "")
            .replace(Regex("^(app|aplicacion|programa)\\s+(de\\s+)?"), "")
            .trim()

        if (cleaned.isNotBlank() && !candidates.contains(cleaned)) {
            candidates.add(cleaned)
        }

        // Also take the first word or two words of cleaned text
        val parts = cleaned.split(" ")
        if (parts.isNotEmpty() && !candidates.contains(parts[0])) {
            candidates.add(parts[0])
        }
        if (parts.size >= 2) {
            val twoWords = "${parts[0]} ${parts[1]}"
            if (!candidates.contains(twoWords)) {
                candidates.add(twoWords)
            }
        }

        return candidates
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
            Uri.parse("market://search?q=${Uri.encode(appName)}")
        }

        val storeIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.android.vending")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            context.startActivity(storeIntent)
            Timber.i("AppLauncher: redirected to Play Store for '$appName'")
            AppLaunchResult.RedirectedToStore(appName, uri.toString())
        } catch (e: Exception) {
            // Fallback: Intent sin fijar paquete o URL web si falla com.android.vending
            val webUri = if (packageOrQuery.contains(".")) {
                Uri.parse("https://play.google.com/store/apps/details?id=$packageOrQuery")
            } else {
                Uri.parse("https://play.google.com/store/search?q=${Uri.encode(appName)}&c=apps")
            }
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
