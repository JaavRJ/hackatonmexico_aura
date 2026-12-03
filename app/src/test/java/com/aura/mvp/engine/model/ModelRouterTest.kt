package com.aura.mvp.engine.model

import com.aura.mvp.engine.contracts.LanguageModel
import com.aura.mvp.engine.contracts.StepRequest
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.IntentType
import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.IOException

class ModelRouterTest {
    private class Fake(override val name: String, val outcome: () -> AgentAction?) : LanguageModel {
        override val isLocal = false
        var calls = 0
        override suspend fun decideNextStep(request: StepRequest): AgentAction? { calls++; return outcome() }
        override suspend fun classifyIntent(transcript: String) = IntentType.NAVIGATION
    }

    private val request = StepRequest("meta", ScreenState())

    @Test fun `primary ok does not call the next model`() = runBlocking {
        val a = Fake("a") { AgentAction.GoHome }
        val b = Fake("b") { AgentAction.GoBack }
        assertEquals(AgentAction.GoHome, ModelRouter(listOf(a, b)).decideNextStep(request))
        assertEquals(0, b.calls)
    }

    @Test fun `io failure and http failure fall to the next model`() = runBlocking {
        val a = Fake("a") { throw IOException("red") }
        val b = Fake("b") { throw HttpFailure(500, 1500) }
        val c = Fake("c") { AgentAction.GoBack }
        assertEquals(AgentAction.GoBack, ModelRouter(listOf(a, b, c)).decideNextStep(request))
        assertEquals(1, a.calls); assertEquals(1, b.calls)
    }

    @Test fun `all failing throws IOException`() {
        val router = ModelRouter(listOf(Fake("a") { throw IOException("x") }, Fake("b") { throw HttpFailure(404, 0) }))
        assertThrows(IOException::class.java) { runBlocking { router.decideNextStep(request) } }
    }

    @Test fun `null from a model counts as failure like today and falls back`() = runBlocking {
        val a = Fake("a") { null }
        val b = Fake("b") { AgentAction.GoHome }
        assertEquals(AgentAction.GoHome, ModelRouter(listOf(a, b)).decideNextStep(request))
        val onlyNull = ModelRouter(listOf(Fake("n") { null }))
        assertThrows(IOException::class.java) { runBlocking { onlyNull.decideNextStep(request) } }
    }

    @Test fun `cancellation propagates without fallback`() {
        val a = Fake("a") { throw CancellationException("cancelado") }
        val b = Fake("b") { AgentAction.GoHome }
        assertThrows(CancellationException::class.java) { runBlocking { ModelRouter(listOf(a, b)).decideNextStep(request) } }
        assertEquals(0, b.calls)
    }

    @Test fun `a real 429 is retried once`() = runBlocking {
        var n = 0
        val a = Fake("a") { if (n++ == 0) throw HttpFailure(429, 0) else AgentAction.GoHome }
        assertEquals(AgentAction.GoHome, ModelRouter(listOf(a)).decideNextStep(request))
        assertEquals(2, a.calls)
    }

    @Test fun `empty list is a configuration error`() {
        assertThrows(IllegalStateException::class.java) { runBlocking { ModelRouter(emptyList()).decideNextStep(request) } }
    }

    @Test fun `provider order follows the primary provider and skips missing keys`() {
        val client = okhttp3.OkHttpClient()
        val g = GeminiModel("k", listOf("g1", " g2 ", ""), client)
        val q = GroqModel("k", listOf("q1"), client)
        fun names(r: ModelRouter) = r.javaClass.getDeclaredField("models").apply { isAccessible = true }
            .get(r).let { @Suppress("UNCHECKED_CAST") (it as List<LanguageModel>).map { m -> m.name } }
        assertEquals(listOf("GEMINI/g1", "GEMINI/g2", "GROQ/q1"), names(ModelRouter.forProviders("gemini", g, q)))
        assertEquals(listOf("GROQ/q1", "GEMINI/g1", "GEMINI/g2"), names(ModelRouter.forProviders("groq", g, q)))
        assertEquals(listOf("GROQ/q1"), names(ModelRouter.forProviders("gemini", null, q)))
    }
}
