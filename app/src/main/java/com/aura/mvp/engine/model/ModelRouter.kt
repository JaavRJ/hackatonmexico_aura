package com.aura.mvp.engine.model

import com.aura.mvp.engine.contracts.LanguageModel
import com.aura.mvp.engine.contracts.StepRequest
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.IntentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import timber.log.Timber
import java.io.IOException

/**
 * Prueba los modelos en el orden recibido (el primero es el primario). Si uno falla (excepción
 * o respuesta sin acción válida) pasa al siguiente. Si todos fallan, hace UN reintento acotado
 * solo para 429 reales (Retry-After <= 10 s) y después lanza IOException.
 * [CancellationException] se propaga sin fallback.
 *
 * Nota: un null de un modelo se trata como fallo (igual que hoy: "Respuesta sin una acción
 * válida"), así que el router nunca devuelve null: o devuelve una acción o lanza.
 *
 * @param localModel Fase 2: aquí se enchufa GemmaLocalModel para tareas cortas (clasificación de
 *   intención y pasos simples según PLAN §6). Hoy no se usa; la política local/nube vive aquí.
 */
class ModelRouter(
    private val models: List<LanguageModel>,
    @Suppress("unused") private val localModel: LanguageModel? = null
) : LanguageModel {

    companion object {
        /** Orden de hoy: primario según [primaryProvider], luego el otro; proveedores sin clave se omiten. */
        fun forProviders(
            primaryProvider: String,
            gemini: GeminiModel?,
            groq: GroqModel?,
            localModel: LanguageModel? = null
        ): ModelRouter {
            val g = gemini?.singles.orEmpty()
            val q = groq?.singles.orEmpty()
            val ordered = if (primaryProvider.equals("gemini", ignoreCase = true)) g + q else q + g
            return ModelRouter(ordered, localModel)
        }
    }

    override val name: String = "router"
    override val isLocal: Boolean = false

    override suspend fun decideNextStep(request: StepRequest): AgentAction? {
        check(models.isNotEmpty()) { "No hay proveedor configurado" }
        var lastException: Exception? = null
        val throttled = mutableListOf<Pair<LanguageModel, Long>>()
        for (model in models) {
            try {
                val action = model.decideNextStep(request)
                    ?: throw IOException("Respuesta sin una acción válida")
                Timber.i("LLMGateway: acción válida con %s", model.name)
                return action
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastException = e
                if (e is HttpFailure && e.code == 429) throttled.add(model to e.retryAfterMs)
                Timber.w("LLMGateway: falló %s (%s)", model.name, e::class.simpleName)
            }
        }
        // One bounded retry, only for genuine rate limits and respecting Retry-After.
        val retry = throttled.filter { it.second <= 10_000L }.minByOrNull { it.second }
        if (retry != null) {
            delay(retry.second.coerceAtLeast(100L))
            val action = retry.first.decideNextStep(request)
            if (action != null) return action
        }
        throw IOException("No se pudo obtener una acción del asistente", lastException)
    }

    // Fase 2: delegar a localModel?.classifyIntent(...) cuando exista y la política lo permita.
    override suspend fun classifyIntent(transcript: String): IntentType = IntentClassifier.classify(transcript)
}
