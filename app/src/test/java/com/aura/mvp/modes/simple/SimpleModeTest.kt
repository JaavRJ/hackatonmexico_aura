package com.aura.mvp.modes.simple

import android.content.Context
import com.aura.mvp.engine.contracts.AuraEngine
import com.aura.mvp.engine.contracts.EngineEvent
import com.aura.mvp.engine.contracts.EngineState
import com.aura.mvp.engine.contracts.OverlayHost
import com.aura.mvp.engine.contracts.ResultBanner
import com.aura.mvp.engine.contracts.ScreenStabilizer
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleResult
import com.aura.mvp.engine.contracts.SimpleScreenState
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.fakes.FakeScreenSigner
import com.aura.mvp.engine.fakes.FakeScreenSimplifier
import com.aura.mvp.engine.fakes.FakeSimpleScreenHost
import com.aura.mvp.engine.fakes.FakeTaskResultReader
import com.aura.mvp.engine.fakes.InMemorySimpleScreenCache
import com.aura.mvp.engine.fakes.sampleBankScreen
import com.aura.mvp.engine.fakes.sampleBankState
import com.aura.mvp.engine.replies.VoiceResult
import com.aura.mvp.engine.simple.DefaultSimpleScreenValidator
import com.aura.mvp.system.accessibility.ScreenState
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
class SimpleModeTest {

    private class FakeEngine : AuraEngine {
        val flow = MutableStateFlow<EngineState>(EngineState.Idle)
        val sent = mutableListOf<EngineEvent>()
        var onSend: (EngineEvent) -> Unit = {}
        override val state: StateFlow<EngineState> get() = flow
        override fun send(event: EngineEvent) { sent += event; onSend(event) }
        val goals get() = sent.filterIsInstance<EngineEvent.Goal>().map { it.text }
    }

    private class FakeSurface : SimpleSurface {
        val log = mutableListOf<String>()
        var voice: VoiceResult = VoiceResult.NotUnderstood
        var help: String? = "Laura"
        var calls = 0
        var exited = 0
        override fun speak(text: String) { log += "say:$text" }
        override fun speakIfEnabled(text: String) { log += "sayIf:$text" }
        override fun stopSpeaking() { log += "stop" }
        override suspend fun listen(): VoiceResult { log += "listen"; return voice }
        override fun helpName(): String? = help
        override fun callHelp() { calls++ }
        override fun onSimpleExited() { exited++ }
    }

    private class FakeHost : OverlayHost {
        override val context: Context = mockk(relaxed = true)
        var banner: ResultBanner? = null
        override fun showBanner(banner: ResultBanner, onTap: () -> Unit) { this.banner = banner }
        override fun hideBanner() { banner = null }
        override fun showConfirmation(question: String, onDecision: (Boolean) -> Unit) = error("el modo Simple confirma en su ventana")
        override fun showConfirmation(question: String, confirmLabel: String, cancelLabel: String, onDecision: (Boolean) -> Unit) =
            error("el modo Simple confirma en su ventana")
        override fun hideConfirmation() = Unit
    }

    private class Rig(
        test: TestScope,
        var screen: ScreenState? = sampleBankState(),
        var level: SimplifyLevel = SimplifyLevel.CARDS,
        var blocked: String? = null,
        readError: Boolean = false,
        var protectedApp: Boolean = false
    ) {
        val engine = FakeEngine()
        val surface = FakeSurface()
        val host = FakeHost()
        val screenHost = FakeSimpleScreenHost()
        val simplifier = FakeScreenSimplifier()
        val cache = InMemorySimpleScreenCache()
        val reader = FakeTaskResultReader()
        var reads = 0
        val mode = SimpleMode(
            surface = surface,
            screenHost = screenHost,
            scope = CoroutineScope(StandardTestDispatcher(test.testScheduler) + Job()),
            readScreen = { if (readError) error("árbol roto"); reads++; screen },
            stabilizer = object : ScreenStabilizer { override suspend fun awaitStable(quietMs: Long, timeoutMs: Long) = true },
            simplifier = simplifier,
            validator = DefaultSimpleScreenValidator(),
            cache = cache,
            signer = FakeScreenSigner(),
            resultReader = reader,
            level = { level },
            turbo = { false },
            messagingApp = { "WhatsApp" },
            blockedReason = { blocked },
            appLabel = { "Banco Demo" },
            readOnly = { protectedApp }
        )
        init { mode.attach(engine, host) }
        val current get() = screenHost.current
        fun showing() = current as SimpleScreenState.Showing
        fun option(text: String) = showing().screen.options.first { it.text == text }
        fun engineRuns() { engine.flow.value = EngineState.Thinking("x", "…") }
    }

