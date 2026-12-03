package com.aura.mvp.engine.replies

import com.aura.mvp.engine.contracts.LocalBackend
import com.aura.mvp.engine.contracts.LocalLlm
import com.aura.mvp.engine.contracts.LocalModelStatus
import com.aura.mvp.engine.fakes.FakeLocalLlm
import com.aura.mvp.engine.fakes.FakeLocalModelManager
import com.aura.mvp.engine.fakes.sampleChat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GemmaReplySuggesterTest {

    private val valid = """{"respuestas":["Mejor, gracias","¿Y tú cómo estás?","Hablamos luego"]}"""

    private suspend fun setup(llm: LocalLlm, ready: Boolean = true): Pair<GemmaReplySuggester, FakeLocalModelManager> {
        val manager = FakeLocalModelManager(
            initial = if (ready) LocalModelStatus.Downloaded else LocalModelStatus.NotDownloaded,
            llm = llm
        )
        if (llm is FakeLocalLlm) llm.load("x", LocalBackend.GPU)
        return GemmaReplySuggester(manager) to manager
    }

    @Test fun `es local`() { assertTrue(GemmaReplySuggester(FakeLocalModelManager()).isLocal) }

    @Test fun `salida valida`() = runBlocking {
        val llm = FakeLocalLlm(listOf(valid))
        val (s, _) = setup(llm)
        assertEquals(listOf("Mejor, gracias", "¿Y tú cómo estás?", "Hablamos luego"), s.suggest(sampleChat()))
        assertEquals(1, llm.prompts.size)
        assertEquals(ReplyPrompt.SYSTEM, llm.prompts[0].first)
        assertEquals(ReplyPrompt.userMessage(sampleChat()), llm.prompts[0].second)
    }

    @Test fun `un reintento si la primera sale invalida`() = runBlocking {
        val llm = FakeLocalLlm(listOf("no sé", valid))
        val (s, _) = setup(llm)
        assertEquals(3, s.suggest(sampleChat())?.size)
        assertEquals(2, llm.prompts.size)
    }

    @Test fun `dos invalidas es null tras dos intentos`() = runBlocking {
        val llm = FakeLocalLlm(listOf("no sé"))
        val (s, _) = setup(llm)
        assertNull(s.suggest(sampleChat()))
        assertEquals(2, llm.prompts.size)
    }

    @Test fun `modelo no listo no llama al llm`() = runBlocking {
        val llm = FakeLocalLlm(listOf(valid))
        val (s, manager) = setup(llm, ready = false)
        assertNull(s.suggest(sampleChat()))
        assertEquals(1, manager.ensureLoadedCalls)
        assertEquals(0, llm.prompts.size)
    }

    @Test fun `excepcion es null`() = runBlocking {
        val llm = object : LocalLlm by FakeLocalLlm() {
            override suspend fun generate(system: String, user: String): String = error("boom")
        }
        val (s, _) = setup(llm)
        assertNull(s.suggest(sampleChat()))
    }

    @Test fun `cancelacion se propaga`() {
        val llm = object : LocalLlm by FakeLocalLlm() {
            override suspend fun generate(system: String, user: String): String = throw CancellationException("x")
        }
        assertThrows(CancellationException::class.java) {
            runBlocking { setup(llm).first.suggest(sampleChat()) }
        }
    }

    @Test fun `un error nativo como OutOfMemoryError es null`() = runBlocking {
        val llm = object : LocalLlm by FakeLocalLlm() {
            override suspend fun generate(system: String, user: String): String = throw OutOfMemoryError("nativo")
        }
        val (s, _) = setup(llm)
        assertNull(s.suggest(sampleChat()))
    }
}
