package com.aura.mvp.engine.model

import com.aura.mvp.engine.contracts.LanguageModel
import com.aura.mvp.engine.contracts.StepRequest
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.IntentType
import okhttp3.OkHttpClient
import org.json.JSONObject

/** Un modelo de Gemini vía el endpoint OpenAI-compatible. */
internal class GeminiSingleModel(
    modelId: String, url: String, apiKey: String, httpClient: OkHttpClient
) : OpenAiCompatModel("GEMINI", modelId, url, apiKey, httpClient) {
    override fun JSONObject.putProviderFields() {
        put("max_tokens", MAX_OUTPUT_TOKENS)
    }
}

/**
 * Gemini con una lista ordenada de modelos; los prueba en orden (mismo manejo de errores
 * y reintento por Retry-After que el router). isLocal = false.
 */
class GeminiModel(
    apiKey: String,
    models: List<String>,
    httpClient: OkHttpClient,
    url: String = GEMINI_BASE_URL
) : LanguageModel {
    companion object {
        const val GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
    }

    /** Un [LanguageModel] por modelo, para que el router intercale proveedores con la granularidad de hoy. */
    internal val singles: List<LanguageModel> = models.map { it.trim() }.filter { it.isNotEmpty() }
        .map { GeminiSingleModel(it, url, apiKey, httpClient) }

    private val chain = ModelRouter(singles)
    override val name: String = "gemini"
    override val isLocal: Boolean = false
    override suspend fun decideNextStep(request: StepRequest): AgentAction? = chain.decideNextStep(request)
    override suspend fun classifyIntent(transcript: String): IntentType = IntentClassifier.classify(transcript)
}
