package com.aura.mvp.modes.simple

import android.content.Context
import com.aura.mvp.engine.contracts.AuraEngine
import com.aura.mvp.engine.contracts.EngineEvent
import com.aura.mvp.engine.contracts.EngineState
import com.aura.mvp.engine.contracts.OverlayHost
import com.aura.mvp.engine.contracts.ResultBanner
import com.aura.mvp.engine.contracts.ScreenStabilizer
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleScreenState
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.fakes.FakeScreenSigner
import com.aura.mvp.engine.fakes.FakeScreenSimplifier
import com.aura.mvp.engine.fakes.FakeSimpleScreenHost
import com.aura.mvp.engine.fakes.InMemorySimpleScreenCache
import com.aura.mvp.engine.fakes.sampleBankScreen
import com.aura.mvp.engine.fakes.sampleBankState
import com.aura.mvp.engine.fakes.sampleWhatsAppChatState
import com.aura.mvp.engine.replies.VoiceResult
import com.aura.mvp.engine.simple.DefaultSimpleScreenValidator
import com.aura.mvp.system.accessibility.ScreenState
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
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
class SimpleModeTest {

    private class FakeEngine : AuraEngine {
        val flow = MutableStateFlow<EngineState>(EngineState.Idle)
        val sent = mutableListOf<EngineEvent>()
        override val state: StateFlow<EngineState> get() = flow
        override fun send(event: EngineEvent) { sent += event }
    }

    private class FakeSurface : SimpleSurface {
        val log = mutableListOf<String>()
        var locked = false
        var lockCancel: (() -> Unit)? = null
        var voice: VoiceResult = VoiceResult.NotUnderstood
        var exited = 0
        override fun lockTouches(message: String, onCancel: () -> Unit) { locked = true; lockCancel = onCancel; log += "lock:$message" }
        override fun unlockTouches() { locked = false; log += "unlock" }
        override fun speak(text: String) { log += "say:$text" }
        override fun speakIfEnabled(text: String) { log += "sayIf:$text" }
        override fun stopSpeaking() { log += "stop" }
        override suspend fun listen(): VoiceResult { log += "listen"; return voice }
        override fun onSimpleExited() { exited++ }
        var clarificationVisible = true
        override val isClarificationVisible: Boolean get() = clarificationVisible
    }

    private class FakeHost : OverlayHost {
        override val context: Context = mockk(relaxed = true)
        var banner: ResultBanner? = null
        var confirmation: String? = null
        var labels: Pair<String, String>? = null
        var decide: ((Boolean) -> Unit)? = null
        override fun showBanner(banner: ResultBanner, onTap: () -> Unit) { this.banner = banner }
        override fun hideBanner() { banner = null }
        override fun showConfirmation(question: String, onDecision: (Boolean) -> Unit) = error("usa las etiquetas propias")
        override fun showConfirmation(question: String, confirmLabel: String, cancelLabel: String, onDecision: (Boolean) -> Unit) {
            confirmation = question; labels = confirmLabel to cancelLabel
            decide = { a -> confirmation = null; onDecision(a) }
        }
        override fun hideConfirmation() { confirmation = null }
    }

    private class FakeTapper : NodeTapper {
        val taps = mutableListOf<Pair<String, ScreenState>>()
        val retryFlags = mutableListOf<Boolean>()
        var result = true
        var gate: CompletableDeferred<Unit>? = null
        override var lastTapHadNoEffect = false
        override suspend fun tap(nodeId: String, state: ScreenState, allowRetry: Boolean): Boolean {
            taps += nodeId to state; retryFlags += allowRetry
            gate?.await()
            return result
        }
    }

