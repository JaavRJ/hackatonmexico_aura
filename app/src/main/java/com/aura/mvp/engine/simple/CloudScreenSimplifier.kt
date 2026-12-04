package com.aura.mvp.engine.simple

import com.aura.mvp.BuildConfig
import com.aura.mvp.engine.contracts.ScreenSimplifier
import com.aura.mvp.engine.contracts.SimpleScreen
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.model.TextCompleter
import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import timber.log.Timber
import java.util.concurrent.TimeUnit

/**
 * T-41. Simplifica con Gemini/Groq (decisión 2 de PLAN §0: simplificar va a la nube hasta que T-05 diga
 * otra cosa). Prueba los modelos en el orden del proveedor primario; si uno falla por red pasa al siguiente;
 * si su salida no se puede leer, UN reintento con el mismo modelo y luego el siguiente.
 * [allowed] false (p. ej. «Solo en el teléfono» o sin internet) → null sin mandar nada.
 * Nunca registra el contenido de la pantalla. Nunca lanza salvo cancelación.
 */
class CloudScreenSimplifier internal constructor(
    private val models: List<TextCompleter>,
    private val allowed: () -> Boolean = { true },
    private val clock: () -> Long = System::nanoTime,
    private val timeoutMs: Long = TIMEOUT_MS
) : ScreenSimplifier, DiagnosingSimplifier {

    constructor(allowed: () -> Boolean) : this(defaultModels(), allowed)

    override val isLocal: Boolean = false

    override suspend fun simplify(state: ScreenState, level: SimplifyLevel): SimpleScreen? =
        attempt(state, level, null, null).screen

    override suspend fun attempt(
        state: ScreenState, level: SimplifyLevel, feedback: String?, timeoutMs: Long?
    ): SimplifyAttempt {
        if (state.nodes.isEmpty()) return SimplifyAttempt(null, SimpleFailure.UNREADABLE)
        if (models.isEmpty() || !runCatching(allowed).getOrDefault(false)) return SimplifyAttempt(null, SimpleFailure.NOT_ALLOWED)
        val limit = if (timeoutMs == null) this.timeoutMs else minOf(this.timeoutMs, timeoutMs)
        val started = clock()
        val outcome = withContext(Dispatchers.IO) {
            withTimeoutOrNull(limit) { simplifyWithin(state, level, feedback) }
        }
        if (outcome == null) {
            Timber.w("Simple: se acabó el tiempo (%d ms)", (clock() - started) / 1_000_000)
            return SimplifyAttempt(null, SimpleFailure.TIMEOUT)
        }
        return outcome
    }

    private suspend fun simplifyWithin(state: ScreenState, level: SimplifyLevel, feedback: String?): SimplifyAttempt {
        val started = clock()
        val user = SimplifyPrompt.userMessage(state, level, feedback)
        var result: SimpleScreen? = null
        var unreadable = false
        for (model in models) {
            for (attempt in 1..MAX_ATTEMPTS) {
                val output = try {
                    model.completeText(SimplifyPrompt.SYSTEM, user)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w("Simple: falló %s (%s)", model.name, e::class.simpleName)
                    break // red/HTTP: siguiente modelo
                }
                result = SimplifyPrompt.parse(output)
                if (result != null) break
                unreadable = true
                Timber.w("Simple: salida ilegible de %s (intento %d de %d)", model.name, attempt, MAX_ATTEMPTS)
            }
            if (result != null) break
        }
        Timber.i("Simple: pantalla=%s opciones=%d latencia=%d ms prompt=%d caracteres",
            result != null, result?.options?.size ?: 0, (clock() - started) / 1_000_000, user.length)
        val failure = if (result != null) null else if (unreadable) SimpleFailure.UNREADABLE else SimpleFailure.NETWORK
        return SimplifyAttempt(result, failure)
    }

    private companion object {
        const val MAX_ATTEMPTS = 2
        const val TIMEOUT_MS = 20_000L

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