    private fun TestScope.started(rig: Rig = Rig(this)) = rig.also { it.mode.start(); runCurrent() }

    private val talk = "Hablar con el banco"
    private val send = "Enviar dinero"

    // ── Leer y simplificar ─────────────────────────────────────────────────

    @Test fun `al entrar prepara, simplifica y muestra las tarjetas con la de ayuda`() = runTest {
        val r = started()
        assertEquals(SimpleScreenState.Preparing(SimpleTexts.BADGE), r.screenHost.shown.first(), "aviso inmediato, antes de esperar la pantalla")
        assertEquals(SimpleScreenState.Preparing("Banco Demo"), r.screenHost.shown[1])
        assertEquals(SimplifyLevel.CARDS, r.simplifier.calls.single().second)
        assertEquals(sampleBankScreen().options.map { it.text }, r.showing().screen.options.map { it.text })
        assertEquals("Laura", r.showing().helpName)
        assertNull(r.showing().confirming)
        assertTrue(r.mode.isActive)
        assertEquals(1, r.cache.entries.size)
        assertTrue(r.surface.log.contains("sayIf:${SimpleTexts.WHAT_TO_DO}"), "dice el saludo si hay resultados hablados")
    }

    @Test fun `sin familiar guardado no hay tarjeta de ayuda`() = runTest {
        val r = Rig(this).also { it.surface.help = null }
        started(r)
        assertNull(r.showing().helpName)
        r.mode.onHelp(); runCurrent()
        assertEquals(0, r.surface.calls)
        assertTrue(r.mode.isActive)
    }

    @Test fun `la segunda vez sale de la cache sin modelo, solo con el aviso inmediato`() = runTest {
        val r = started()
        r.mode.stop()
        r.screenHost.shown.clear()
        r.mode.start(); runCurrent()
        assertEquals(1, r.simplifier.calls.size)
        assertEquals(SimpleScreenState.Preparing(SimpleTexts.BADGE), r.screenHost.shown.first())
        assertEquals(2, r.screenHost.shown.size)
        assertTrue(r.screenHost.shown.last() is SimpleScreenState.Showing)
    }

    @Test fun `bloqueado no lee ni manda nada`() = runTest {
        val r = started(Rig(this, blocked = SimpleTexts.LOCAL_ONLY))
        assertEquals(SimpleScreenState.Unavailable(SimpleTexts.LOCAL_ONLY, "Laura"), r.current)
        assertEquals(0, r.reads)
        assertTrue(r.simplifier.calls.isEmpty())
    }

    @Test fun `sin pantalla legible avisa`() = runTest {
        assertEquals(SimpleScreenState.Unavailable(SimpleTexts.NO_SCREEN, "Laura"), started(Rig(this, screen = null)).current)
        assertEquals(
            SimpleScreenState.Unavailable(SimpleTexts.NO_SCREEN, "Laura"),
            started(Rig(this, screen = ScreenState(activePackage = "x"))).current
        )
    }

    @Test fun `si el modelo falla o quedan menos de 3 opciones no se dibuja`() = runTest {
        val r = Rig(this).also { it.simplifier.result = null }
        assertEquals(SimpleScreenState.Unavailable(SimpleTexts.FAILED, "Laura"), started(r).current)
        val few = Rig(this).also { it.simplifier.result = sampleBankScreen().copy(options = sampleBankScreen().options.take(2)) }
        assertEquals(SimpleScreenState.Unavailable(SimpleTexts.FAILED, "Laura"), started(few).current)
        assertTrue(few.cache.entries.isEmpty())
    }