    private class Rig(
        test: TestScope,
        var screen: ScreenState? = sampleBankState(),
        var level: SimplifyLevel = SimplifyLevel.CARDS,
        var turbo: Boolean = false,
        var blocked: String? = null
    ) {
        val engine = FakeEngine()
        val surface = FakeSurface()
        val host = FakeHost()
        val screenHost = FakeSimpleScreenHost()
        val simplifier = FakeScreenSimplifier()
        val cache = InMemorySimpleScreenCache()
        val tapper = FakeTapper()
        var reads = 0
        val mode = SimpleMode(
            surface = surface,
            screenHost = screenHost,
            scope = CoroutineScope(StandardTestDispatcher(test.testScheduler) + Job()),
            readScreen = { reads++; screen },
            stabilizer = object : ScreenStabilizer { override suspend fun awaitStable(quietMs: Long, timeoutMs: Long) = true },
            simplifier = simplifier,
            validator = DefaultSimpleScreenValidator(),
            cache = cache,
            signer = FakeScreenSigner(),
            tapper = tapper,
            level = { level },
            turbo = { turbo },
            messagingApp = { "WhatsApp" },
            blockedReason = { blocked },
            appLabel = { "Banco $it" }
        )
        init { mode.attach(engine, host) }
        val current get() = screenHost.current
        fun showing() = current as SimpleScreenState.Showing
        fun option(text: String) = showing().screen.options.first { it.text == text }
    }

    private fun TestScope.started(rig: Rig = Rig(this)) = rig.also { it.mode.start(); runCurrent() }

    // ── Leer y simplificar ─────────────────────────────────────────────────

    @Test fun `al entrar prepara, simplifica y muestra las tarjetas validadas`() = runTest {
        val r = started()
        assertEquals(SimpleScreenState.Preparing("Banco mx.banco.demo"), r.screenHost.shown.first())
        assertEquals(SimplifyLevel.CARDS, r.simplifier.calls.single().second)
        assertEquals(sampleBankScreen().options.map { it.text }, r.showing().screen.options.map { it.text })
        assertTrue(r.mode.isActive)
        assertEquals(1, r.cache.entries.size)
    }

    @Test fun `la segunda vez sale de la cache sin modelo ni Preparando`() = runTest {
        val r = started()
        r.mode.stop()
        r.screenHost.shown.clear()
        r.mode.start(); runCurrent()
        assertEquals(1, r.simplifier.calls.size)
        assertTrue(r.screenHost.shown.single() is SimpleScreenState.Showing)
    }

    @Test fun `bloqueado no lee ni manda nada`() = runTest {
        val r = started(Rig(this, blocked = SimpleTexts.LOCAL_ONLY))
        assertEquals(SimpleScreenState.Unavailable(SimpleTexts.LOCAL_ONLY), r.current)
        assertEquals(0, r.reads)
        assertTrue(r.simplifier.calls.isEmpty())
    }

    @Test fun `sin pantalla legible avisa`() = runTest {
        assertEquals(SimpleScreenState.Unavailable(SimpleTexts.NO_SCREEN), started(Rig(this, screen = null)).current)
        assertEquals(SimpleScreenState.Unavailable(SimpleTexts.NO_SCREEN), started(Rig(this, screen = ScreenState(activePackage = "x"))).current)
    }

    @Test fun `si el modelo falla o queda menos de 2 opciones no se dibuja`() = runTest {
        val r = Rig(this).also { it.simplifier.result = null }
        assertEquals(SimpleScreenState.Unavailable(SimpleTexts.FAILED), started(r).current)
        val few = Rig(this).also { it.simplifier.result = sampleBankScreen().copy(options = sampleBankScreen().options.take(1)) }
        assertEquals(SimpleScreenState.Unavailable(SimpleTexts.FAILED), started(few).current)
        assertTrue(few.cache.entries.isEmpty())
    }

