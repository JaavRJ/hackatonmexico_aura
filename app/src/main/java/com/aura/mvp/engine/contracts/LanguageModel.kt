package com.aura.mvp.engine.contracts

import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.IntentType
import com.aura.mvp.system.accessibility.ScreenState

/** Lo que el modelo necesita para decidir un paso. */
data class StepRequest(
    val goal: String,
    val screen: ScreenState,
    val history: List<String> = emptyList()
)

/** Una implementación por proveedor (Gemini, Groq; Gemma local en la Fase 2). */
interface LanguageModel {
    val name: String
    val isLocal: Boolean

    /**
     * @return la acción decidida, o null si la respuesta no se pudo interpretar.
     * @throws java.io.IOException (u otra Exception) si falla el transporte; el router decide el fallback.
     * Debe propagar CancellationException.
     */
    suspend fun decideNextStep(request: StepRequest): AgentAction?

    suspend fun classifyIntent(transcript: String): IntentType
}
