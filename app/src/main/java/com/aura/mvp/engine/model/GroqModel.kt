package com.aura.mvp.engine.model

import com.aura.mvp.engine.contracts.LanguageModel
import com.aura.mvp.engine.contracts.StepRequest
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.IntentType
import okhttp3.OkHttpClient
import org.json.JSONObject

/** Un modelo de Groq vía el endpoint OpenAI-compatible. */
internal class GroqSingleModel(
    modelId: String, url: String, apiKey: String, httpClient: OkHttpClient
) : OpenAiCompatModel("GROQ", modelId, url, apiKey, httpClient) {
    override fun JSONObject.putProviderFields() {
        put("max_completion_tokens", MAX_OUTPUT_TOKENS)
        if (modelId.startsWith("openai/") || modelId.startsWith("qwen/")) {
            put("reasoning_effort", "low")
        }
    }
}

/** Groq con una lista ordenada de modelos. isLocal = false. */
class GroqModel(
    apiKey: String,
    models: List<String>,
    httpClient: OkHttpClient,
    url: String = GROQ_BASE_URL
) : LanguageModel {
    companion object {
        const val GROQ_BASE_URL = "https://api.groq.com/openai/v1/chat/completions"
    }

    internal val singles: List<LanguageModel> = models.map { it.trim() }.filter { it.isNotEmpty() }
        .map { GroqSingleModel(it, url, apiKey, httpClient) }

    private val chain = ModelRouter(singles)
    override val name: String = "groq"
    override val isLocal: Boolean = false
    override suspend fun decideNextStep(request: StepRequest): AgentAction? = chain.decideNextStep(request)
    override suspend fun classifyIntent(transcript: String): IntentType = IntentClassifier.classify(transcript)
}