    @Test fun `un error inesperado deja la pantalla desbloqueada y avisa`() = runTest {
        val r = Rig(this)
        val broken = SimpleMode(
            r.surface, r.screenHost, CoroutineScope(StandardTestDispatcher(testScheduler) + Job()),
            readScreen = { error("árbol roto") },
            stabilizer = object : ScreenStabilizer { override suspend fun awaitStable(quietMs: Long, timeoutMs: Long) = true },
            simplifier = r.simplifier, validator = DefaultSimpleScreenValidator(), cache = r.cache, signer = FakeScreenSigner(),
            tapper = r.tapper, level = { SimplifyLevel.CARDS }, turbo = { false }, messagingApp = { "" },
            blockedReason = { null }, appLabel = { it }
        ).also { it.attach(r.engine, r.host) }
        broken.start(); runCurrent()
        assertEquals(SimpleScreenState.Unavailable(SimpleTexts.FAILED), r.current)
        assertFalse(r.surface.locked)
    }

    @Test fun `en grado Guiado dice la pregunta`() = runTest {
        val r = started(Rig(this, level = SimplifyLevel.GUIDED))
        assertTrue(r.surface.log.contains("say:${sampleBankScreen().guidedQuestion}"))
    }

    @Test fun `en Tarjetas no habla solo`() = runTest {
        assertFalse(started().surface.log.any { it.startsWith("say:") })
    }

    // ── Tocar tarjetas ─────────────────────────────────────────────────────

    @Test fun `tarjeta normal se toca directo con bloqueo y luego se vuelve a simplificar`() = runTest {
        val r = started()
        val readsBefore = r.reads
        r.mode.onOptionChosen(r.option("Hablar con el banco")); runCurrent()
        assertNull(r.host.confirmation)
        assertEquals("n5", r.tapper.taps.single().first)
        assertEquals(sampleBankState(), r.tapper.taps.single().second)
        assertTrue(r.screenHost.shown.contains(SimpleScreenState.Working(SimpleTexts.working("Hablar con el banco"))))
        assertTrue(r.surface.log.containsAll(listOf("lock:${SimpleTexts.working("Hablar con el banco")}", "unlock")))
        assertFalse(r.surface.locked)
        assertEquals(readsBefore + 1, r.reads)
        assertTrue(r.current is SimpleScreenState.Showing)
        assertTrue(r.engine.sent.isEmpty(), "sin modelo ni motor")
    }

    @Test fun `tarjeta sensible pide confirmar y al cancelar no toca`() = runTest {
        val r = started()
        r.mode.onOptionChosen(r.option("Enviar dinero")); runCurrent()
        assertEquals(SimpleTexts.confirm("Enviar dinero"), r.host.confirmation)
        assertEquals(SimpleTexts.CONFIRM_LABEL to "Cancelar", r.host.labels)
        r.host.decide!!(false); runCurrent()
        assertTrue(r.tapper.taps.isEmpty())
        assertTrue(r.current is SimpleScreenState.Showing)
    }

    @Test fun `tarjeta sensible confirmada se toca aunque haya turbo`() = runTest {
        val r = started(Rig(this, turbo = true))
        r.mode.onOptionChosen(r.option("Enviar dinero")); runCurrent()
        r.host.decide!!(true); runCurrent()
        assertEquals("n4", r.tapper.taps.single().first)
    }

    @Test fun `ActionSandbox pide confirmar aunque el modelo no la marque sensible`() = runTest {
        val r = Rig(this)
        // «Transferir» en el nodo n4: el validador la vuelve sensible y ActionSandbox también lo pide.
        r.simplifier.result = sampleBankScreen().copy(options = sampleBankScreen().options.map { it.copy(sensitive = false, goal = null) }
            .mapIndexed { i, o -> if (i == 1) o.copy(text = "Opción dos") else o })
        started(r)
        r.mode.onOptionChosen(r.option("Opción dos")); runCurrent()
        assertTrue(r.host.confirmation != null)
    }

