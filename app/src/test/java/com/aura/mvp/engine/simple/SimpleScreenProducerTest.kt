package com.aura.mvp.engine.simple

import com.aura.mvp.engine.contracts.ScreenSimplifier
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleScreen
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.fakes.sampleBankState
import com.aura.mvp.engine.model.TextCompleter
import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

class SimpleScreenProducerTest {

    private val state = sampleBankState()
    private val validator = DefaultSimpleScreenValidator()

    private fun screen(vararg nodes: String) =
        SimpleScreen("Banco", emptyList(), nodes.mapIndexed { i, n -> SimpleOption("Op $i", nodeId = n) }, "¿Qué hacemos?")

    /** Devuelve intentos en orden y guarda los avisos recibidos. */
    private class Scripted(vararg val attempts: SimplifyAttempt) : ScreenSimplifier, DiagnosingSimplifier {
        override val isLocal = false
        val feedbacks = mutableListOf<String?>()
        override suspend fun simplify(state: ScreenState, level: SimplifyLevel) = attempt(state, level, null).screen
        override suspend fun attempt(state: ScreenState, level: SimplifyLevel, feedback: String?): SimplifyAttempt {
            feedbacks += feedback
            return attempts[feedbacks.size - 1]
        }
    }

    private fun ok(s: SimpleScreen) = SimplifyAttempt(s, null)

    @Test fun `con 3 opciones validas no reintenta`() = runBlocking<Unit> {
        val m = Scripted(ok(screen("n3", "n4", "n5")))
        val p = SimpleScreenProducer(m, validator).produce(state, SimplifyLevel.CARDS)
        assertEquals(3, p.screen!!.options.size)
        assertNull(p.failure)
        assertEquals(1, m.feedbacks.size)
    }

    @Test fun `con 2 validas reintenta con aviso y usa el segundo si llega a 3`() = runBlocking<Unit> {
        val m = Scripted(ok(screen("n3", "n4", "n99")), ok(screen("n3", "n4", "n5")))
        val p = SimpleScreenProducer(m, validator).produce(state, SimplifyLevel.CARDS)
        assertEquals(3, p.screen!!.options.size)
        assertEquals(2, m.feedbacks.size)
        val aviso = m.feedbacks[1]!!
        assertTrue(aviso.contains("n99") && aviso.contains("no existe"), aviso)
    }

    @Test fun `si el reintento sigue en 2 acepta con 2`() = runBlocking<Unit> {
        val m = Scripted(ok(screen("n3", "n4", "n99")), ok(screen("n3", "n4", "n98")))
        val p = SimpleScreenProducer(m, validator).produce(state, SimplifyLevel.CARDS)
        assertEquals(2, p.screen!!.options.size)
        assertNull(p.failure)
    }

    @Test fun `si el reintento falla se queda con las 2 del primero`() = runBlocking<Unit> {
        val m = Scripted(ok(screen("n3", "n4", "n99")), SimplifyAttempt(null, SimpleFailure.TIMEOUT))
        val p = SimpleScreenProducer(m, validator).produce(state, SimplifyLevel.CARDS)
        assertEquals(2, p.screen!!.options.size)
    }

    @Test fun `con 1 opcion en los dos intentos es pocas_opciones`() = runBlocking<Unit> {
        val m = Scripted(ok(screen("n3", "n99", "n98")), ok(screen("n4", "n97")))
        val p = SimpleScreenProducer(m, validator).produce(state, SimplifyLevel.CARDS)
        assertNull(p.screen)
        assertEquals(SimpleFailure.FEW_OPTIONS, p.failure)
        assertEquals("pocas_opciones", p.failure!!.logName)
        assertNotNull(p.validation)
    }

    @Test fun `un tiempo agotado o la red caida no se reintentan y dan su motivo`() = runBlocking<Unit> {
        val t = Scripted(SimplifyAttempt(null, SimpleFailure.TIMEOUT))
        assertEquals(SimpleFailure.TIMEOUT, SimpleScreenProducer(t, validator).produce(state, SimplifyLevel.CARDS).failure)
        assertEquals(1, t.feedbacks.size)
        val r = Scripted(SimplifyAttempt(null, SimpleFailure.NETWORK))
        assertEquals("red", SimpleScreenProducer(r, validator).produce(state, SimplifyLevel.CARDS).failure!!.logName)
        val i = Scripted(SimplifyAttempt(null, SimpleFailure.UNREADABLE))
        assertEquals("ilegible", SimpleScreenProducer(i, validator).produce(state, SimplifyLevel.CARDS).failure!!.logName)
    }

    @Test fun `un simplificador sin diagnostico se trata como ilegible`() = runBlocking<Unit> {
        val plain = object : ScreenSimplifier {
            override val isLocal = false
            override suspend fun simplify(state: ScreenState, level: SimplifyLevel): SimpleScreen? = null
        }
        assertEquals(SimpleFailure.UNREADABLE, SimpleScreenProducer(plain, validator).produce(state, SimplifyLevel.CARDS).failure)
    }

    @Test fun `con el simplificador real el tiempo agotado y la red dan su motivo`() = runBlocking<Unit> {
        val slow = object : TextCompleter {
            override val name = "lento"
            override suspend fun completeText(system: String, user: String): String { delay(5_000); return "{}" }
        }
        val t = CloudScreenSimplifier(listOf(slow), timeoutMs = 100).attempt(state, SimplifyLevel.CARDS, null)
        assertEquals(SimpleFailure.TIMEOUT, t.failure)
        val down = object : TextCompleter {
            override val name = "caido"
            override suspend fun completeText(system: String, user: String): String = throw IOException("x")
        }
        assertEquals(SimpleFailure.NETWORK, CloudScreenSimplifier(listOf(down)).attempt(state, SimplifyLevel.CARDS, null).failure)
        val junk = object : TextCompleter {
            override val name = "basura"
            override suspend fun completeText(system: String, user: String): String = "nada"
        }
        assertEquals(SimpleFailure.UNREADABLE, CloudScreenSimplifier(listOf(junk)).attempt(state, SimplifyLevel.CARDS, null).failure)
    }
}
