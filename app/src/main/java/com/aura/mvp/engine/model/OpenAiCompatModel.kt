package com.aura.mvp.engine.model

import com.aura.mvp.engine.contracts.LanguageModel
import com.aura.mvp.engine.contracts.StepRequest
import com.aura.mvp.orchestration.agent.ActionResponseParser
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.IntentType
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Fallo HTTP de un proveedor; [retryAfterMs] sale de la cabecera Retry-After (1500 ms por defecto). */
class HttpFailure(val code: Int, val retryAfterMs: Long) : IOException("HTTP $code")

internal const val MAX_OUTPUT_TOKENS = 2048
internal const val TEMPERATURE = 0.1f // Temperatura baja para acciones deterministas
internal const val TEXT_TEMPERATURE = 0.5f // Texto libre: algo de variedad entre las 3 respuestas

/**
 * Transporte HTTP OpenAI-compatible compartido por Gemini y Groq.
 * Un [OpenAiCompatModel] = UN modelo concreto de un proveedor; el [ModelRouter] decide el orden.
 */
internal abstract class OpenAiCompatModel(
    protected val providerName: String,
    protected val modelId: String,
    private val url: String,
    private val apiKey: String,
    private val httpClient: OkHttpClient
) : LanguageModel, TextCompleter {

    override val name: String get() = "$providerName/$modelId"
    override val isLocal: Boolean get() = false

    /** Campos propios del proveedor (límite de tokens, reasoning_effort...). */
    protected abstract fun JSONObject.putProviderFields()

    override suspend fun decideNextStep(request: StepRequest): AgentAction? {
        val userMessage = PromptBuilder.buildUserMessage(request.goal, request.screen, request.history)
        return ActionResponseParser.parse(callModel(userMessage))
    }

    override suspend fun classifyIntent(transcript: String): IntentType = IntentClassifier.classify(transcript)

    /** Texto libre (system + user → texto) sin herramientas: lo usan las respuestas sugeridas (Fase 5). */
    override suspend fun completeText(system: String, user: String): String {
        val body = JSONObject().apply {
            put("model", modelId)
            put("messages", JSONArray().apply {
                put(JSONObject().apply { put("role", "system"); put("content", system) })
                put(JSONObject().apply { put("role", "user"); put("content", user) })
            })
            put("temperature", TEXT_TEMPERATURE)
            putProviderFields()
        }
        val message = post(body).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
        if (message == null || message.isNull("content")) throw IOException("Respuesta sin texto")
        return message.optString("content").ifBlank { throw IOException("Respuesta sin texto") }
    }

    private suspend fun callModel(userMessage: String): JSONObject {
        val requestBody = JSONObject().apply {
            put("model", modelId)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", PromptBuilder.systemPrompt)
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", userMessage)
                })
            })
            put("tools", PromptBuilder.buildToolDefinitions())
            put("tool_choice", "required")
            put("parallel_tool_calls", false)
            put("temperature", TEMPERATURE)
            putProviderFields()
        }
        return post(requestBody)
    }

    private suspend fun post(requestBody: JSONObject): JSONObject {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .post(requestBody.toString().toRequestBody("application/json".toMediaType()))
            .build()

        return suspendCancellableCoroutine { continuation ->
            val call = httpClient.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use {
                            if (!it.isSuccessful) {
                                val retryAfter = (it.header("Retry-After")?.toDoubleOrNull()?.times(1000))
                                    ?.toLong()?.coerceAtLeast(0L) ?: 1500L
                                throw HttpFailure(it.code, retryAfter)
                            }
                            JSONObject(it.body?.string() ?: throw IOException("Respuesta vacía"))
                        }
                        continuation.resume(result)
                    } catch (e: Exception) {
                        continuation.resumeWithException(e)
                    }
                }
            })
        }
    }
}