    @Test fun `accion final pide confirmar sin turbo y no con turbo`() = runTest {
        val chat = sampleWhatsAppChatState()
        fun rigWith(turbo: Boolean) = Rig(this, screen = chat, turbo = turbo).also {
            it.simplifier.result = sampleBankScreen().copy(
                title = "Laura", data = emptyList(),
                options = listOf(
                    SimpleOption("Llamar a Laura", nodeId = "n2"),
                    SimpleOption("Videollamada", nodeId = "n3"),
                    SimpleOption("Volver", nodeId = "n0")
                )
            )
        }
        val noTurbo = started(rigWith(false))
        noTurbo.mode.onOptionChosen(noTurbo.option("Llamar a Laura")); runCurrent()
        assertTrue(noTurbo.host.confirmation != null, "llamar es acción final")
        val withTurbo = started(rigWith(true))
        withTurbo.mode.onOptionChosen(withTurbo.option("Llamar a Laura")); runCurrent()
        assertNull(withTurbo.host.confirmation)
        assertEquals("n2", withTurbo.tapper.taps.single().first)
    }

    @Test fun `si el toque falla avisa y vuelve a simplificar`() = runTest {
        val r = started()
        r.tapper.result = false
        r.mode.onOptionChosen(r.option("Hablar con el banco")); runCurrent()
        assertEquals(SimpleTexts.tapFailed("Hablar con el banco"), r.host.banner?.text)
        assertNull(r.host.banner?.errorHint)
        assertTrue(r.current is SimpleScreenState.Showing)
        advanceTimeBy(9_000); runCurrent()
        assertNull(r.host.banner, "el aviso se quita solo")
    }

    @Test fun `entre pasos nunca se quita la ventana ni se ve la app`() = runTest {
        val r = started()
        r.mode.onOptionChosen(r.option("Hablar con el banco")); runCurrent()
        assertEquals(0, r.screenHost.hides, "no hay hideSimpleScreen entre pasos")
        assertTrue(r.screenHost.shown.any { it is SimpleScreenState.Working })
        assertTrue(r.current is SimpleScreenState.Showing)
        r.mode.stop()
        assertEquals(1, r.screenHost.hides, "solo al salir del modo")
    }

    @Test fun `una tarjeta sensible o con confirmacion no permite reintento y una inocua si`() = runTest {
        val r = started()
        r.mode.onOptionChosen(r.option("Hablar con el banco")); runCurrent()
        assertEquals(listOf(true), r.tapper.retryFlags)
        val r2 = Rig(this, screen = sampleWhatsAppChatState()).also {
            it.simplifier.result = sampleBankScreen().copy(
                title = "Laura", data = emptyList(),
                options = listOf(SimpleOption("Llamar a Laura", nodeId = "n2"), SimpleOption("Videollamada", nodeId = "n3"), SimpleOption("Volver", nodeId = "n0"))
            )
        }
        started(r2)
        r2.mode.onOptionChosen(r2.option("Llamar a Laura")); runCurrent()
        r2.host.decide?.invoke(true); runCurrent()
        assertEquals(listOf(false), r2.tapper.retryFlags, "llamar es acción final")
    }

    @Test fun `si tras tocar la app pasa a banco la cubierta se cambia por el aviso`() = runTest {
        val r = started()
        r.tapper.gate = CompletableDeferred()
        r.mode.onOptionChosen(r.option("Hablar con el banco")); runCurrent()
        assertTrue(r.current is SimpleScreenState.Working)
        r.blocked = SimpleTexts.SUSPENDED
        r.tapper.gate!!.complete(Unit); runCurrent()
        assertTrue(r.current is SimpleScreenState.Unavailable, "no se queda la vista Trabajando")
    }

    @Test fun `si el toque no cambio nada avisa que no funciono en vez de repetir sin decir`() = runTest {
        val r = started()
        r.tapper.result = false
        r.tapper.lastTapHadNoEffect = true
        r.mode.onOptionChosen(r.option("Hablar con el banco")); runCurrent()
        assertEquals(SimpleTexts.NO_EFFECT, r.host.banner?.text)
    }

