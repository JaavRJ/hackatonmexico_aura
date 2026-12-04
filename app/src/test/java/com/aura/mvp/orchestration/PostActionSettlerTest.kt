package com.aura.mvp.orchestration

import com.aura.mvp.engine.contracts.ScreenStabilizer
import com.aura.mvp.engine.screen.AccessibilityScreenStabilizer
import com.aura.mvp.orchestration.agent.AgentAction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PostActionSettlerTest {

    /** Estabilizador falso: registra los parámetros usados y devuelve [stable]. */
    private class FakeStabilizer(var stable: Boolean = true) : ScreenStabilizer {
        val calls = mutableListOf<Pair<Long, Long>>()
        override suspend fun awaitStable(quietMs: Long, timeoutMs: Long): Boolean {
            calls += quietMs to timeoutMs
            return stable
        }
    }

    @Test
    fun `la politica depende del tipo de accion`() {
        assertEquals(PostActionSettler.LAUNCH, PostActionSettler.policyFor(AgentAction.DiagnoseAndLaunchApp("Maps")))
        assertEquals(PostActionSettler.TYPE_TEXT, PostActionSettler.policyFor(AgentAction.TypeText("n1", "hola")))
        assertEquals(PostActionSettler.DEFAULT, PostActionSettler.policyFor(AgentAction.GoBack))
        assertTrue(PostActionSettler.LAUNCH.timeoutMs > PostActionSettler.DEFAULT.timeoutMs)
    }

    @Test
    fun `usa quiet y timeout de la politica de la accion`() {
        runTest {
            val fake = FakeStabilizer()
            val settler = PostActionSettler(fake)
            settler.runAndSettle(AgentAction.DiagnoseAndLaunchApp("Maps")) { }
            settler.runAndSettle(AgentAction.GoBack) { }
            assertEquals(
                listOf(
                    PostActionSettler.LAUNCH.quietMs to PostActionSettler.LAUNCH.timeoutMs,
                    PostActionSettler.DEFAULT.quietMs to PostActionSettler.DEFAULT.timeoutMs,
                ),
                fake.calls,
            )
        }
    }

    @Test
    fun `false del estabilizador no detiene ni cambia el resultado del gesto`() {
        runTest {
            val settler = PostActionSettler(FakeStabilizer(stable = false))
            assertEquals(true, settler.runAndSettle(AgentAction.GoBack) { true })
            assertEquals(false, settler.runAndSettle(AgentAction.GoBack) { false })
        }
    }

    @Test
    fun `el gesto se ejecuta antes de esperar`() {
        runTest {
            val order = mutableListOf<String>()
            val stabilizer = object : ScreenStabilizer {
                override suspend fun awaitStable(quietMs: Long, timeoutMs: Long): Boolean {
                    order += "wait"; return true
                }
            }
            PostActionSettler(stabilizer).runAndSettle(AgentAction.GoBack) { order += "gesture" }
            assertEquals(listOf("gesture", "wait"), order)
        }
    }

    @Test
    fun `el evento emitido durante el gesto se cuenta y reinicia la quietud`() {
        runTest {
            val src = MutableSharedFlow<Long>(extraBufferCapacity = 8)
            val settler = PostActionSettler(AccessibilityScreenStabilizer(src))
            settler.runAndSettle(AgentAction.GoBack) {
                delay(100)
                src.emit(1L) // el toque provoca el evento mientras el gesto sigue en curso
                delay(50)
            }
            // gesto 150 ms + una ventana completa de quietud (250 ms) tras el evento
            assertEquals(150L + PostActionSettler.DEFAULT.quietMs, currentTime)
        }
    }

    @Test
    fun `sin eventos solo espera la quietud tras el gesto`() {
        runTest {
            val settler = PostActionSettler(AccessibilityScreenStabilizer(MutableSharedFlow(extraBufferCapacity = 8)))
            settler.runAndSettle(AgentAction.GoBack) { delay(100) }
            assertEquals(100L + PostActionSettler.DEFAULT.quietMs, currentTime)
        }
    }

    @Test
    fun `eventos continuos terminan en el timeout sin error`() {
        runTest {
            val src = MutableSharedFlow<Long>(extraBufferCapacity = 8)
            val ticker = launch { while (true) { delay(50); src.emit(0L) } }
            val settler = PostActionSettler(AccessibilityScreenStabilizer(src))
            assertEquals("ok", settler.runAndSettle(AgentAction.TypeText("n1", "x")) { "ok" })
            assertEquals(PostActionSettler.TYPE_TEXT.timeoutMs, currentTime)
            ticker.cancel()
        }
    }

    @Test
    fun `settleAfterFailure usa la politica corta`() {
        runTest {
            val fake = FakeStabilizer()
            PostActionSettler(fake).settleAfterFailure()
            assertEquals(listOf(PostActionSettler.FAILURE.quietMs to PostActionSettler.FAILURE.timeoutMs), fake.calls)
        }
    }
}
