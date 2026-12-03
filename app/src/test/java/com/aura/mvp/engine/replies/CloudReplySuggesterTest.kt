package com.aura.mvp.engine.replies

import com.aura.mvp.engine.fakes.sampleChat
import com.aura.mvp.engine.model.TextCompleter
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CloudReplySuggesterTest {

    private val replies = """{"respuestas":["Mejor, gracias","¿Y tú cómo estás?","Hablamos luego"]}"""

    private fun body(content: String) =
        JSONObject().put("choices", org.json.JSONArray().put(JSONObject().put("message", JSONObject().put("content", content)))).toString()

    private fun suggester(
        gemini: MockWebServer,
        groq: MockWebServer,
        primary: String = "gemini",
        geminiKey: String = "gk",
        groqKey: String = "qk"
    ) = CloudReplySuggester(
        TextCompleter.forProviders(
            primary, geminiKey, listOf("g-model"), groqKey, listOf("q-model"), OkHttpClient(),
            gemini.url("/g").toString(), groq.url("/q").toString()
        )
    )

    @Test fun `no es local`() { assertFalse(CloudReplySuggester(emptyList()).isLocal) }

    @Test fun `respuesta valida del primario`() {
        MockWebServer().use { g -> MockWebServer().use { q ->
            g.enqueue(MockResponse().setBody(body(replies)))
            val r = runBlocking { suggester(g, q).suggest(sampleChat()) }
            assertEquals(3, r?.size)
            assertEquals(0, q.requestCount)
            val req = g.takeRequest()
            assertEquals("Bearer gk", req.getHeader("Authorization"))
            val json = JSONObject(req.body.readUtf8())
            assertEquals("g-model", json.getString("model"))
            assertFalse(json.has("tools"))
            val msgs = json.getJSONArray("messages")
            assertEquals(ReplyPrompt.SYSTEM, msgs.getJSONObject(0).getString("content"))
            assertEquals(ReplyPrompt.userMessage(sampleChat()), msgs.getJSONObject(1).getString("content"))
        } }
    }

    @Test fun `500 en el primario cae al otro proveedor`() {
        MockWebServer().use { g -> MockWebServer().use { q ->
            g.enqueue(MockResponse().setResponseCode(500))
            q.enqueue(MockResponse().setBody(body(replies)))
            assertEquals(3, runBlocking { suggester(g, q).suggest(sampleChat()) }?.size)
            assertEquals(1, g.requestCount)
            assertEquals(1, q.requestCount)
        } }
    }

    @Test fun `el primario groq se llama primero`() {
        MockWebServer().use { g -> MockWebServer().use { q ->
            q.enqueue(MockResponse().setBody(body(replies)))
            assertEquals(3, runBlocking { suggester(g, q, primary = "groq").suggest(sampleChat()) }?.size)
            assertEquals(0, g.requestCount)
        } }
    }

    @Test fun `salida invalida reintenta una vez`() {
        MockWebServer().use { g -> MockWebServer().use { q ->
            g.enqueue(MockResponse().setBody(body("no sé")))
            g.enqueue(MockResponse().setBody(body(replies)))
            assertEquals(3, runBlocking { suggester(g, q).suggest(sampleChat()) }?.size)
            assertEquals(2, g.requestCount)
        } }
    }

    @Test fun `sin claves es null y no hay trafico`() {
        MockWebServer().use { g -> MockWebServer().use { q ->
            assertNull(runBlocking { suggester(g, q, geminiKey = "", groqKey = " ").suggest(sampleChat()) })
            assertEquals(0, g.requestCount + q.requestCount)
        } }
    }

    @Test fun `todo falla es null`() {
        MockWebServer().use { g -> MockWebServer().use { q ->
            g.enqueue(MockResponse().setResponseCode(500))
            q.enqueue(MockResponse().setResponseCode(500))
            assertNull(runBlocking { suggester(g, q).suggest(sampleChat()) })
        } }
    }
}
