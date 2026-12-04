package com.aura.mvp.engine

import com.aura.mvp.engine.contracts.EngineEvent
import com.aura.mvp.engine.contracts.EngineState
import com.aura.mvp.engine.contracts.GoalListener
import com.aura.mvp.engine.contracts.GoalRunner
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.presentation.AuraTexts
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultAuraEngineTest {

    private class Harness(scope: TestScope, runner: GoalRunner) {
        val engine = DefaultAuraEngine(runner, CoroutineScope(StandardTestDispatcher(scope.testScheduler) + Job()))
        val seen = mutableListOf<EngineState>()
        init {
            scope.backgroundScope.launch(kotlinx.coroutines.test.UnconfinedTestDispatcher(scope.testScheduler)) {
                engine.state.collect { s -> seen += s }
            }
        }
        fun send(e: EngineEvent) = engine.send(e)
    }

    private fun TestScope.harness(runner: GoalRunner) = Harness(this, runner)

    private val tap = AgentAction.GoBack
    private fun runner(block: suspend (String, GoalListener) -> Unit) = object : GoalRunner {
        override suspend fun run(goal: String, turbo: Boolean, listener: GoalListener) = block(goal, listener)
    }

    @Test fun `exito`() = runTest {
        val h = harness(runner { _, l ->
            l.onStatus("Buscando…"); l.onBeforeAction(tap); l.onStatus("Avanzando…")
            l.onComplete(AgentAction.GoalReached("Hecho"), true)
        })
        h.send(EngineEvent.Goal("haz algo")); advanceUntilIdle()
        assertEquals(listOf(
            EngineState.Idle,
            EngineState.Thinking("haz algo", AuraTexts.PREPARING),
            EngineState.Thinking("haz algo", "Buscando…"),
            EngineState.Acting("haz algo", AuraTexts.WORKING),
            EngineState.Acting("haz algo", "Avanzando…"),
            EngineState.Done("Hecho", true, AgentAction.GoalReached("Hecho"))
        ), h.seen)
    }

    @Test fun `aclaracion y respuesta combinan la peticion`() = runTest {
        val goals = mutableListOf<String>()
        val h = harness(runner { g, l ->
            goals += g
            if (goals.size == 1) l.onClarification("¿A quién?") else l.onComplete(AgentAction.GoalReached("ok"), true)
        })
        h.send(EngineEvent.Goal("llama")); advanceUntilIdle()
        assertEquals(EngineState.NeedsClarification("llama", "¿A quién?"), h.engine.state.value)
        h.send(EngineEvent.Answer("a Ana")); advanceUntilIdle()
        assertEquals(listOf("llama", "llama. El usuario aclara: a Ana"), goals)
        assertEquals(EngineState.Done("ok", true, AgentAction.GoalReached("ok")), h.engine.state.value)
    }

    @Test fun `cancelar una aclaracion pendiente la pasa a Cancelled y un Answer posterior se ignora`() = runTest {
        var runs = 0
        val h = harness(runner { _, l -> runs++; l.onClarification("¿Qué mensaje?") })
        h.send(EngineEvent.Goal("escribe")); advanceUntilIdle()
        assertTrue(h.engine.state.value is EngineState.NeedsClarification)
        h.send(EngineEvent.Cancel); advanceUntilIdle()
        assertEquals(EngineState.Cancelled, h.engine.state.value)
        h.send(EngineEvent.Answer("hola")); advanceUntilIdle()
        assertEquals(EngineState.Cancelled, h.engine.state.value)
        assertEquals(1, runs)
    }

    @Test fun `confirmacion aprobada`() = runTest {
        var result: Boolean? = null
        val h = harness(runner { _, l ->
            result = l.onConfirmation("¿Enviar?")
            l.onBeforeAction(tap)
            l.onComplete(tap, true)
        })
        h.send(EngineEvent.Goal("envía")); advanceUntilIdle()
        val q = h.engine.state.value as EngineState.NeedsConfirmation
        assertEquals("¿Enviar?", q.question)
        h.send(EngineEvent.Confirm(q.id, true)); advanceUntilIdle()
        assertEquals(true, result)
        assertTrue(h.seen.any { it is EngineState.Acting })
        assertEquals(EngineState.Done(AuraTexts.TASK_DONE, true, tap), h.engine.state.value)
    }

    @Test fun `confirmacion rechazada termina cancelada`() = runTest {
        var reachedAfter = false
        val h = harness(runner { _, l ->
            l.onConfirmation("¿Enviar?")
            reachedAfter = true   // no debe ejecutarse: el rechazo cancela al runner
            // sin onError: Cancelled debe venir de confirm()
        })
        h.send(EngineEvent.Goal("envía")); advanceUntilIdle()
        val q = h.engine.state.value as EngineState.NeedsConfirmation
        h.send(EngineEvent.Confirm(q.id, false)); advanceUntilIdle()
        assertFalse(reachedAfter)
        assertEquals(EngineState.Cancelled, h.engine.state.value)
    }

    @Test fun `confirm con id equivocado se ignora`() = runTest {
        var result: Boolean? = null
        val h = harness(runner { _, l -> result = l.onConfirmation("¿?"); l.onComplete(tap, true) })
        h.send(EngineEvent.Goal("x")); advanceUntilIdle()
        val q = h.engine.state.value as EngineState.NeedsConfirmation
        h.send(EngineEvent.Confirm("otro", true)); advanceUntilIdle()
        assertEquals(q, h.engine.state.value)
        assertNull(result)
        h.send(EngineEvent.Confirm(q.id, true)); advanceUntilIdle()
        assertEquals(true, result)
    }

    @Test fun `cancel a mitad de paso ignora callbacks tardios`() = runTest {
        val gate = CompletableDeferred<Unit>()
        var afterCancelReached = false
        var lateListener: GoalListener? = null
        val h = harness(runner { _, l ->
            lateListener = l
            l.onBeforeAction(tap)
            try { gate.await() } finally { /* cancelado */ }
            afterCancelReached = true
        })
        h.send(EngineEvent.Goal("x")); advanceUntilIdle()
        h.send(EngineEvent.Cancel); advanceUntilIdle()
        assertEquals(EngineState.Cancelled, h.engine.state.value)
        lateListener!!.onStatus("tarde"); lateListener!!.onBeforeAction(tap)
        lateListener!!.onComplete(tap, true); lateListener!!.onError("boom")
        assertEquals(EngineState.Cancelled, h.engine.state.value)
        gate.complete(Unit); advanceUntilIdle()
        assertFalse(afterCancelReached)
        assertEquals(EngineState.Cancelled, h.engine.state.value)
        assertEquals(EngineState.Cancelled, h.seen.last())
    }

    @Test fun `cancel durante confirmacion devuelve false y queda cancelado`() = runTest {
        var result: Boolean? = null
        var cancelled = false
        val h = harness(runner { _, l ->
            try { result = l.onConfirmation("¿?") } catch (e: kotlinx.coroutines.CancellationException) { cancelled = true; throw e }
            l.onComplete(tap, true)
        })
        h.send(EngineEvent.Goal("x")); advanceUntilIdle()
        assertTrue(h.engine.state.value is EngineState.NeedsConfirmation)
        h.send(EngineEvent.Cancel); advanceUntilIdle()
        assertEquals(EngineState.Cancelled, h.engine.state.value)
        assertTrue(cancelled)
        assertNull(result)
    }

    @Test fun `error de red es Failed`() = runTest {
        val h = harness(runner { _, l -> l.onError("AURA no pudo conectarse. Verifica tu conexión a internet.") })
        h.send(EngineEvent.Goal("x")); advanceUntilIdle()
        assertEquals(EngineState.Failed("AURA no pudo conectarse. Verifica tu conexión a internet."), h.engine.state.value)
    }

    @Test fun `accion cancelada en onError es Cancelled`() = runTest {
        val h = harness(runner { _, l -> l.onError("Acción cancelada. Puedes corregir el borrador.") })
        h.send(EngineEvent.Goal("x")); advanceUntilIdle()
        assertEquals(EngineState.Cancelled, h.engine.state.value)
    }

    @Test fun `goal nuevo cancela el primero antes de arrancar el segundo`() = runTest {
        val log = mutableListOf<String>()
        val h = harness(runner { g, l ->
            log += "start $g"
            try {
                if (g == "uno") kotlinx.coroutines.awaitCancellation() else l.onComplete(tap, true)
            } finally { if (g == "uno") log += "cancelled uno" }
        })
        h.send(EngineEvent.Goal("uno")); advanceUntilIdle()
        h.send(EngineEvent.Goal("dos")); advanceUntilIdle()
        assertEquals(listOf("start uno", "cancelled uno", "start dos"), log)
        assertEquals(EngineState.Done(AuraTexts.TASK_DONE, true, tap), h.engine.state.value)
    }

    @Test fun `excepcion inesperada es Failed`() = runTest {
        val h = harness(runner { _, _ -> throw IllegalStateException("x") })
        h.send(EngineEvent.Goal("x")); advanceUntilIdle()
        assertEquals(EngineState.Failed(AuraTexts.TASK_FAILED), h.engine.state.value)
    }

    @Test fun `textos de DiagnoseAndLaunchApp`() = runTest {
        val a = AgentAction.DiagnoseAndLaunchApp("Waze")
        val h = harness(runner { _, l -> l.onComplete(a, false) })
        h.send(EngineEvent.Goal("x")); advanceUntilIdle()
        assertEquals(EngineState.Done("No encontré esa aplicación.", false, a), h.engine.state.value)
    }

    @Test fun `goal nuevo durante NeedsConfirmation cancela la anterior y arranca la nueva`() = runTest {
        var cancelled = false
        val h = harness(runner { g, l ->
            if (g == "uno") {
                try { l.onConfirmation("¿?") } catch (e: kotlinx.coroutines.CancellationException) { cancelled = true; throw e }
            } else l.onComplete(tap, true)
        })
        h.send(EngineEvent.Goal("uno")); advanceUntilIdle()
        val q = h.engine.state.value as EngineState.NeedsConfirmation
        h.send(EngineEvent.Goal("dos")); advanceUntilIdle()
        assertTrue(cancelled)
        assertEquals(EngineState.Done(AuraTexts.TASK_DONE, true, tap), h.engine.state.value)
        h.send(EngineEvent.Confirm(q.id, true)); advanceUntilIdle()
        assertEquals(EngineState.Done(AuraTexts.TASK_DONE, true, tap), h.engine.state.value)
    }

    @Test fun `confirm tardio tras Cancel se ignora`() = runTest {
        val h = harness(runner { _, l -> l.onConfirmation("¿?"); l.onComplete(tap, true) })
        h.send(EngineEvent.Goal("x")); advanceUntilIdle()
        val q = h.engine.state.value as EngineState.NeedsConfirmation
        h.send(EngineEvent.Cancel); advanceUntilIdle()
        h.send(EngineEvent.Confirm(q.id, true)); advanceUntilIdle()
        assertEquals(EngineState.Cancelled, h.engine.state.value)
    }

    @Test fun `answer fuera de NeedsClarification se ignora`() = runTest {
        var runs = 0
        val h = harness(runner { _, l -> runs++; l.onComplete(tap, true) })
        h.send(EngineEvent.Answer("hola")); advanceUntilIdle()
        assertEquals(EngineState.Idle, h.engine.state.value)
        h.send(EngineEvent.Goal("x")); advanceUntilIdle()
        h.send(EngineEvent.Answer("hola")); advanceUntilIdle()
        assertEquals(1, runs)
        assertEquals(EngineState.Done(AuraTexts.TASK_DONE, true, tap), h.engine.state.value)
    }

    @Test fun `onConfirmation tras Cancel devuelve false`() = runTest {
        var listener: GoalListener? = null
        val gate = CompletableDeferred<Unit>()
        val h = harness(runner { _, l -> listener = l; gate.await() })
        h.send(EngineEvent.Goal("x")); advanceUntilIdle()
        h.send(EngineEvent.Cancel); advanceUntilIdle()
        assertFalse(listener!!.onConfirmation("¿?"))
        assertEquals(EngineState.Cancelled, h.engine.state.value)
    }

    @Test fun `runner que retorna sin callback terminal es Failed`() = runTest {
        val h = harness(runner { _, _ -> })
        h.send(EngineEvent.Goal("x")); advanceUntilIdle()
        assertEquals(EngineState.Failed(AuraTexts.TASK_FAILED), h.engine.state.value)
    }
}
