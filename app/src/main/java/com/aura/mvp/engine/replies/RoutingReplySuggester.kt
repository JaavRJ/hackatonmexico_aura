package com.aura.mvp.engine.replies

import com.aura.mvp.engine.contracts.IncomingChat
import com.aura.mvp.engine.contracts.LocalModelStatus
import com.aura.mvp.engine.contracts.ModelPreference
import com.aura.mvp.engine.contracts.NetworkMonitor
import com.aura.mvp.engine.contracts.ReplySuggester
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * ¿La nube va primero? Solo con LOCAL_AND_CLOUD, con internet y con el modelo local aún NO cargado
 * (`Ready`): cargarlo tarda ~14 s y la nube responde en segundos. Función pura compartida con el
 * overlay para no precargar el modelo cuando la ruta será la nube.
 */
fun replyCloudFirst(preference: ModelPreference, online: Boolean, status: LocalModelStatus): Boolean =
    preference == ModelPreference.LOCAL_AND_CLOUD && online && status !is LocalModelStatus.Ready

/**
 * Elige entre el ayudante local y la nube (decisión de latencia para la demo de la Fase 5):
 * - LOCAL_AND_CLOUD con internet y modelo local NO `Ready` (sin cargar): nube primero; si da null,
 *   local cuando el ayudante está disponible.
 * - Modelo `Ready` (ya cargado): local primero; si da null o vence [localTimeoutMs], nube de respaldo
 *   si la preferencia y la red lo permiten.
 * - Sin internet: solo local. LOCAL_ONLY: solo local, nunca nube.
 * - Ayudante no disponible: nube si está permitida; si no, null.
 * La llamada local lleva un tope de [localTimeoutMs] (45 s por omisión). [isLocal] refleja si el
 * ayudante está disponible.
 */
class RoutingReplySuggester(
    private val local: ReplySuggester,
    private val cloud: ReplySuggester,
    private val preference: () -> ModelPreference,
    private val modelStatus: () -> LocalModelStatus,
    private val network: NetworkMonitor,
    private val localTimeoutMs: Long = LOCAL_TIMEOUT_MS
) : ReplySuggester {

    private fun helperAvailable(): Boolean = when (modelStatus()) {
        LocalModelStatus.Downloaded, LocalModelStatus.Verifying, LocalModelStatus.Loading, is LocalModelStatus.Ready -> true
        LocalModelStatus.NotDownloaded, is LocalModelStatus.Downloading, is LocalModelStatus.Failed -> false
    }

    private fun cloudAllowed(): Boolean =
        preference() == ModelPreference.LOCAL_AND_CLOUD && network.isOnline()

    override val isLocal: Boolean get() = helperAvailable()

    private suspend fun localWithTimeout(chat: IncomingChat): List<String>? {
        val result = withTimeoutOrNull(localTimeoutMs) { local.suggest(chat) }
        return result
    }

    override suspend fun suggest(chat: IncomingChat): List<String>? {
        return try {
            val helper = helperAvailable()
            val cloudOk = cloudAllowed()
            when {
                cloudOk && replyCloudFirst(preference(), true, modelStatus()) ->
                    cloud.suggest(chat) ?: if (helper) localWithTimeout(chat) else null
                helper -> localWithTimeout(chat) ?: if (cloudOk) cloud.suggest(chat) else null
                cloudOk -> cloud.suggest(chat)
                else -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w("Sugerencias: falló el enrutador (%s)", e::class.simpleName)
            null
        }
    }

    companion object {
        const val LOCAL_TIMEOUT_MS = 45_000L
    }
}
