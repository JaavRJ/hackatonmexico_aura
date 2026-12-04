package com.aura.mvp.engine.model

import okhttp3.OkHttpClient

/** Pide texto libre (system + user → texto) a un modelo en la nube. Lanza IOException si falla. */
internal interface TextCompleter {
    val name: String
    suspend fun completeText(system: String, user: String): String

    companion object {
        /**
         * Modelos de texto en el orden del proveedor primario con fallback al otro. Un proveedor sin clave
         * no aporta modelos (lista vacía = sin nube).
         */
        fun forProviders(
            primaryProvider: String,
            geminiApiKey: String,
            geminiModels: List<String>,
            groqApiKey: String,
            groqModels: List<String>,
            httpClient: OkHttpClient,
            geminiUrl: String = GeminiModel.GEMINI_BASE_URL,
            groqUrl: String = GroqModel.GROQ_BASE_URL
        ): List<TextCompleter> {
            val gemini = if (geminiApiKey.isNotBlank()) {
                GeminiModel.forModels(geminiApiKey, geminiModels, httpClient, geminiUrl)
            } else emptyList()
            val groq = if (groqApiKey.isNotBlank()) {
                GroqModel.forModels(groqApiKey, groqModels, httpClient, groqUrl)
            } else emptyList()
            val ordered = if (primaryProvider.equals("gemini", ignoreCase = true)) gemini + groq else groq + gemini
            return ordered.filterIsInstance<TextCompleter>()
        }
    }
}
