package com.aura.mvp.engine.model

import com.aura.mvp.engine.contracts.StepRequest
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

class ProviderRequestTest {
    private val request = StepRequest("Inicio", ScreenState())
    private val ok = """{"choices":[{"finish_reason":"tool_calls","message":{"tool_calls":[{"function":{"name":"go_home","arguments":"{}"}}]}}]}"""

    private fun checkCommon(body: JSONObject, model: String) {
        assertEquals(model, body.getString("model"))
        assertEquals("required", body.getString("tool_choice"))
        assertFalse(body.getBoolean("parallel_tool_calls"))
        assertEquals(11, body.getJSONArray("tools").length())
        val messages = body.getJSONArray("messages")
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals(PromptBuilder.systemPrompt, messages.getJSONObject(0).getString("content"))
        assertEquals("user", messages.getJSONObject(1).getString("role"))
    }

    @Test fun `el agente pregunta el dato que falta antes de crear y no acepta valores por defecto`() {
        // En el emulador, «Añadir una nueva alarma» guardaba una alarma a la 1:00 con OK y después preguntaba la hora.
        val prompt = PromptBuilder.systemPrompt
        org.junit.jupiter.api.Assertions.assertTrue(prompt.contains("ANTES de empezar"))
        org.junit.jupiter.api.Assertions.assertTrue(prompt.contains("¿A qué hora quieres la alarma?"))
        org.junit.jupiter.api.Assertions.assertTrue(prompt.contains("Nunca toques OK, Guardar"))
        org.junit.jupiter.api.Assertions.assertTrue(prompt.contains("Nunca crees otro igual"), "tras guardar, terminar; no volver a crear")
    }

    @Test fun `gemini request shape`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(ok))
            val model = GeminiModel.forModels("gkey", listOf("gemini-x"), OkHttpClient(), server.url("/v1/chat").toString()).single()
            assertEquals(AgentAction.GoHome, runBlocking { model.decideNextStep(request) })
            val recorded = server.takeRequest()
            assertEquals("/v1/chat", recorded.path)
            assertEquals("Bearer gkey", recorded.getHeader("Authorization"))
            val body = JSONObject(recorded.body.readUtf8())
            checkCommon(body, "gemini-x")
            assertEquals(2048, body.getInt("max_tokens"))
            assertFalse(body.has("max_completion_tokens"))
            assertFalse(body.has("reasoning_effort"))
        }
    }

    @Test fun `groq request shape with and without reasoning effort`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(ok))
            server.enqueue(MockResponse().setBody(ok))
            server.enqueue(MockResponse().setBody(ok))
            val models = GroqModel.forModels("qkey", listOf("openai/gpt-oss-120b", "qwen/qwen3-32b", "llama-3.3"), OkHttpClient(), server.url("/openai").toString())
            models.forEach { runBlocking { it.decideNextStep(request) } }
            val bodies = (1..3).map {
                val r = server.takeRequest()
                assertEquals("/openai", r.path)
                assertEquals("Bearer qkey", r.getHeader("Authorization"))
                JSONObject(r.body.readUtf8())
            }
            checkCommon(bodies[0], "openai/gpt-oss-120b")
            assertEquals(2048, bodies[0].getInt("max_completion_tokens"))
            assertFalse(bodies[0].has("max_tokens"))
            assertEquals("low", bodies[0].getString("reasoning_effort"))
            assertEquals("low", bodies[1].getString("reasoning_effort"))
            assertFalse(bodies[2].has("reasoning_effort"))
        }
    }

    private fun router(server: MockWebServer) =
        ModelRouter(GroqModel.forModels("k", listOf("m"), OkHttpClient(), server.url("/c").toString()))

    @Test fun `retry after up to 10s retries once`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "0"))
            server.enqueue(MockResponse().setBody(ok))
            assertEquals(AgentAction.GoHome, runBlocking { router(server).decideNextStep(request) })
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun `retry after above 10s does not retry`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "11"))
            server.enqueue(MockResponse().setBody(ok))
            val e = runCatching { runBlocking { router(server).decideNextStep(request) } }.exceptionOrNull()
            assertTrue(e is IOException)
            assertEquals(1, server.requestCount)
        }
    }
}