    @Test fun `un error inesperado avisa y no deja el modo ocupado`() = runTest {
        val r = started(Rig(this, readError = true))
        assertEquals(SimpleScreenState.Unavailable(SimpleTexts.FAILED, "Laura"), r.current)
        r.surface.voice = VoiceResult.NotUnderstood
        r.mode.onVoice(); runCurrent()
        assertTrue(r.surface.log.contains("listen"), "sigue respondiendo")
    }

    @Test fun `en Guiado dice la pregunta siempre`() = runTest {
        val r = started(Rig(this, level = SimplifyLevel.GUIDED))
        assertTrue(r.surface.log.contains("say:${sampleBankScreen().guidedQuestion}"))
    }

    @Test fun `en Ligero no habla al mostrar los atajos`() = runTest {
        val r = started(Rig(this, level = SimplifyLevel.LIGHT))
        assertFalse(r.surface.log.any { it.startsWith("say") })
    }

    // ── Tocar una tarjeta = tarea completa ─────────────────────────────────

    @Test fun `tarjeta normal manda la tarea al motor y al terminar muestra la respuesta en grande`() = runTest {
        val r = started()
        val readsBefore = r.reads
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        assertEquals(listOf("Hablar con el banco (empieza por «Ayuda»)"), r.engine.goals)
        assertEquals(SimpleScreenState.Working(SimpleTexts.working(talk)), r.current, "la ventana se oculta; el modo Normal dibuja el progreso")
        r.engineRuns(); runCurrent()
        r.engine.flow.value = EngineState.Done("Listo", true); runCurrent()
        assertTrue(r.screenHost.shown.contains(SimpleScreenState.Preparing("Mi Banco", SimpleTexts.READING_RESULT)))
        assertEquals(talk, r.reader.calls.single().first, "al lector va la tarea, sin la pista del botón")
        assertEquals(listOf<String?>("Listo"), r.reader.done, "y lo que el motor dice que hizo (tras una aclaración la tarjeta no lo dice todo)")
        assertEquals(readsBefore + 1, r.reads)
        val result = r.current as SimpleScreenState.Result
        assertEquals("Mi Banco", result.title)
        assertTrue(result.success)
        assertEquals(r.reader.result, result.result)
        assertTrue(r.surface.log.contains("sayIf:Tienes en tu cuenta: $4,820. Tienes $4,820 en tu cuenta."))
    }

    @Test fun `Regresar vuelve a las tarjetas sin leer otra vez y sin los datos viejos`() = runTest {
        val r = started()
        assertEquals(1, r.showing().screen.data.size)
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        r.engineRuns(); runCurrent()
        r.engine.flow.value = EngineState.Done("Listo", true); runCurrent()
        val reads = r.reads
        r.mode.onBack(); runCurrent()
        assertTrue(r.showing().screen.data.isEmpty(), "el saldo pudo cambiar")
        assertEquals(sampleBankScreen().options.size, r.showing().screen.options.size)
        assertEquals(reads, r.reads)
        assertEquals(1, r.simplifier.calls.size)
    }

    @Test fun `sin lector, el resumen del motor solo si sus cifras estan en la pantalla`() = runTest {
        val r = started().also { it.reader.result = null }
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        r.engineRuns(); runCurrent()
        r.engine.flow.value = EngineState.Done("Tu saldo es $4,820.", true); runCurrent()
        assertEquals(SimpleResult("Tu saldo es $4,820."), (r.current as SimpleScreenState.Result).result)

        r.mode.onBack(); runCurrent()
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        r.engineRuns(); runCurrent()
        r.engine.flow.value = EngineState.Done("Tu saldo es $9,999.", true); runCurrent()
        assertEquals(SimpleResult(SimpleTexts.DONE), (r.current as SimpleScreenState.Result).result, "no repite una cifra inventada")
    }

    @Test fun `si se perdio internet no se lee el resultado`() = runTest {
        val r = started()
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        r.engineRuns(); runCurrent()
        r.blocked = SimpleTexts.OFFLINE
        r.engine.flow.value = EngineState.Done("Listo", true); runCurrent()
        assertTrue(r.reader.calls.isEmpty())
        assertEquals(SimpleResult(SimpleTexts.DONE), (r.current as SimpleScreenState.Result).result)
    }