    @Test fun `doble toque solo toca una vez`() = runTest {
        val r = started()
        r.tapper.gate = CompletableDeferred()
        val option = r.option("Hablar con el banco")
        r.mode.onOptionChosen(option); runCurrent()
        r.mode.onOptionChosen(option); runCurrent()
        r.mode.onVoice(); runCurrent()
        r.tapper.gate!!.complete(Unit); runCurrent()
        assertEquals(1, r.tapper.taps.size)
        assertFalse(r.surface.log.contains("listen"))
    }

    @Test fun `mientras confirma, otro toque se ignora`() = runTest {
        val r = started()
        r.mode.onOptionChosen(r.option("Enviar dinero")); runCurrent()
        r.mode.onOptionChosen(r.option("Hablar con el banco")); runCurrent()
        assertEquals(SimpleTexts.confirm("Enviar dinero"), r.host.confirmation)
        r.host.decide!!(false); runCurrent()
        r.mode.onOptionChosen(r.option("Hablar con el banco")); runCurrent()
        assertEquals("n5", r.tapper.taps.single().first)
    }

    @Test fun `Cancelar del bloqueo detiene la espera y vuelve a simplificar`() = runTest {
        val r = started()
        r.tapper.gate = CompletableDeferred()
        r.mode.onOptionChosen(r.option("Hablar con el banco")); runCurrent()
        assertTrue(r.surface.locked)
        r.surface.lockCancel!!(); runCurrent()
        assertFalse(r.surface.locked)
        assertTrue(r.current is SimpleScreenState.Showing)
        r.mode.onOptionChosen(r.option("Hablar con el banco")); runCurrent()
        assertEquals(2, r.tapper.taps.size, "ya no está ocupado")
    }

    // ── Objetivos de varios pasos (motor) ──────────────────────────────────

    private fun TestScope.goalRig() = Rig(this).also {
        it.simplifier.result = sampleBankScreen().copy(options = sampleBankScreen().options + SimpleOption("Ver mis tarjetas", goal = "ver mis tarjetas"))
        started(it)
    }

    @Test fun `tarjeta solo con objetivo va al motor y al terminar se vuelve a simplificar`() = runTest {
        val r = goalRig()
        val readsBefore = r.reads
        r.mode.onOptionChosen(r.option("Ver mis tarjetas")); runCurrent()
        assertEquals(listOf<EngineEvent>(EngineEvent.Goal("ver mis tarjetas", false)), r.engine.sent)
        assertEquals(SimpleScreenState.Working(SimpleTexts.working("Ver mis tarjetas")), r.screenHost.shown.last())
        r.engine.flow.value = EngineState.Thinking("ver mis tarjetas", "…"); runCurrent()
        r.engine.flow.value = EngineState.NeedsClarification("ver mis tarjetas", "¿Cuál?"); runCurrent()
        advanceTimeBy(60_000); runCurrent()
        assertEquals(readsBefore, r.reads, "espera mientras la persona aclara")
        r.engine.flow.value = EngineState.Done("Listo", true); runCurrent()
        advanceTimeBy(SimpleMode.RESUME_DELAY_MS - 1); runCurrent()
        assertEquals(readsBefore, r.reads, "deja leer el aviso del modo Normal")
        advanceTimeBy(2); runCurrent()
        assertEquals(readsBefore + 1, r.reads)
        assertTrue(r.current is SimpleScreenState.Showing)
    }

    @Test fun `si nunca se ve al motor trabajar, vuelve tras el tope`() = runTest {
        val r = goalRig()
        val readsBefore = r.reads
        r.mode.onOptionChosen(r.option("Ver mis tarjetas")); runCurrent()
        advanceTimeBy(SimpleMode.ENGINE_START_TIMEOUT_MS + SimpleMode.RESUME_DELAY_MS + 1); runCurrent()
        assertEquals(readsBefore + 1, r.reads)
    }

    // ── Ligero: la espera es la barra ─────────────────────────────────────────

