package com.aura.mvp.modes.normal

import android.content.Context
import com.aura.mvp.engine.contracts.AuraEngine
import com.aura.mvp.engine.contracts.BannerKind
import com.aura.mvp.engine.contracts.EngineEvent
import com.aura.mvp.engine.contracts.EngineState
import com.aura.mvp.engine.contracts.OverlayHost
import com.aura.mvp.engine.contracts.ResultBanner
import com.aura.mvp.presentation.AuraTexts
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NormalModeTest {

    private class FakeEngine : AuraEngine {
        val flow = MutableStateFlow<EngineState>(EngineState.Idle)
        val sent = mutableListOf<EngineEvent>()
        override val state: StateFlow<EngineState> get() = flow
        override fun send(event: EngineEvent) { sent += event }
    }

    private class FakeSurface : NormalSurface {
        val log = mutableListOf<String>()
        var locked = false
        override var isSheetVisible = false
        var reviewAnswers = ArrayDeque<String?>()
        override fun lockTouches(message: String, onCancel: () -> Unit) { locked = true; lastCancel = onCancel; log += "lock:$message" }
        var lastCancel: (() -> Unit)? = null
        override fun updateLockMessage(message: String) { log += "msg:$message" }
        override fun unlockTouches() { locked = false; log += "unlock" }
        override fun showFab() { log += "fab+" }
        override fun hideFab() { log += "fab-" }
        override fun hideBottomSheet(restoreFab: Boolean) { log += "sheet-" }
        override fun showClarification(question: String) { log += "clarify:$question" }
        override fun showNoticeInSheet(text: String) { log += "notice:$text" }
        override suspend fun awaitReview(title: String, body: String, editable: String?): String? {
            log += "review:$title"
            return reviewAnswers.removeFirstOrNull()
        }
        override fun speakIfEnabled(text: String) { log += "speak:$text" }
        override fun stopSpeaking() { log += "stop" }
    }

    private class FakeHost : OverlayHost {
        override val context: Context = mockk(relaxed = true)
        var banner: ResultBanner? = null
        var onTap: (() -> Unit)? = null
        var confirmation: String? = null
        var decide: ((Boolean) -> Unit)? = null
        var failNextBanner = false
        override fun showBanner(banner: ResultBanner, onTap: () -> Unit) { if (failNextBanner) { failNextBanner = false; throw IllegalStateException("boom") }; this.banner = banner; this.onTap = onTap }
        override fun hideBanner() { banner = null }
        override fun showConfirmation(question: String, onDecision: (Boolean) -> Unit) { confirmation = question; decide = { a -> confirmation = null; onDecision(a) } }
        override fun hideConfirmation() { confirmation = null }
    }

    private class Rig(test: TestScope, messaging: String = "WhatsApp") {
        val engine = FakeEngine()
        val surface = FakeSurface()
        val host = FakeHost()
        var simpleShowsResults = false
        val mode = NormalMode(
            surface, CoroutineScope(StandardTestDispatcher(test.testScheduler) + Job()),
            turbo = { false }, messagingApp = { messaging }, resultsShownElsewhere = { simpleShowsResults }
        )
        init { mode.attach(engine, host) }
    }

    private fun TestScope.rig(messaging: String = "WhatsApp") = Rig(this, messaging).also { runCurrent() }

    @Test fun `un goal pasa por el motor y el estado Thinking bloquea el toque`() {
        runTest {
            val r = rig()
            r.mode.submit("abre la linterna"); runCurrent()
            assertEquals(listOf<EngineEvent>(EngineEvent.Goal("abre la linterna", false)), r.engine.sent)
            r.engine.flow.value = EngineState.Thinking("abre la linterna", AuraTexts.PREPARING); runCurrent()
            assertTrue(r.surface.locked)
            assertTrue(r.surface.log.contains("lock:${AuraTexts.PREPARING}"))
            r.engine.flow.value = EngineState.Acting("abre la linterna", "Tocando…"); runCurrent()
            assertEquals("msg:Tocando…", r.surface.log.last())
        }
    }

    @Test fun `Done muestra el aviso de exito y lo quita a los 4 segundos`() {
        runTest {
            val r = rig()
            r.engine.flow.value = EngineState.Thinking("g", "s"); runCurrent()
            r.engine.flow.value = EngineState.Done("Hecho", true); runCurrent()
            assertFalse(r.surface.locked)
            assertEquals(ResultBanner("Hecho", BannerKind.SUCCESS), r.host.banner)
            assertTrue(r.surface.log.contains("speak:Hecho"))
            advanceTimeBy(3_900); assertEquals(BannerKind.SUCCESS, r.host.banner?.kind)
            advanceTimeBy(200); assertNull(r.host.banner)
        }
    }

    @Test fun `con el modo Simple abierto el final no pone aviso ni burbuja, pero libera el bloqueo`() {
        runTest {
            val r = rig().also { it.simpleShowsResults = true }
            for (end in listOf(EngineState.Done("Hecho", true), EngineState.Failed("x"), EngineState.Cancelled)) {
                r.surface.log.clear()
                r.engine.flow.value = EngineState.Thinking("g", "s"); runCurrent()
                assertTrue(r.surface.locked)
                r.engine.flow.value = end; runCurrent()
                assertFalse(r.surface.locked, "$end")
                assertNull(r.host.banner, "$end")
                assertFalse(r.surface.log.contains("fab+"), "$end")
                assertFalse(r.surface.log.any { it.startsWith("speak:") }, "$end")
                assertTrue(r.surface.log.contains("sheet-"), "cierra la hoja de una aclaración")
            }
            // Las aclaraciones y confirmaciones del motor las sigue dibujando el modo Normal.
            r.engine.flow.value = EngineState.NeedsClarification("g", "¿Cuál?"); runCurrent()
            assertTrue(r.surface.log.any { it.contains("¿Cuál?") })
        }
    }

    @Test fun `Cancelled muestra Tarea cancelada neutral`() {
        runTest {
            val r = rig()
            r.engine.flow.value = EngineState.Thinking("g", "s"); runCurrent()
            r.engine.flow.value = EngineState.Cancelled; runCurrent()
            assertEquals(ResultBanner(AuraTexts.TASK_CANCELLED, BannerKind.NEUTRAL), r.host.banner)
            assertFalse(r.surface.locked)
        }
    }

    @Test fun `confirmacion se dibuja y la decision viaja como Confirm`() {
        runTest {
            val r = rig()
            r.engine.flow.value = EngineState.Thinking("g", "s"); runCurrent()
            r.engine.flow.value = EngineState.NeedsConfirmation("abc", "¿Enviar?"); runCurrent()
            assertEquals("¿Enviar?", r.host.confirmation)
            assertFalse(r.surface.locked)
            r.host.decide!!(true)
            assertEquals(listOf<EngineEvent>(EngineEvent.Confirm("abc", true)), r.engine.sent)
            r.engine.flow.value = EngineState.Thinking("g", AuraTexts.WORKING); runCurrent()
            assertNull(r.host.confirmation)
        }
    }

    @Test fun `la confirmacion se retira si el estado cambia sin decision`() {
        runTest {
            val r = rig()
            r.engine.flow.value = EngineState.NeedsConfirmation("abc", "¿Enviar?"); runCurrent()
            r.engine.flow.value = EngineState.Cancelled; runCurrent()
            assertNull(r.host.confirmation)
        }
    }

    @Test fun `aclaracion abre la hoja y la respuesta viaja como Answer`() {
        runTest {
            val r = rig()
            r.engine.flow.value = EngineState.NeedsClarification("manda mensaje", "¿A quién?"); runCurrent()
            assertTrue(r.surface.log.contains("clarify:¿A quién?"))
            r.mode.answer("a mamá"); runCurrent()
            assertEquals(listOf<EngineEvent>(EngineEvent.Answer("a mamá")), r.engine.sent)
        }
    }

    @Test fun `una respuesta sin aclaracion vigente se envia como Goal`() {
        runTest {
            val r = rig()
            r.mode.answer("abre ajustes"); runCurrent()
            assertEquals(listOf<EngineEvent>(EngineEvent.Goal("abre ajustes", false)), r.engine.sent)
        }
    }

    @Test fun `Failed con la hoja abierta lo explica en la hoja`() {
        runTest {
            val r = rig()
            r.surface.isSheetVisible = true
            r.engine.flow.value = EngineState.Failed("sin red"); runCurrent()
            assertTrue(r.surface.log.contains("notice:No pude entenderte bien: sin red"))
            assertNull(r.host.banner)
        }
    }

    @Test fun `Failed sin hoja muestra aviso de error y tocarlo reabre la revision`() {
        runTest {
            val r = rig()
            r.engine.flow.value = EngineState.Thinking("mi petición", "s"); runCurrent()
            r.engine.flow.value = EngineState.Failed("sin red"); runCurrent()
            assertEquals(ResultBanner("sin red", BannerKind.ERROR), r.host.banner)
            r.surface.reviewAnswers.add("petición corregida")
            r.host.onTap!!(); runCurrent()
            assertTrue(r.surface.log.contains("review:Revisa tu petición"))
            assertEquals(EngineEvent.Goal("petición corregida", false), r.engine.sent.last())
        }
    }

    @Test fun `cancelar la revision no envia nada y devuelve la burbuja`() {
        runTest {
            val r = rig()
            r.surface.reviewAnswers.add(null)
            r.mode.submit("x", forceReview = true); runCurrent()
            assertTrue(r.engine.sent.isEmpty())
            assertEquals("fab+", r.surface.log.last())
        }
    }

    @Test fun `Preguntar siempre abre la eleccion de app para un mensaje`() {
        runTest {
            val r = rig("Preguntar siempre")
            r.surface.reviewAnswers.add("Telegram")
            r.mode.submit("mándale a Ana que llego tarde"); runCurrent()
            assertTrue(r.surface.log.contains("review:¿Qué aplicación usamos?"))
            val goal = (r.engine.sent.single() as EngineEvent.Goal).text
            assertTrue(goal.contains("Telegram"), goal)
        }
    }

    @Test fun `cancelar desde el bloqueo envia Cancel`() {
        runTest {
            val r = rig()
            r.engine.flow.value = EngineState.Thinking("g", "s"); runCurrent()
            r.surface.lastCancel!!()
            assertEquals(listOf<EngineEvent>(EngineEvent.Cancel), r.engine.sent)
        }
    }

    @Test fun `un estado terminal anterior no se repinta al conectar`() {
        runTest {
            val engine = FakeEngine().apply { flow.value = EngineState.Done("viejo", true) }
            val host = FakeHost()
            val mode = NormalMode(FakeSurface(), CoroutineScope(StandardTestDispatcher(testScheduler) + Job()), { false }, { "WhatsApp" })
            mode.attach(engine, host); runCurrent()
            assertNull(host.banner)
        }
    }

    @Test fun `detach envia Cancel y limpia la pantalla`() {
        runTest {
            val r = rig()
            r.engine.flow.value = EngineState.Done("Hecho", true); runCurrent()
            r.engine.flow.value = EngineState.NeedsConfirmation("a", "¿?"); runCurrent()
            r.mode.detach()
            assertEquals(EngineEvent.Cancel, r.engine.sent.last())
            assertNull(r.host.banner)
            assertNull(r.host.confirmation)
            assertFalse(r.surface.locked)
        }
    }

    @Test fun `cancel con el motor en estado terminal desbloquea y avisa`() {
        runTest {
            val r = rig()
            r.engine.flow.value = EngineState.Thinking("g", "s"); runCurrent()
            r.engine.flow.value = EngineState.Done("x", true); runCurrent()
            r.surface.locked = true
            r.mode.cancel()
            assertFalse(r.surface.locked)
            assertEquals(ResultBanner(AuraTexts.TASK_CANCELLED, BannerKind.NEUTRAL), r.host.banner)
            assertEquals(EngineEvent.Cancel, r.engine.sent.last())
        }
    }

    @Test fun `Failed y Done liberan el bloqueo activo`() {
        runTest {
            val r = rig()
            r.engine.flow.value = EngineState.Thinking("g", "s"); runCurrent()
            assertTrue(r.surface.locked)
            r.engine.flow.value = EngineState.Failed("x"); runCurrent()
            assertFalse(r.surface.locked)
            r.engine.flow.value = EngineState.Thinking("g", "s"); runCurrent()
            assertTrue(r.surface.locked)
            r.engine.flow.value = EngineState.Done("ok", true); runCurrent()
            assertFalse(r.surface.locked)
        }
    }

    @Test fun `una excepcion al dibujar libera el bloqueo y el colector sigue vivo`() {
        runTest {
            val r = rig()
            r.engine.flow.value = EngineState.Thinking("g", "s"); runCurrent()
            r.host.failNextBanner = true
            r.engine.flow.value = EngineState.Done("ok", true); runCurrent()
            assertFalse(r.surface.locked)
            assertEquals("fab+", r.surface.log.last())
            r.engine.flow.value = EngineState.Thinking("g2", "s"); runCurrent()
            assertTrue(r.surface.locked)
        }
    }
}
