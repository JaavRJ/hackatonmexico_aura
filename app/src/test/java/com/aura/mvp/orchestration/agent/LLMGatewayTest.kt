package com.aura.mvp.orchestration.agent

import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

class LLMGatewayTest {
    @Test fun `invalid primary response falls back to a valid action and requires one tool`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"Hola"}}]}"""))
            server.enqueue(MockResponse().setBody(toolResponse("go_home").toString()))
            val gateway = LLMGateway("", "test-key", geminiUrl = server.url("/chat").toString())
            assertEquals(AgentAction.GoHome, gateway.decideNextStep("Inicio", ScreenState()))
            val request = JSONObject(server.takeRequest().body.readUtf8())
            assertEquals("required", request.getString("tool_choice"))
            assertFalse(request.getBoolean("parallel_tool_calls"))
            assertTrue(request.getInt("max_tokens") >= 1024)
            assertEquals(2, server.requestCount)
        }
    }
    @Test fun `http failure and truncated reply fall back to the next model`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(429))
            server.enqueue(MockResponse().setBody(toolResponse("go_home", finish = "length").toString()))
            server.enqueue(MockResponse().setBody(toolResponse("go_back").toString()))
            val url = server.url("/chat").toString()
            assertEquals(AgentAction.GoBack, LLMGateway("groq-test", "gemini-test", geminiUrl = url, groqUrl = url, primaryProvider = "gemini")
                .decideNextStep("Atrás", ScreenState()))
            server.takeRequest()
            server.takeRequest()
            val groqRequest = JSONObject(server.takeRequest().body.readUtf8())
            assertEquals("openai/gpt-oss-120b", groqRequest.getString("model"))
            assertTrue(groqRequest.has("max_completion_tokens"))
            assertFalse(groqRequest.has("max_tokens"))
        }
    }
    @Test fun `retries a real rate limit once instead of repeating configuration failures`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "0"))
            server.enqueue(MockResponse().setBody(toolResponse("go_home").toString()))
            val gateway = LLMGateway("groq-test", "", groqUrl = server.url("/chat").toString(),
                groqModels = listOf("openai/gpt-oss-120b"))
            assertEquals(AgentAction.GoHome, gateway.decideNextStep("Inicio", ScreenState()))
            assertEquals(2, server.requestCount)
        }
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404))
            val gateway = LLMGateway("groq-test", "", groqUrl = server.url("/chat").toString(),
                groqModels = listOf("unavailable-model"))
            assertThrows(java.io.IOException::class.java) { runBlocking { gateway.decideNextStep("Inicio", ScreenState()) } }
            assertEquals(1, server.requestCount)
        }
    }
    @Test fun `cancellation closes the request and never invokes fallback`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val client = OkHttpClient()
            val gateway = LLMGateway("", "test-key", httpClient = client, geminiUrl = server.url("/chat").toString())
            val requestJob = launch { gateway.decideNextStep("Inicio", ScreenState()) }
            withContext(Dispatchers.IO) { assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)) }
            withTimeout(2000L) { requestJob.cancelAndJoin() }
            assertTrue(requestJob.isCancelled)
            assertEquals(1, server.requestCount)
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }
    @Test fun `missing credentials produces a connection error instead of invalid intent`() = runBlocking {
        assertThrows(IllegalStateException::class.java) {
            runBlocking { LLMGateway("", "").decideNextStep("Busca fotos", ScreenState()) }
        }
        Unit
    }
}
