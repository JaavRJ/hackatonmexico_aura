package com.aura.mvp.engine.model

import com.aura.mvp.engine.contracts.LanguageModel
import okhttp3.OkHttpClient
import org.json.JSONObject

/** UN modelo de Groq vía el endpoint OpenAI-compatible. isLocal = false. */
internal class GroqModel(
    modelId: String,
    apiKey: String,
    httpClient: OkHttpClient,
    url: String = GROQ_BASE_URL
) : OpenAiCompatModel("GROQ", modelId, url, apiKey, httpClient) {
    override fun JSONObject.putProviderFields() {
        put("max_completion_tokens", MAX_OUTPUT_TOKENS)
        if (modelId.startsWith("openai/") || modelId.startsWith("qwen/")) {
            put("reasoning_effort", "low")
        }
    }

    companion object {
        const val GROQ_BASE_URL = "https://api.groq.com/openai/v1/chat/completions"

        /** Un [LanguageModel] por nombre de modelo (se recortan espacios y se omiten vacíos), en orden. */
        fun forModels(
            apiKey: String,
            models: List<String>,
            httpClient: OkHttpClient,
            url: String = GROQ_BASE_URL
        ): List<LanguageModel> = models.map { it.trim() }.filter { it.isNotEmpty() }
            .map { GroqModel(it, apiKey, httpClient, url) }
    }
}
