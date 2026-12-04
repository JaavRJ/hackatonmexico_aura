package com.aura.mvp.modes.simple

import com.aura.mvp.engine.contracts.AuraEngine
import com.aura.mvp.engine.contracts.BannerKind
import com.aura.mvp.engine.contracts.EngineEvent
import com.aura.mvp.engine.contracts.EngineState
import com.aura.mvp.engine.contracts.InteractionMode
import com.aura.mvp.engine.contracts.OverlayHost
import com.aura.mvp.engine.contracts.ResultBanner
import com.aura.mvp.engine.contracts.ScreenSigner
import com.aura.mvp.engine.contracts.ScreenSimplifier
import com.aura.mvp.engine.contracts.ScreenStabilizer
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleResult
import com.aura.mvp.engine.contracts.SimpleScreen
import com.aura.mvp.engine.contracts.SimpleScreenCache
import com.aura.mvp.engine.contracts.SimpleScreenCallbacks
import com.aura.mvp.engine.contracts.SimpleScreenHost
import com.aura.mvp.engine.contracts.SimpleScreenState
import com.aura.mvp.engine.contracts.SimpleScreenValidator
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.contracts.TaskResultReader
import com.aura.mvp.engine.replies.VoiceResult
import com.aura.mvp.engine.simple.SimpleScreenProducer
import com.aura.mvp.engine.simple.TaskResultPrompt
import com.aura.mvp.orchestration.FinalActionPolicy
import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** Lo que el modo Simple usa del servicio de overlay además de las ventanas Compose. Hilo principal. */
interface SimpleSurface {
    /** Habla siempre (grado Guiado: la pregunta es por voz). */
    fun speak(text: String)

    /** Habla solo si la persona activó los resultados hablados. */
    fun speakIfEnabled(text: String)
    fun stopSpeaking()

    /** Escucha una frase; al cancelarse apaga el micrófono. */
    suspend fun listen(): VoiceResult

    /** Nombre del familiar guardado en la app de AURA, o null si no hay (sin tarjeta de ayuda). */
    fun helpName(): String?

    /** Llama al familiar guardado (directo si hay permiso de llamadas; si no, abre el marcador). */
    fun callHelp()

    /** El modo Simple terminó: el servicio vuelve a mostrar la burbuja. */
    fun onSimpleExited()
}

/**
 * T-44. Modo Simple (PLAN §3, demo «AURA Simple»): lee la pantalla, la simplifica (caché o modelo), la
 * valida y dibuja tarjetas grandes con ícono, el globo de voz y la tarjeta roja de ayuda.
 *
 * - Tocar una tarjeta = hacer la tarea completa: se manda su objetivo al motor ([EngineEvent.Goal]) y el
 *   modo Normal dibuja el progreso, el bloqueo, las confirmaciones del motor y las aclaraciones. Al
 *   terminar, AURA lee la pantalla a la que se llegó y muestra la respuesta en grande y en voz alta
 *   ([SimpleScreenState.Result]) con «Regresar» a las tarjetas.
 * - Tarjeta sensible: antes de empezar, confirmación dentro de la ventana («Esto mueve tu dinero»).
 * - Voz (T-45): primero [VoiceOptionMatcher] con las tarjetas a la vista; si no coincide, la frase va al motor.
 * - Tarjeta de ayuda: sale del modo y llama al familiar.
 * - App protegida ([readOnly]: banco, IMSS, SAT, donde AURA está pausada): solo lectura. Se muestran los
 *   datos de la pantalla en grande; tocar una tarjeta (o nombrarla por voz) dice dónde tocar en la app.
 *   Nunca se manda nada al motor ni se lee un resultado: AURA no toca la app.
 *
 * Una sola tarea a la vez ([job], [busy]): mientras trabaja o escucha, otros toques se ignoran.
 * Todo en [scope] (hilo principal). Nunca registra el contenido de la pantalla.
 */
