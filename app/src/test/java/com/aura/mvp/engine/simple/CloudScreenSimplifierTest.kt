package com.aura.mvp.engine.simple

import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.fakes.BANK_FIXTURE_OUTPUT
import com.aura.mvp.engine.fakes.bankFixtureState
import com.aura.mvp.engine.model.TextCompleter
import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.IOException

class CloudScreenSimplifierTest {

    /** Devuelve las salidas en orden; un [Throwable] en la lista se lanza. */
    private class ScriptedModel(override val name: String, vararg outputs: Any) : TextCompleter {
        private val queue = ArrayDeque(outputs.toList())
        val prompts = mutableListOf<Pair<String, String>>()
        override suspend fun completeText(system: String, user: String): String {
            prompts += system to user
            return when (val next = queue.removeFirstOrNull() ?: error("sin más salidas")) {
                is Throwable -> throw next
                is Long -> { delay(next); "{}" }
                else -> next as String
            }
        }
    }

    private val state = bankFixtureState()

    @Test fun `no es local`() { assertFalse(CloudScreenSimplifier(emptyList()).isLocal) }

    @Test fun `manda el prompt de simplificar y lee la salida`() = runBlocking<Unit> {
        val model = ScriptedModel("a", BANK_FIXTURE_OUTPUT)
        val screen = CloudScreenSimplifier(listOf(model)).simplify(state, SimplifyLevel.GUIDED)
        assertEquals("Banco Demo", screen?.title)
        assertEquals(SimplifyPrompt.SYSTEM, model.prompts.single().first)
        assertEquals(SimplifyPrompt.userMessage(state, SimplifyLevel.GUIDED), model.prompts.single().second)
    }

    @Test fun `salida ilegible tiene un reintento con el mismo modelo`() = runBlocking<Unit> {
        val a = ScriptedModel("a", "no sé", BANK_FIXTURE_OUTPUT)
        val b = ScriptedModel("b", BANK_FIXTURE_OUTPUT)
        assertNotNull(CloudScreenSimplifier(listOf(a, b)).simplify(state, SimplifyLevel.CARDS))
        assertEquals(2, a.prompts.size)
        assertEquals(0, b.prompts.size)
    }

    @Test fun `dos salidas ilegibles pasan al siguiente modelo`() = runBlocking<Unit> {
        val a = ScriptedModel("a", "x", "y")
        val b = ScriptedModel("b", BANK_FIXTURE_OUTPUT)
        assertNotNull(CloudScreenSimplifier(listOf(a, b)).simplify(state, SimplifyLevel.CARDS))
        assertEquals(2, a.prompts.size)
        assertEquals(1, b.prompts.size)
    }

    @Test fun `un error de red pasa al siguiente modelo sin reintentar`() = runBlocking<Unit> {
        val a = ScriptedModel("a", IOException("caído"))
        val b = ScriptedModel("b", BANK_FIXTURE_OUTPUT)
        assertNotNull(CloudScreenSimplifier(listOf(a, b)).simplify(state, SimplifyLevel.CARDS))
        assertEquals(1, a.prompts.size)
    }

    @Test fun `todo falla da null`() = runBlocking<Unit> {
        val a = ScriptedModel("a", IOException("caído"))
        val b = ScriptedModel("b", "x", "y")
        assertNull(CloudScreenSimplifier(listOf(a, b)).simplify(state, SimplifyLevel.CARDS))
    }

    @Test fun `sin modelos, sin permiso o sin nodos no manda nada`() = runBlocking<Unit> {
        val model = ScriptedModel("a", BANK_FIXTURE_OUTPUT)
        assertNull(CloudScreenSimplifier(emptyList()).simplify(state, SimplifyLevel.CARDS))
        assertNull(CloudScreenSimplifier(listOf(model), allowed = { false }).simplify(state, SimplifyLevel.CARDS))
        assertNull(CloudScreenSimplifier(listOf(model), allowed = { error("roto") }).simplify(state, SimplifyLevel.CARDS))
        assertNull(CloudScreenSimplifier(listOf(model)).simplify(ScreenState(activePackage = "x"), SimplifyLevel.CARDS))
        assertEquals(0, model.prompts.size)
    }

    @Test fun `el tope de tiempo devuelve null`() = runBlocking<Unit> {
        val slow = ScriptedModel("a", 5_000L)
        assertNull(CloudScreenSimplifier(listOf(slow), timeoutMs = 100).simplify(state, SimplifyLevel.CARDS))
    }

    @Test fun `la cancelacion se propaga`() {
        val model = ScriptedModel("a", CancellationException("fuera"))
        assertThrows(CancellationException::class.java) {
            runBlocking { CloudScreenSimplifier(listOf(model)).simplify(state, SimplifyLevel.CARDS) }
        }
    }
}
