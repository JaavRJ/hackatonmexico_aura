package com.aura.mvp.engine.replies

import com.aura.mvp.BuildConfig
import com.aura.mvp.engine.contracts.IncomingChat
import com.aura.mvp.engine.contracts.ReplySuggester
import com.aura.mvp.engine.model.TextCompleter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import timber.log.Timber
import java.util.concurrent.TimeUnit

/**
 * Sugiere respuestas con Gemini/Groq (texto libre). Prueba los modelos en el orden del proveedor
 * primario; si uno falla o da una salida inválida pasa al siguiente. Un reintento (con el mismo
 * modelo) solo si la salida fue inválida. Sin modelos (sin claves) → null. Nunca lanza salvo cancelación.
 */
class CloudReplySuggester internal constructor(
    private val models: List<TextCompleter>,
    private val clock: () -> Long = System::nanoTime,
    private val timeoutMs: Long = TIMEOUT_MS
) : ReplySuggester {

    constructor() : this(defaultModels())

    override val isLocal: Boolean = false

    override suspend fun suggest(chat: IncomingChat): List<String>? = withContext(Dispatchers.IO) {
        if (models.isEmpty()) return@withContext null
        // Tope global de todo el recorrido (modelos + reintentos): al vencer, null.
        withTimeoutOrNull(timeoutMs) { suggestWithin(chat) }
    }

    private suspend fun suggestWithin(chat: IncomingChat): List<String>? {
        val started = clock()
        val user = ReplyPrompt.userMessage(chat)
        var result: List<String>? = null
        run {
            for (model in models) {
                for (attempt in 1..MAX_ATTEMPTS) {
                    val output = try {
                        model.completeText(ReplyPrompt.SYSTEM, user)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w("Nube: falló %s (%s)", model.name, e::class.simpleName)
                        break // error de red/HTTP: siguiente modelo
                    }
                    result = ReplyPrompt.parse(output)
                    if (result != null) break
                    Timber.w("Nube: respuestas inválidas con %s (intento %d de %d)", model.name, attempt, MAX_ATTEMPTS)
                }
                if (result != null) break
            }
        }
        Timber.i("Nube: respuestas válidas=%s latencia=%d ms", result != null, (clock() - started) / 1_000_000)
        return result
    }

    private companion object {
        const val MAX_ATTEMPTS = 2
        const val TIMEOUT_MS = 12_000L

        fun defaultModels(): List<TextCompleter> = TextCompleter.forProviders(
            primaryProvider = BuildConfig.LLM_PRIMARY_PROVIDER,
            geminiApiKey = BuildConfig.GEMINI_API_KEY,
            geminiModels = BuildConfig.GEMINI_MODELS.split(","),
            groqApiKey = BuildConfig.GROQ_API_KEY,
            groqModels = BuildConfig.GROQ_MODELS.split(","),
            httpClient = OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .callTimeout(25, TimeUnit.SECONDS)
                .build()
        )
    }
}