class SimpleMode(
    private val surface: SimpleSurface,
    private val screenHost: SimpleScreenHost,
    private val scope: CoroutineScope,
    private val readScreen: suspend () -> ScreenState?,
    private val stabilizer: ScreenStabilizer,
    private val simplifier: ScreenSimplifier,
    private val validator: SimpleScreenValidator,
    private val cache: SimpleScreenCache,
    private val signer: ScreenSigner,
    private val resultReader: TaskResultReader,
    private val level: () -> SimplifyLevel,
    private val turbo: () -> Boolean,
    private val messagingApp: () -> String,
    private val blockedReason: () -> String?,
    private val appLabel: (packageName: String) -> String,
    /** true con una app protegida al frente (AURA pausada): solo lectura. */
    private val readOnly: () -> Boolean = { false },
    private val engineStartTimeoutMs: Long = ENGINE_START_TIMEOUT_MS
) : InteractionMode {

    override val id = "simple"

    /** Simplifica y valida con un solo presupuesto de tiempo; reintenta una vez si quedan pocas opciones. */
    private val producer = SimpleScreenProducer(simplifier, validator)

    /** Las tarjetas vigentes: la pantalla simple, la lectura de la que salió y el grado. */
    private data class Menu(val screen: SimpleScreen, val state: ScreenState, val level: SimplifyLevel, val readOnly: Boolean)

    private var engine: AuraEngine? = null
    private var host: OverlayHost? = null
    private var job: Job? = null
    private var bannerTimer: Job? = null

    /** Hay una tarea o una escucha en curso: otros toques y la voz se ignoran (evita tareas dobles). */
    private var busy = false

    private var menu: Menu? = null
    private var current: SimpleScreenState? = null

    /** Nombre de la app de abajo, para los encabezados cuando no hay tarjetas. */
    private var lastAppLabel: String = ""

    /** Sube cada vez que la persona cierra la hoja de una aclaración del motor (el motor ya no seguirá). */
    private val clarificationClosed = MutableStateFlow(0)

    /** true entre [start] y [stop]. */
    var isActive = false
        private set

    private val callbacks = object : SimpleScreenCallbacks {
        override fun onOptionChosen(option: SimpleOption) = this@SimpleMode.onOptionChosen(option)
        override fun onConfirm(approved: Boolean) = this@SimpleMode.onConfirm(approved)
        override fun onVoice() = this@SimpleMode.onVoice()
        override fun onBack() = this@SimpleMode.onBack()
        override fun onHelp() = this@SimpleMode.onHelp()
        override fun onExit() = stop()
    }

    override fun attach(engine: AuraEngine, host: OverlayHost) {
        detach()
        this.engine = engine
        this.host = host
    }

    override fun detach() {
        if (isActive) stop()
        engine = null
        host = null
    }

    /** Entra al modo Simple con la pantalla actual. */
    fun start() {
        if (engine == null) return
        isActive = true
        launchTask { refresh() }
    }

    /** «Ver la app normal», la tarjeta de ayuda o el servicio se cierra. No cancela una tarea del motor ya enviada. */
    fun stop() {
        if (!isActive) return
        isActive = false
        job?.cancel(); job = null
        busy = false
        dismissBanner()
        surface.stopSpeaking()
        screenHost.hideSimpleScreen()
        menu = null
        current = null
        surface.onSimpleExited()
    }

    /** La persona cerró la hoja de una aclaración del motor: si se esperaba esa tarea, se vuelve a las tarjetas. */
    fun onClarificationClosed() {
        clarificationClosed.value++
    }

    // ── Entrada ───────────────────────────────────────────────────────────────

    fun onOptionChosen(option: SimpleOption) {
        if (!isActive || busy) return
        val showing = current as? SimpleScreenState.Showing ?: return
        if (showing.confirming != null) return
        val menu = menu ?: return
        surface.stopSpeaking()
        when {
            menu.readOnly -> guide(option, menu)
            option.sensitive -> showMenu(confirming = option)
            else -> launchTask { runOption(option, menu) }
        }
    }

    fun onConfirm(approved: Boolean) {
        if (!isActive || busy) return
        val option = (current as? SimpleScreenState.Showing)?.confirming ?: return
        val menu = menu ?: return
        surface.stopSpeaking()
        if (approved) launchTask { runOption(option, menu) }
        else showMenu(speak = false)
    }

    fun onVoice() {
        if (!isActive || busy) return
        if ((current as? SimpleScreenState.Showing)?.confirming != null) return
        launchTask { listenAndChoose() }
    }

    fun onBack() {
        if (!isActive || busy) return
        surface.stopSpeaking()
        if (menu != null) showMenu() else launchTask { refresh() }
    }

    fun onHelp() {
        if (!isActive || surface.helpName() == null) return
        stop()
        surface.callHelp()
    }

    private fun launchTask(block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // El modo nunca debe quedar ocupado ni con la ventana a medias.
                Timber.e("SimpleMode: error (%s)", e::class.simpleName)
                busy = false
                show(SimpleScreenState.Unavailable(SimpleTexts.FAILED, surface.helpName()))
            }
        }
    }

    // ── Leer y simplificar ────────────────────────────────────────────────────

    private suspend fun refresh() {
        menu = null
        blockedReason()?.let { unavailable(it); return }
        // Aviso inmediato: esperar a que la pantalla se quede quieta puede tardar hasta 2 s.
        show(SimpleScreenState.Preparing(SimpleTexts.BADGE))
        stabilizer.awaitStable(STABLE_QUIET_MS, STABLE_TIMEOUT_MS)
        val state = readScreen()
        val pkg = state?.activePackage
        if (state == null || pkg == null || state.nodes.isEmpty()) {
            unavailable(SimpleTexts.NO_SCREEN)
            return
        }
        lastAppLabel = appLabel(pkg)
        // La app pudo cambiar a una de banco mientras se leía.
        blockedReason()?.let { unavailable(it); return }
        val currentLevel = level()
        val protectedApp = readOnly()
        val signature = signer.signatureOf(state)
        val cached = cache.get(signature, state)?.let { validator.validate(it, state).screen }
        if (cached != null) {
            Timber.i("SimpleMode: caché acertó (%d opciones)", cached.options.size)
            menu = Menu(cached, state, currentLevel, protectedApp)
            showMenu()
            return
        }
        show(SimpleScreenState.Preparing(lastAppLabel))
        val production = producer.produce(state, currentLevel)
        val validation = production.validation
        val screen = validation?.screen
        if (screen == null) {
            Timber.i("SimpleMode: sin pantalla simple (motivo=%s quitadas=%d)",
                production.failure?.logName ?: "desconocido", validation?.droppedOptions ?: -1)
            unavailable(SimpleTexts.FAILED)
            return
        }
        Timber.i("SimpleMode: pantalla lista (opciones=%d quitadas=%d datos quitados=%d)",
            screen.options.size, validation.droppedOptions, validation.droppedData)
        cache.put(signature, screen, state)
        menu = Menu(screen, state, currentLevel, protectedApp)
        showMenu()
    }

    private fun showMenu(confirming: SimpleOption? = null, speak: Boolean = true) {
        val menu = menu ?: return
        val state = SimpleScreenState.Showing(menu.screen, menu.level, surface.helpName(), confirming, menu.readOnly)
        show(state)
        if (speak) say(state, menu.level)
    }

    private fun unavailable(reason: String) {
        show(SimpleScreenState.Unavailable(reason, surface.helpName()))
        surface.speakIfEnabled(reason)
    }

    private fun show(state: SimpleScreenState) {
        if (!isActive) return
        current = state
        screenHost.showSimpleScreen(state, callbacks)
    }

    private fun say(state: SimpleScreenState, level: SimplifyLevel) {
        val text = SimplePresentation.spokenText(state) ?: return
        if (SimplePresentation.speaksAlways(level)) surface.speak(text) else surface.speakIfEnabled(text)
    }

    // ── Hacer la tarea ────────────────────────────────────────────────────────

    /** Solo lectura: dice dónde tocar en la app para [option], sin tocar nada. */
    private fun guide(option: SimpleOption, menu: Menu) {
        val node = option.nodeId?.let { id -> menu.state.nodes.firstOrNull { it.nodeId == id } }
        val shown = SimpleScreenState.Result(
            menu.screen.title, menu.screen.icon, SimpleResult(SimplePresentation.whereToTap(node, menu.state)), success = true
        )
        show(shown)
        say(shown, menu.level)
    }

    private suspend fun runOption(option: SimpleOption, menu: Menu) {
        val node = option.nodeId?.let { id -> menu.state.nodes.firstOrNull { it.nodeId == id } }
        runTask(SimplePresentation.engineGoal(option, node), readerGoal = option.task, label = option.text)
    }

    /**
     * Manda [goal] al motor y espera a que termine. Hecho → lee la respuesta para [readerGoal] y la muestra;
     * falló → la razón en la pantalla de resultado; cancelado → de vuelta a las tarjetas.
     */
    private suspend fun runTask(goal: String, readerGoal: String, label: String) {
        val engine = engine ?: return
        // Segunda barrera (además de la pausa del servicio): en una app protegida AURA no hace tareas.
        if (readOnly() || menu?.readOnly == true) {
            showNotice(SimpleTexts.READ_ONLY_VOICE)
            return
        }
        busy = true
        try {
            surface.stopSpeaking()
            dismissBanner()
            show(SimpleScreenState.Working(SimpleTexts.working(label)))
            val closedAt = clarificationClosed.value
            val before = engine.state.value
            engine.send(EngineEvent.Goal(FinalActionPolicy.messagingGoal(goal, messagingApp()), turbo()))
            // Con StateFlow un arranque y final muy rápidos pueden no verse: el tope evita esperar para siempre.
            // Por identidad: un estado viejo (p. ej. una aclaración que quedó) no cuenta como arranque.
            val started = withTimeoutOrNull(engineStartTimeoutMs) { engine.state.first { it !== before && it.isRunning() } } != null
            val end: EngineState = if (started) {
                merge(
                    engine.state.filter { it.isFinished() },
                    clarificationClosed.filter { it > closedAt }.map { EngineState.Cancelled }
                ).first()
            } else {
                engine.state.value.takeIf { it !== before && it.isFinished() } ?: EngineState.Failed(SimpleTexts.TASK_FAILED)
            }
            // Lo que se hizo pudo cambiar los datos (el saldo tras mandar dinero): no se vuelven a mostrar viejos.
            this.menu = this.menu?.let { it.copy(screen = it.screen.copy(data = emptyList())) }
            when (end) {
                is EngineState.Done ->
                    if (end.success) showAnswer(readerGoal, end.summary) else showFailure(SimpleTexts.TASK_FAILED)
                is EngineState.Failed -> showFailure(end.reason)
                else -> if (this.menu != null) showMenu(speak = false) else refresh()
            }
        } finally {
            busy = false
        }
    }

    private suspend fun showAnswer(readerGoal: String, engineSummary: String) {
        val title = menu?.screen?.title ?: lastAppLabel
        show(SimpleScreenState.Preparing(title, SimpleTexts.READING_RESULT))
        stabilizer.awaitStable(STABLE_QUIET_MS, STABLE_TIMEOUT_MS)
        val state = readScreen()?.takeIf { it.nodes.isNotEmpty() && blockedReason() == null }
        val result = state?.let { resultReader.read(readerGoal, it, engineSummary) }
            ?: state?.let { engineSummaryIfTrue(engineSummary, it) }
            ?: SimpleResult(SimpleTexts.DONE)
        val shown = SimpleScreenState.Result(title, menu?.screen?.icon, result, success = true)
        show(shown)
        say(shown, menu?.level ?: level())
    }

    /** Sin lector, el resumen del motor sirve solo si todas sus cifras están en la pantalla. */
    private fun engineSummaryIfTrue(summary: String, state: ScreenState): SimpleResult? {
        val checked = TaskResultPrompt.validate(SimpleResult(summary), state) ?: return null
        return checked.takeIf { it.phrase == summary.trim() && it.phrase.isNotEmpty() }
    }

    private fun showFailure(reason: String) {
        val shown = SimpleScreenState.Result(
            menu?.screen?.title ?: lastAppLabel, menu?.screen?.icon, SimpleResult(reason), success = false
        )
        show(shown)
        say(shown, menu?.level ?: level())
    }

    // ── Voz ───────────────────────────────────────────────────────────────────

    private suspend fun listenAndChoose() {
        busy = true
        try {
            surface.stopSpeaking()
            showNotice(SimpleTexts.LISTENING, autoDismiss = false)
            val result = try { surface.listen() } finally { dismissBanner() }
            when (result) {
                is VoiceResult.Heard -> {
                    val visible = (current as? SimpleScreenState.Showing)?.let { SimplePresentation.visibleOptions(it) }.orEmpty()
                    val match = VoiceOptionMatcher.match(result.text, visible)
                    val menu = menu
                    when {
                        match != null && menu != null && menu.readOnly -> guide(match, menu)
                        match != null && menu != null && match.sensitive -> showMenu(confirming = match)
                        match != null && menu != null -> runOption(match, menu)
                        else -> runTask(result.text, readerGoal = result.text, label = result.text)
                    }
                }
                VoiceResult.NotUnderstood -> showNotice(SimpleTexts.NOT_UNDERSTOOD)
                VoiceResult.MicUnavailable -> showNotice(SimpleTexts.MIC_UNAVAILABLE)
            }
        } finally {
            busy = false
        }
    }

    // ── Avisos ────────────────────────────────────────────────────────────────

    private fun showNotice(text: String, autoDismiss: Boolean = true) {
        val host = host ?: return
        if (!isActive) return
        dismissBanner()
        val banner = ResultBanner(text, BannerKind.NEUTRAL, errorHint = null)
        host.showBanner(banner) { dismissBanner() }
        if (autoDismiss) {
            surface.speakIfEnabled(text)
            bannerTimer = scope.launch {
                delay(banner.autoDismissMs)
                host.hideBanner()
            }
        }
    }

    private fun dismissBanner() {
        bannerTimer?.cancel(); bannerTimer = null
        host?.hideBanner()
    }

    private fun EngineState.isRunning() = this is EngineState.Thinking || this is EngineState.Acting ||
        this is EngineState.NeedsConfirmation || this is EngineState.NeedsClarification

    private fun EngineState.isFinished() =
        this is EngineState.Done || this is EngineState.Failed || this is EngineState.Cancelled

    companion object {
        const val ENGINE_START_TIMEOUT_MS = 2_000L
        const val STABLE_QUIET_MS = 300L
        const val STABLE_TIMEOUT_MS = 2_000L
    }
}