    @Test fun `en Ligero preparando y no se pudo llevan el grado para ser la barra`() = runTest {
        val r = started(Rig(this, level = SimplifyLevel.LIGHT))
        val preparing = r.screenHost.shown.first() as SimpleScreenState.Preparing
        assertEquals(SimplifyLevel.LIGHT, preparing.level)
        assertEquals(SimpleWindowKind.BOTTOM_BAR, SimplePresentation.windowKind(preparing))
        val failed = started(Rig(this, level = SimplifyLevel.LIGHT, screen = null)).current as SimpleScreenState.Unavailable
        assertEquals(SimpleWindowKind.BOTTOM_BAR, SimplePresentation.windowKind(failed))
        val blocked = started(Rig(this, level = SimplifyLevel.LIGHT, blocked = SimpleTexts.OFFLINE)).current as SimpleScreenState.Unavailable
        assertEquals(SimplifyLevel.LIGHT, blocked.level)
    }

    @Test fun `en Tarjetas preparando sigue siendo pantalla completa`() = runTest {
        val preparing = started().screenHost.shown.first() as SimpleScreenState.Preparing
        assertEquals(SimpleWindowKind.FULL_SCREEN, SimplePresentation.windowKind(preparing))
    }

    @Test fun `en Ligero con una barra a la vista se mantiene mientras se prepara la nueva`() = runTest {
        val r = started(Rig(this, level = SimplifyLevel.LIGHT))
        val bar = r.showing().screen
        r.cache.entries.clear()
        r.screenHost.shown.clear()
        r.mode.start(); runCurrent()
        val preparing = r.screenHost.shown.first() as SimpleScreenState.Preparing
        assertEquals(bar, preparing.previous)
        assertEquals(SimpleWindowKind.BOTTOM_BAR, SimplePresentation.windowKind(preparing))
    }

    @Test fun `tras tocar una opcion la barra ya se quito y se prepara sin barra previa`() = runTest {
        val r = started(Rig(this, level = SimplifyLevel.LIGHT))
        val option = r.option("Hablar con el banco")
        r.cache.entries.clear()
        r.screenHost.shown.clear()
        r.mode.onOptionChosen(option); runCurrent()
        val preparing = r.screenHost.shown.filterIsInstance<SimpleScreenState.Preparing>().single()
        assertNull(preparing.previous)
    }

    @Test fun `en Ligero el aviso Eso no funciono sale tras un toque sin efecto`() = runTest {
        val r = started(Rig(this, level = SimplifyLevel.LIGHT))
        r.tapper.result = false
        r.tapper.lastTapHadNoEffect = true
        r.mode.onOptionChosen(r.option("Hablar con el banco")); runCurrent()
        assertEquals(SimpleTexts.NO_EFFECT, r.host.banner?.text)
        assertTrue(r.current is SimpleScreenState.Showing)
    }

    // ── Opciones que piden escribir ────────────────────────────────────────

    private fun TestScope.messageRig(level: SimplifyLevel = SimplifyLevel.CARDS) = Rig(this, level = level).also {
        it.simplifier.result = sampleBankScreen().copy(
            options = sampleBankScreen().options + SimpleOption("Escribirle a Ana", goal = "mandarle un mensaje a Ana")
        )
        started(it)
    }

    @Test fun `una opcion de escribir va al motor como objetivo con la app de mensajeria, sin tocar nada`() = runTest {
        val r = messageRig()
        r.mode.onOptionChosen(r.option("Escribirle a Ana")); runCurrent()
        val goal = (r.engine.sent.single() as EngineEvent.Goal).text
        assertTrue(goal.startsWith("mandarle un mensaje a Ana"), goal)
        assertTrue(goal.contains("WhatsApp"), goal)
        assertTrue(r.tapper.taps.isEmpty())
    }

