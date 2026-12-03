package com.aura.mvp.engine.local

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.StatFs
import androidx.core.content.ContextCompat
import com.aura.mvp.engine.contracts.LocalLlm
import com.aura.mvp.engine.contracts.LocalModelSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import timber.log.Timber
import java.io.File

/** Registro de «verificado» en SharedPreferences propias (`local_model`). */
class PrefsVerificationStore(context: Context) : VerificationStore {
    private val prefs = context.applicationContext.getSharedPreferences("local_model", Context.MODE_PRIVATE)

    override fun read(): VerifiedRecord? {
        val sha = prefs.getString(KEY_SHA, null) ?: return null
        return VerifiedRecord(prefs.getLong(KEY_SIZE, -1L), prefs.getLong(KEY_MODIFIED, -1L), sha)
    }

    override fun write(record: VerifiedRecord) {
        prefs.edit()
            .putLong(KEY_SIZE, record.sizeBytes)
            .putLong(KEY_MODIFIED, record.lastModified)
            .putString(KEY_SHA, record.sha256)
            .apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_SIZE = "size"
        const val KEY_MODIFIED = "last_modified"
        const val KEY_SHA = "sha256"
    }
}

/** Directorio del modelo: privado de la app, accesible por `adb push` (plan §14.1). */
fun modelDirectory(context: Context): File =
    context.getExternalFilesDir("models") ?: File(context.filesDir, "models")

/** true si la red activa no tiene tarifa por datos (y tiene internet validado). */
fun isUnmeteredNetwork(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
    // Solo «sin tarifa»: un hotspot del celular es Wi-Fi pero medido y gastaría 2.6 GB de datos.
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

/**
 * Instancia compartida del gestor. El orquestador la conecta a `AuraContainer`:
 * `LocalModels.manager(context) { LiteRtLocalLlm(...) }`. La primera llamada fija el factory del runtime.
 * El `llmFactory` vive tanto como el proceso: NO debe capturar una `Activity` (usa `applicationContext`).
 */
object LocalModels {
    @Volatile private var instance: DefaultLocalModelManager? = null

    fun manager(context: Context, llmFactory: () -> LocalLlm): DefaultLocalModelManager =
        instance ?: synchronized(this) {
            instance ?: DefaultLocalModelManager(context.applicationContext, llmFactory).also { instance = it }
        }

    /** La instancia si ya se creó en este proceso; null si no (p. ej. el servicio revivió solo). */
    fun peek(): DefaultLocalModelManager? = instance
}

/** Constructor con `Context`: conecta directorio, red, espacio, registro y servicio de Android. */
fun DefaultLocalModelManager(
    context: Context,
    llmFactory: () -> LocalLlm,
    downloader: ModelDownloader = ModelDownloader(),
    spec: LocalModelSpec = LocalModelSpec.GEMMA_4_E2B,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
): DefaultLocalModelManager {
    val app = context.applicationContext
    return DefaultLocalModelManager(
        spec = spec,
        dir = modelDirectory(app),
        llmFactory = llmFactory,
        downloader = downloader,
        store = PrefsVerificationStore(app),
        sha256 = ModelFileVerifier::sha256,
        isUnmetered = { isUnmeteredNetwork(app) },
        freeBytes = { dir -> runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(0L) },
        serviceLauncher = {
            ContextCompat.startForegroundService(app, Intent(app, ModelDownloadService::class.java))
            Timber.d("LocalModels: servicio de descarga solicitado (API %d)", Build.VERSION.SDK_INT)
        },
        scope = scope
    )
}
