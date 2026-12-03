package com.aura.mvp.engine.model

import com.aura.mvp.engine.contracts.LanguageModel
import okhttp3.OkHttpClient
import org.json.JSONObject

/** UN modelo de Gemini vía el endpoint OpenAI-compatible. isLocal = false. */
internal class GeminiModel(
    modelId: String,
    apiKey: String,
    httpClient: OkHttpClient,
    url: String = GEMINI_BASE_URL
) : OpenAiCompatModel("GEMINI", modelId, url, apiKey, httpClient) {
    override fun JSONObject.putProviderFields() {
        put("max_tokens", MAX_OUTPUT_TOKENS)
    }

    companion object {
        const val GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"

        /** Un [LanguageModel] por nombre de modelo (se recortan espacios y se omiten vacíos), en orden. */
        fun forModels(
            apiKey: String,
            models: List<String>,
            httpClient: OkHttpClient,
            url: String = GEMINI_BASE_URL
        ): List<LanguageModel> = models.map { it.trim() }.filter { it.isNotEmpty() }
            .map { GeminiModel(it, apiKey, httpClient, url) }
    }
}