    @Test fun `si el motor pregunta que mensaje, la cubierta se quita para ver la pregunta y vuelve despues`() = runTest {
        val r = messageRig()
        val readsBefore = r.reads
        r.mode.onOptionChosen(r.option("Escribirle a Ana")); runCurrent()
        r.engine.flow.value = EngineState.Thinking("g", "…"); runCurrent()
        val hidesBefore = r.screenHost.hides
        r.engine.flow.value = EngineState.NeedsClarification("g", "¿Qué mensaje quieres mandar?"); runCurrent()
        assertEquals(hidesBefore + 1, r.screenHost.hides)
        assertFalse(r.screenHost.visible, "la pregunta queda a la vista")
        r.engine.flow.value = EngineState.Thinking("g", "…"); runCurrent()
        assertEquals(SimpleScreenState.Working(SimpleTexts.working("Escribirle a Ana"), cover = true), r.current, "la cubierta vuelve")
        r.engine.flow.value = EngineState.Done("Listo", true); runCurrent()
        advanceTimeBy(SimpleMode.RESUME_DELAY_MS + 1); runCurrent()
        assertEquals(readsBefore + 1, r.reads)
        assertTrue(r.current is SimpleScreenState.Showing)
    }

    @Test fun `si cancelan la pregunta no se vuelve a poner la cubierta`() = runTest {
        val r = messageRig()
        r.mode.onOptionChosen(r.option("Escribirle a Ana")); runCurrent()
        r.engine.flow.value = EngineState.Thinking("g", "…"); runCurrent()
        r.engine.flow.value = EngineState.NeedsClarification("g", "¿Qué mensaje quieres mandar?"); runCurrent()
        r.engine.flow.value = EngineState.Cancelled; runCurrent()
        assertEquals(SimpleScreenState.Working(SimpleTexts.working("Escribirle a Ana"), cover = true), r.screenHost.shown.filterIsInstance<SimpleScreenState.Working>().last(),
            "la cubierta vuelve aunque termine sin pasar por Thinking")
        advanceTimeBy(SimpleMode.RESUME_DELAY_MS + 1); runCurrent()
        assertTrue(r.current is SimpleScreenState.Showing)
    }

    @Test fun `si la hoja de aclaracion se cierra sin que el motor avise, Simple cancela y sigue`() = runTest {
        val r = messageRig()
        val readsBefore = r.reads
        r.mode.onOptionChosen(r.option("Escribirle a Ana")); runCurrent()
        r.engine.flow.value = EngineState.Thinking("g", "…"); runCurrent()
        r.engine.flow.value = EngineState.NeedsClarification("g", "¿Qué mensaje quieres mandar?"); runCurrent()
        r.surface.clarificationVisible = false
        advanceTimeBy(SimpleMode.CLARIFICATION_GRACE_MS + SimpleMode.CLARIFICATION_POLL_MS * 2); runCurrent()
        assertTrue(r.engine.sent.contains(EngineEvent.Cancel))
        advanceTimeBy(SimpleMode.RESUME_DELAY_MS + 1); runCurrent()
        assertEquals(readsBefore + 1, r.reads)
        assertTrue(r.current is SimpleScreenState.Showing)
    }

    @Test fun `si nadie contesta la aclaracion hay un tope`() = runTest {
        val r = messageRig()
        val readsBefore = r.reads
        r.mode.onOptionChosen(r.option("Escribirle a Ana")); runCurrent()
        r.engine.flow.value = EngineState.Thinking("g", "…"); runCurrent()
        r.engine.flow.value = EngineState.NeedsClarification("g", "¿?"); runCurrent()
        advanceTimeBy(SimpleMode.CLARIFICATION_TIMEOUT_MS + 1_000); runCurrent()
        assertTrue(r.engine.sent.contains(EngineEvent.Cancel))
        advanceTimeBy(SimpleMode.RESUME_DELAY_MS + 1); runCurrent()
        assertEquals(readsBefore + 1, r.reads)
    }

