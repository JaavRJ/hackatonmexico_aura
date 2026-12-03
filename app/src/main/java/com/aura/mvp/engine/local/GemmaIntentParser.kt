package com.aura.mvp.engine.local

import com.aura.mvp.BuildConfig
import com.aura.mvp.engine.contracts.IntentParser
import com.aura.mvp.engine.contracts.LocalModelManager
import com.aura.mvp.engine.contracts.ParsedIntent
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/** Clasifica la intención con Gemma local. Un reintento si la salida es inválida; nunca lanza salvo cancelación. */
class GemmaIntentParser(
    private val manager: LocalModelManager,
    private val clock: () -> Long = System::nanoTime
) : IntentParser {

    override suspend fun parseIntent(transcript: String): ParsedIntent? {
        val started = clock()
        return try {
            if (!manager.ensureLoaded()) return null
            val llm = manager.loadedLlm() ?: return null
            val user = IntentPrompt.userMessage(transcript)
            var result: ParsedIntent? = null
            for (attempt in 1..MAX_ATTEMPTS) {
                result = IntentPrompt.parse(llm.generate(IntentPrompt.SYSTEM, user))
                if (result != null) break
                Timber.w("Gemma: salida de intención inválida (intento %d de %d)", attempt, MAX_ATTEMPTS)
            }
            val ms = (clock() - started) / 1_000_000
            Timber.i("Gemma: intención=%s latencia=%d ms", result?.kind, ms)
            if (BuildConfig.DEBUG) Timber.d("Gemma: transcript=%s", transcript)
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Gemma: falló la clasificación de intención")
            null
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 2
    }
}
