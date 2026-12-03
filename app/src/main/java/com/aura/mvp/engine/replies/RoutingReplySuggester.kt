package com.aura.mvp.engine.replies

import com.aura.mvp.engine.contracts.IncomingChat
import com.aura.mvp.engine.contracts.LocalModelStatus
import com.aura.mvp.engine.contracts.ModelPreference
import com.aura.mvp.engine.contracts.NetworkMonitor
import com.aura.mvp.engine.contracts.ReplySuggester
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/**
 * Elige entre el ayudante local y la nube:
 * - Ayudante disponible (Downloaded, Verifying, Loading, Ready) → local; si devuelve null y la
 *   preferencia es LOCAL_AND_CLOUD con internet → nube.
 * - Sin ayudante: LOCAL_AND_CLOUD con internet → nube; si no → null.
 * LOCAL_ONLY nunca llama a la nube. [isLocal] refleja el sugeridor preferido.
 */
class RoutingReplySuggester(
    private val local: ReplySuggester,
    private val cloud: ReplySuggester,
    private val preference: () -> ModelPreference,
    private val modelStatus: () -> LocalModelStatus,
    private val network: NetworkMonitor
) : ReplySuggester {

    private fun helperAvailable(): Boolean = when (modelStatus()) {
        LocalModelStatus.Downloaded, LocalModelStatus.Verifying, LocalModelStatus.Loading, is LocalModelStatus.Ready -> true
        LocalModelStatus.NotDownloaded, is LocalModelStatus.Downloading, is LocalModelStatus.Failed -> false
    }

    private fun cloudAllowed(): Boolean =
        preference() == ModelPreference.LOCAL_AND_CLOUD && network.isOnline()

    override val isLocal: Boolean get() = helperAvailable()

    override suspend fun suggest(chat: IncomingChat): List<String>? {
        return try {
            if (helperAvailable()) {
                local.suggest(chat) ?: if (cloudAllowed()) cloud.suggest(chat) else null
            } else if (cloudAllowed()) {
                cloud.suggest(chat)
            } else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w("Sugerencias: falló el enrutador (%s)", e::class.simpleName)
            null
        }
    }
}