    @Test fun `en Ligero el motivo de seguridad sigue a pantalla completa y los demas fallos en barra`() = runTest {
        val bank = started(Rig(this, level = SimplifyLevel.LIGHT, blocked = SimpleTexts.SUSPENDED)).current as SimpleScreenState.Unavailable
        assertEquals(SimpleWindowKind.FULL_SCREEN, SimplePresentation.windowKind(bank))
        val offline = started(Rig(this, level = SimplifyLevel.LIGHT, blocked = SimpleTexts.OFFLINE)).current as SimpleScreenState.Unavailable
        assertEquals(SimpleWindowKind.BOTTOM_BAR, SimplePresentation.windowKind(offline))
    }

    // ── Voz ────────────────────────────────────────────────────────────────

    @Test fun `la voz que coincide con una tarjeta la elige sin modelo`() = runTest {
        val r = started()
        r.surface.voice = VoiceResult.Heard("quiero hablar con el banco")
        r.mode.onVoice(); runCurrent()
        assertEquals("n5", r.tapper.taps.single().first)
        assertTrue(r.engine.sent.isEmpty())
    }

    @Test fun `la voz sensible tambien pide confirmar`() = runTest {
        val r = started()
        r.surface.voice = VoiceResult.Heard("la dos")
        r.mode.onVoice(); runCurrent()
        assertEquals(SimpleTexts.confirm("Enviar dinero"), r.host.confirmation)
        assertTrue(r.tapper.taps.isEmpty())
    }

    @Test fun `la voz que no coincide va al motor`() = runTest {
        val r = started()
        r.surface.voice = VoiceResult.Heard("mándale a Laura que ya llegué")
        r.mode.onVoice(); runCurrent()
        val goal = r.engine.sent.single() as EngineEvent.Goal
        assertTrue(goal.text.startsWith("mándale a Laura que ya llegué"))
        assertTrue(goal.text.contains("WhatsApp"), "usa la app de mensajería preferida como el modo Normal")
    }

    @Test fun `escuchando muestra el aviso y si no entiende lo dice`() = runTest {
        val r = started()
        r.surface.voice = VoiceResult.NotUnderstood
        r.mode.onVoice(); runCurrent()
        assertEquals(SimpleTexts.NOT_UNDERSTOOD, r.host.banner?.text)
        r.surface.voice = VoiceResult.MicUnavailable
        r.mode.onVoice(); runCurrent()
        assertEquals(SimpleTexts.MIC_UNAVAILABLE, r.host.banner?.text)
    }

    @Test fun `desde «no se pudo» la voz va al motor`() = runTest {
        val r = Rig(this).also { it.simplifier.result = null }
        started(r)
        r.surface.voice = VoiceResult.Heard("Hablar con el banco")
        r.mode.onVoice(); runCurrent()
        assertTrue(r.engine.sent.single() is EngineEvent.Goal)
    }

    // ── Salir ──────────────────────────────────────────────────────────────

    @Test fun `Ver la app como es oculta todo y devuelve la burbuja`() = runTest {
        val r = started()
        r.screenHost.callbacks!!.onExit(); runCurrent()
        assertFalse(r.mode.isActive)
        assertFalse(r.screenHost.visible)
        assertEquals(1, r.surface.exited)
        r.mode.onOptionChosen(sampleBankScreen().options[2]); runCurrent()
        assertTrue(r.tapper.taps.isEmpty())
    }

    @Test fun `salir mientras confirma quita la confirmacion`() = runTest {
        val r = started()
        r.mode.onOptionChosen(r.option("Enviar dinero")); runCurrent()
        r.mode.stop(); runCurrent()
        assertNull(r.host.confirmation)
        assertTrue(r.tapper.taps.isEmpty())
    }

    @Test fun `salir mientras prepara no dibuja despues`() = runTest {
        val r = Rig(this)
        r.mode.start()
        r.mode.stop()
        runCurrent()
        assertFalse(r.screenHost.visible)
        assertTrue(r.screenHost.shown.isEmpty())
    }

    @Test fun `detach sale del modo y start sin motor no hace nada`() = runTest {
        val r = started()
        r.mode.detach()
        assertFalse(r.mode.isActive)
        r.mode.start(); runCurrent()
        assertFalse(r.mode.isActive)
    }
}