    @Test fun `si falla se dice por que con Regresar`() = runTest {
        val r = started()
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        r.engineRuns(); runCurrent()
        r.engine.flow.value = EngineState.Failed("Sin conexión."); runCurrent()
        assertEquals(SimpleScreenState.Result("Mi Banco", null, SimpleResult("Sin conexión."), success = false), r.current)
        assertTrue(r.reader.calls.isEmpty())

        r.mode.onBack(); runCurrent()
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        r.engineRuns(); runCurrent()
        r.engine.flow.value = EngineState.Done("No pude", false); runCurrent()
        assertEquals(SimpleResult(SimpleTexts.TASK_FAILED), (r.current as SimpleScreenState.Result).result)
    }

    @Test fun `cancelado vuelve a las tarjetas sin leer`() = runTest {
        val r = started()
        val reads = r.reads
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        r.engineRuns(); runCurrent()
        r.engine.flow.value = EngineState.Cancelled; runCurrent()
        assertTrue(r.current is SimpleScreenState.Showing)
        assertEquals(reads, r.reads)
    }

    @Test fun `espera mientras la persona contesta una aclaracion y vuelve si cierra la hoja`() = runTest {
        val r = started()
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        r.engine.flow.value = EngineState.NeedsClarification("x", "¿Cuál?"); runCurrent()
        advanceTimeBy(60_000); runCurrent()
        assertTrue(r.current is SimpleScreenState.Working, "el modo Normal pregunta en su hoja")
        r.mode.onClarificationClosed(); runCurrent()
        assertTrue(r.current is SimpleScreenState.Showing)
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        assertEquals(2, r.engine.goals.size, "ya no está ocupado")
    }

    @Test fun `una aclaracion vieja del motor no cuenta como arranque`() = runTest {
        val r = Rig(this)
        r.engine.flow.value = EngineState.NeedsClarification("vieja", "¿?")
        started(r)
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        advanceTimeBy(SimpleMode.ENGINE_START_TIMEOUT_MS + 1); runCurrent()
        assertEquals(SimpleResult(SimpleTexts.TASK_FAILED), (r.current as SimpleScreenState.Result).result)
    }

    @Test fun `si el motor termina tan rapido que no se le ve trabajar, igual se muestra el resultado`() = runTest {
        val r = started()
        r.engine.onSend = { if (it is EngineEvent.Goal) r.engine.flow.value = EngineState.Done("Listo", true) }
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        advanceTimeBy(SimpleMode.ENGINE_START_TIMEOUT_MS + 1); runCurrent()
        assertTrue((r.current as SimpleScreenState.Result).success)
    }

    @Test fun `doble toque solo manda una tarea`() = runTest {
        val r = started()
        val option = r.option(talk)
        r.mode.onOptionChosen(option); runCurrent()
        r.mode.onOptionChosen(option); runCurrent()
        r.mode.onVoice(); runCurrent()
        r.mode.onBack(); runCurrent()
        assertEquals(1, r.engine.goals.size)
        assertFalse(r.surface.log.contains("listen"))
        assertTrue(r.current is SimpleScreenState.Working)
    }

    // ── Confirmación de tarjetas sensibles ────────────────────────────────

    @Test fun `tarjeta sensible pide confirmar en la ventana y al cancelar no hace nada`() = runTest {
        val r = started()
        r.mode.onOptionChosen(r.option(send)); runCurrent()
        assertEquals(send, r.showing().confirming?.text)
        assertTrue(r.engine.sent.isEmpty())
        assertTrue(r.surface.log.contains("sayIf:${SimplePresentation.confirmationText(r.option(send))}"))
        r.mode.onConfirm(false); runCurrent()
        assertNull(r.showing().confirming)
        assertTrue(r.engine.sent.isEmpty())
    }

    @Test fun `tarjeta sensible confirmada manda la tarea`() = runTest {
        val r = started()
        r.mode.onOptionChosen(r.option(send)); runCurrent()
        r.mode.onConfirm(true); runCurrent()
        assertEquals(listOf("transferir dinero (empieza por «Transferir»)"), r.engine.goals)
    }

