package com.aura.mvp.engine.replies

import com.aura.mvp.engine.contracts.IncomingChat
import com.aura.mvp.engine.contracts.LocalModelManager
import com.aura.mvp.engine.contracts.ReplySuggester
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/** Sugiere respuestas con Gemma local. Un reintento si la salida es inválida; nunca lanza salvo cancelación (captura también Throwable, p. ej. OOM nativo). */
class GemmaReplySuggester(
    private val manager: LocalModelManager,
    private val clock: () -> Long = System::nanoTime
) : ReplySuggester {

    override val isLocal: Boolean = true

    override suspend fun suggest(chat: IncomingChat): List<String>? {
        val started = clock()
        return try {
            if (!manager.ensureLoaded()) return null
            val llm = manager.loadedLlm() ?: return null
            val user = ReplyPrompt.userMessage(chat)
            var result: List<String>? = null
            for (attempt in 1..MAX_ATTEMPTS) {
                result = ReplyPrompt.parse(llm.generate(ReplyPrompt.SYSTEM, user))
                if (result != null) break
                Timber.w("Gemma: respuestas inválidas (intento %d de %d)", attempt, MAX_ATTEMPTS)
            }
            Timber.i("Gemma: respuestas válidas=%s latencia=%d ms", result != null, (clock() - started) / 1_000_000)
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Incluye errores nativos (p. ej. OutOfMemoryError al cargar o generar): null, no matar la app.
            Timber.w("Gemma: falló al sugerir respuestas (%s)", e::class.simpleName)
            null
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 2
    }
}
