package com.aura.mvp.engine.model

import com.aura.mvp.orchestration.agent.IntentType

/** Heurística local por regex (idéntica a la de LLMGateway); en producción podría clasificar un LLM. */
object IntentClassifier {
    fun classify(transcript: String): IntentType {
        val lowerTranscript = transcript.lowercase()
        return when {
            // Fast-path: open/launch app or rescue lost app
            lowerTranscript.matches(Regex(".*(abr[ei]|abreme|abre me|lanza|inicia|open|perdi|no se donde|no encuentro|donde quedo|se me fue|se me cerro).*")) ->
                IntentType.FAST_PATH

            // Fast-path: system toggle
            lowerTranscript.matches(Regex(".*(wifi|bluetooth|linterna|flashlight|prend[ei]|apaga|encien).*")) ->
                IntentType.FAST_PATH

            // Everything else needs navigation
            else -> IntentType.NAVIGATION
        }
    }
}