    @Test fun `mientras confirma, otras tarjetas y la voz se ignoran`() = runTest {
        val r = started()
        r.mode.onOptionChosen(r.option(send)); runCurrent()
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        r.mode.onVoice(); runCurrent()
        assertEquals(send, r.showing().confirming?.text)
        assertTrue(r.engine.sent.isEmpty())
        assertFalse(r.surface.log.contains("listen"))
    }

    @Test fun `una confirmacion sin tarjeta pendiente no hace nada`() = runTest {
        val r = started()
        r.mode.onConfirm(true); runCurrent()
        assertTrue(r.engine.sent.isEmpty())
    }

    // ── Voz ────────────────────────────────────────────────────────────────

    @Test fun `la voz que coincide con una tarjeta hace su tarea`() = runTest {
        val r = started()
        r.surface.voice = VoiceResult.Heard("quiero hablar con el banco")
        r.mode.onVoice(); runCurrent()
        assertEquals(listOf("Hablar con el banco (empieza por «Ayuda»)"), r.engine.goals)
    }

    @Test fun `la voz sensible tambien pide confirmar`() = runTest {
        val r = started()
        r.surface.voice = VoiceResult.Heard("la dos")
        r.mode.onVoice(); runCurrent()
        assertEquals(send, r.showing().confirming?.text)
        assertTrue(r.engine.sent.isEmpty())
    }

    @Test fun `la voz que no coincide va al motor tal cual`() = runTest {
        val r = started()
        r.surface.voice = VoiceResult.Heard("mándale a Laura que ya llegué")
        r.mode.onVoice(); runCurrent()
        val goal = r.engine.goals.single()
        assertTrue(goal.startsWith("mándale a Laura que ya llegué"))
        assertTrue(goal.contains("WhatsApp"), "usa la app de mensajería preferida como el modo Normal")
        r.engineRuns(); runCurrent()
        r.engine.flow.value = EngineState.Done("Listo", true); runCurrent()
        assertEquals("mándale a Laura que ya llegué", r.reader.calls.single().first)
    }

    @Test fun `escuchando muestra el aviso y si no entiende lo dice`() = runTest {
        val r = started()
        r.surface.voice = VoiceResult.NotUnderstood
        r.mode.onVoice(); runCurrent()
        assertEquals(SimpleTexts.NOT_UNDERSTOOD, r.host.banner?.text)
        r.surface.voice = VoiceResult.MicUnavailable
        r.mode.onVoice(); runCurrent()
        assertEquals(SimpleTexts.MIC_UNAVAILABLE, r.host.banner?.text)
        advanceTimeBy(30_000); runCurrent()
        assertNull(r.host.banner, "el aviso se quita solo")
    }

    @Test fun `desde «no se pudo» la voz va al motor`() = runTest {
        val r = Rig(this).also { it.simplifier.result = null }
        started(r)
        r.surface.voice = VoiceResult.Heard("Hablar con el banco")
        r.mode.onVoice(); runCurrent()
        assertEquals(listOf("Hablar con el banco"), r.engine.goals)
        r.engineRuns(); runCurrent()
        r.engine.flow.value = EngineState.Done("Listo", true); runCurrent()
        assertEquals("Banco Demo", (r.current as SimpleScreenState.Result).title, "sin tarjetas, el nombre de la app")
    }

    // ── Apps protegidas (banco, IMSS, SAT): solo lectura ──────────────────

    @Test fun `en una app protegida se simplifica y se muestran los datos en solo lectura`() = runTest {
        val r = started(Rig(this, protectedApp = true))
        assertTrue(r.showing().readOnly)
        assertEquals(listOf("Tu saldo" to "$4,820"), r.showing().screen.data.map { it.label to it.value })
        assertTrue(r.surface.log.contains("sayIf:${SimpleTexts.WHAT_TO_DO} ${SimpleTexts.READ_ONLY_NOTE}"))
    }

    @Test fun `en solo lectura tocar una tarjeta dice donde tocar y nunca usa el motor`() = runTest {
        val r = started(Rig(this, protectedApp = true))
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        assertEquals(SimpleResult("En la app, toca «Ayuda»."), (r.current as SimpleScreenState.Result).result)
        assertTrue(r.surface.log.contains("sayIf:En la app, toca «Ayuda»."))
        r.mode.onBack(); runCurrent()
        r.mode.onOptionChosen(r.option(send)); runCurrent()
        assertEquals(SimpleResult("En la app, toca «Transferir»."), (r.current as SimpleScreenState.Result).result, "sin confirmación: AURA no hace nada")
        assertTrue(r.engine.sent.isEmpty())
        assertTrue(r.reader.calls.isEmpty())
    }

