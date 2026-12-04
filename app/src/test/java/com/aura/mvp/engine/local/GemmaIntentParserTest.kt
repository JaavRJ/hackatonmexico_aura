package com.aura.mvp.engine.local

import com.aura.mvp.engine.contracts.IntentKind
import com.aura.mvp.engine.contracts.LocalModelStatus
import com.aura.mvp.engine.contracts.LocalLlm
import com.aura.mvp.engine.fakes.FakeLocalLlm
import com.aura.mvp.engine.fakes.FakeLocalModelManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class GemmaIntentParserTest {

    private val valid = """{"intencion":"enviar_mensaje","app":"WhatsApp","parametros":{"contacto":"Laura","mensaje":"ya llegué"}}"""

    private suspend fun setup(llm: LocalLlm, ready: Boolean = true): Pair<GemmaIntentParser, FakeLocalModelManager> {
        val manager = FakeLocalModelManager(
            initial = if (ready) LocalModelStatus.Downloaded else LocalModelStatus.NotDownloaded,
            llm = llm
        )
        if (llm is FakeLocalLlm) llm.load("x", com.aura.mvp.engine.contracts.LocalBackend.GPU)
        return GemmaIntentParser(manager) to manager
    }

    @Test fun `json limpio`() = runBlocking {
        val llm = FakeLocalLlm(listOf(valid))
        val (parser, _) = setup(llm)
        val r = parser.parseIntent("mándale a Laura que ya llegué")
        assertEquals(IntentKind.SEND_MESSAGE, r?.kind)
        assertEquals("WhatsApp", r?.app)
        assertEquals(mapOf("contacto" to "Laura", "mensaje" to "ya llegué"), r?.params)
        assertEquals(1, llm.prompts.size)
        assertEquals(IntentPrompt.userMessage("mándale a Laura que ya llegué"), llm.prompts[0].second)
    }

    @Test fun `con cercas de markdown`() = runBlocking {
        val llm = FakeLocalLlm(listOf("```json\n$valid\n```"))
        val (parser, _) = setup(llm)
        assertEquals(IntentKind.SEND_MESSAGE, parser.parseIntent("x")?.kind)
    }

    @Test fun `con texto antes y despues`() = runBlocking {
        val llm = FakeLocalLlm(listOf("Claro, aquí va: $valid Espero que sirva."))
        val (parser, _) = setup(llm)
        assertEquals(IntentKind.SEND_MESSAGE, parser.parseIntent("x")?.kind)
    }

    @Test fun `intencion fuera del catalogo reintenta una vez y da null`() = runBlocking {
        val llm = FakeLocalLlm(listOf("""{"intencion":"llamar","app":null,"parametros":{}}"""))
        val (parser, _) = setup(llm)
        assertNull(parser.parseIntent("x"))
        assertEquals(2, llm.prompts.size)
    }

    @Test fun `primera invalida y segunda valida`() = runBlocking {
        val llm = FakeLocalLlm(listOf("no es json", valid))
        val (parser, _) = setup(llm)
        assertEquals(IntentKind.SEND_MESSAGE, parser.parseIntent("x")?.kind)
        assertEquals(2, llm.prompts.size)
    }

    @Test fun `modelo no listo da null sin llamar al llm`() = runBlocking {
        val llm = FakeLocalLlm(listOf(valid))
        val (parser, manager) = setup(llm, ready = false)
        assertNull(parser.parseIntent("x"))
        assertEquals(1, manager.ensureLoadedCalls)
        assertEquals(0, llm.prompts.size)
    }

    @Test fun `llm cerrado entre ensureLoaded y generate da null sin reintento`() = runBlocking {
        val llm = FakeLocalLlm(listOf(valid)) // sin cargar: generate lanza como si se hubiera cerrado
        val manager = FakeLocalModelManager(initial = LocalModelStatus.Downloaded, llm = llm)
        assertNull(GemmaIntentParser(manager).parseIntent("x"))
        assertEquals(0, llm.prompts.size)
    }

    @Test fun `llm nulo da null`() = runBlocking {
        val manager = FakeLocalModelManager(initial = LocalModelStatus.Downloaded, llm = null)
        assertNull(GemmaIntentParser(manager).parseIntent("x"))
    }

    @Test fun `excepcion del llm da null`() = runBlocking {
        val llm = object : LocalLlm by FakeLocalLlm() {
            override suspend fun generate(system: String, user: String): String = error("boom")
        }
        val (parser, _) = setup(llm)
        assertNull(parser.parseIntent("x"))
    }

    @Test fun `la cancelacion se propaga`() {
        val llm = object : LocalLlm by FakeLocalLlm() {
            override suspend fun generate(system: String, user: String): String = throw CancellationException("cancelado")
        }
        assertThrows(CancellationException::class.java) {
            runBlocking { setup(llm).first.parseIntent("x") }
        }
    }

    @Test fun `abrir app valido`() = runBlocking {
        val llm = FakeLocalLlm(listOf("""{"intencion":"abrir_app","app":"YouTube","parametros":{}}"""))
        val r = setup(llm).first.parseIntent("ábreme lo de los videos")
        assertNotNull(r)
        assertEquals(IntentKind.OPEN_APP, r?.kind)
        assertEquals("YouTube", r?.app)
    }
}