    @Test fun `en solo lectura la voz guia si coincide y si no, no manda nada`() = runTest {
        val r = started(Rig(this, protectedApp = true))
        r.surface.voice = VoiceResult.Heard("la dos")
        r.mode.onVoice(); runCurrent()
        assertEquals(SimpleResult("En la app, toca «Transferir»."), (r.current as SimpleScreenState.Result).result)
        r.mode.onBack(); runCurrent()
        r.surface.voice = VoiceResult.Heard("transfiere quinientos pesos a Laura")
        r.mode.onVoice(); runCurrent()
        assertEquals(SimpleTexts.READ_ONLY_VOICE, r.host.banner?.text)
        assertTrue(r.engine.sent.isEmpty())
    }

    @Test fun `si la app protegida aparece despues de leer, tampoco se manda la tarea`() = runTest {
        val r = started()
        r.protectedApp = true
        r.mode.onOptionChosen(r.option(talk)); runCurrent()
        assertTrue(r.engine.sent.isEmpty(), "segunda barrera en runTask")
        assertEquals(SimpleTexts.READ_ONLY_VOICE, r.host.banner?.text)
    }

    @Test fun `desde «no se pudo» en una app protegida la voz no manda nada`() = runTest {
        val r = Rig(this, protectedApp = true).also { it.simplifier.result = null }
        started(r)
        r.surface.voice = VoiceResult.Heard("ver mi saldo")
        r.mode.onVoice(); runCurrent()
        assertTrue(r.engine.sent.isEmpty())
        assertEquals(SimpleTexts.READ_ONLY_VOICE, r.host.banner?.text)
    }

    // ── Ayuda y salir ──────────────────────────────────────────────────────

    @Test fun `la tarjeta de ayuda sale del modo y llama al familiar`() = runTest {
        val r = started()
        r.mode.onHelp(); runCurrent()
        assertEquals(1, r.surface.calls)
        assertFalse(r.mode.isActive)
        assertFalse(r.screenHost.visible)
        assertEquals(1, r.surface.exited)
    }

    @Test fun `Ver la app normal oculta todo y devuelve la burbuja`() = runTest {
        val r = started()
        r.screenHost.callbacks!!.onExit(); runCurrent()
        assertFalse(r.mode.isActive)
        assertFalse(r.screenHost.visible)
        assertEquals(1, r.surface.exited)
        r.mode.onOptionChosen(sampleBankScreen().options[2]); runCurrent()
        assertTrue(r.engine.sent.isEmpty())
    }

    @Test fun `salir mientras confirma no deja nada pendiente`() = runTest {
        val r = started()
        r.mode.onOptionChosen(r.option(send)); runCurrent()
        r.mode.stop(); runCurrent()
        r.mode.onConfirm(true); runCurrent()
        assertTrue(r.engine.sent.isEmpty())
    }

    @Test fun `salir mientras prepara no dibuja despues`() = runTest {
        val r = Rig(this)
        r.mode.start()
        r.mode.stop()
        runCurrent()
        assertFalse(r.screenHost.visible)
        assertTrue(r.screenHost.shown.isEmpty())
    }

    @Test fun `salir mientras el motor trabaja no dibuja el resultado`() = runTest {
        val r = started()
        r.mode.onOptionChosen(SimpleOption(talk, nodeId = "n5")); runCurrent()
        r.engineRuns(); runCurrent()
        r.mode.stop(); runCurrent()
        r.engine.flow.value = EngineState.Done("Listo", true); runCurrent()
        assertFalse(r.screenHost.visible)
        assertTrue(r.reader.calls.isEmpty())
    }

    @Test fun `detach sale del modo y start sin motor no hace nada`() = runTest {
        val r = started()
        r.mode.detach()
        assertFalse(r.mode.isActive)
        r.mode.start(); runCurrent()
        assertFalse(r.mode.isActive)
    }
}
