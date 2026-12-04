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
import com.aura.mvp.engine.contracts.SimpleScreen
import com.aura.mvp.engine.contracts.SimpleScreenCache
import com.aura.mvp.engine.contracts.SimpleScreenCallbacks
import com.aura.mvp.engine.contracts.SimpleScreenHost
import com.aura.mvp.engine.contracts.SimpleScreenState
import com.aura.mvp.engine.contracts.SimpleScreenValidator
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.replies.VoiceResult
import com.aura.mvp.engine.simple.SimpleScreenProducer
import com.aura.mvp.orchestration.FinalActionPolicy
import com.aura.mvp.orchestration.agent.ActionSandbox
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.presentation.AuraTexts
import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import kotlin.coroutines.resume

/** Lo que el modo Simple usa del servicio de overlay además de las ventanas Compose. Hilo principal. */
interface SimpleSurface {
    fun lockTouches(message: String, onCancel: () -> Unit)
    fun unlockTouches()

    /** Habla siempre (grado Guiado: la pregunta es por voz). */
    fun speak(text: String)

    /** ¿Sigue a la vista la hoja donde AURA pregunta algo? Si ya no, la espera de la aclaración termina. */
    val isClarificationVisible: Boolean get() = true

    /** Habla solo si la persona activó los resultados hablados. */
    fun speakIfEnabled(text: String)
    fun stopSpeaking()

    /** Escucha una frase; al cancelarse apaga el micrófono. */
    suspend fun listen(): VoiceResult

    /** El modo Simple terminó: el servicio vuelve a mostrar la burbuja. */
    fun onSimpleExited()
}

/** Toca el nodo [nodeId] de [state] en la app real y espera a que la pantalla se asiente. Hilo principal. */
fun interface NodeTapper {
    suspend fun tap(nodeId: String, state: ScreenState, allowRetry: Boolean): Boolean

    /** true si el último toque (y su reintento) no cambió la pantalla: se avisa en vez de repetir las tarjetas. */
    val lastTapHadNoEffect: Boolean get() = false
}

/**
 * T-44. Modo Simple (PLAN §3): lee la pantalla, la simplifica (caché o modelo), la valida y dibuja tarjetas.
 *
 * - Tarjeta con `nodo`: se toca directo, sin modelo. Antes pasa por ActionSandbox y, si es sensible o una
 *   acción final (sin turbo), por la confirmación del [OverlayHost]. Mientras toca: ventana oculta y bloqueo.
 *   Si el toque falla (la pantalla cambió) se avisa y se vuelve a simplificar.
 * - Tarjeta solo con `objetivo` o voz que no coincide con ninguna tarjeta: va al motor como [EngineEvent.Goal];
 *   el modo Normal dibuja el bloqueo, las confirmaciones y el aviso. Al terminar, tras [resumeDelayMs]
 *   (deja leer el aviso), se simplifica la pantalla nueva.
 * - Voz (T-45): primero [VoiceOptionMatcher]; una tarjeta elegida por voz sigue el mismo camino que tocarla.
 *
 * Una sola tarea a la vez ([job]): elegir otra cosa cancela la anterior. Todo en [scope] (hilo principal).
 * Nunca registra el contenido de la pantalla.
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
    private val tapper: NodeTapper,
    private val level: () -> SimplifyLevel,
    private val turbo: () -> Boolean,
    private val messagingApp: () -> String,
    private val blockedReason: () -> String?,
    private val appLabel: (packageName: String) -> String,
    private val resumeDelayMs: Long = RESUME_DELAY_MS,
    private val engineStartTimeoutMs: Long = ENGINE_START_TIMEOUT_MS
) : InteractionMode {

    override val id = "simple"

    /** Simplifica y valida con un solo presupuesto de tiempo; reintenta una vez si quedan pocas opciones. */
    private val producer = SimpleScreenProducer(simplifier, validator)

    private var engine: AuraEngine? = null
    private var host: OverlayHost? = null
    private var job: Job? = null
    private var bannerTimer: Job? = null
    private var confirming = false

    /** Hay una tarjeta en curso (confirmando o tocando): otro toque o la voz se ignoran (evita toques dobles). */
    private var choosing = false

    /** Lo que está a la vista: la pantalla simple, la lectura de la que salió y el grado. */
    private var shown: Triple<SimpleScreen, ScreenState, SimplifyLevel>? = null

    /** Lo último que se pidió dibujar: sirve para saber si la barra Ligera sigue a la vista. */
    private var lastShown: SimpleScreenState? = null

    /** true entre [start] y [stop]. */
    var isActive = false
        private set

    private val callbacks = object : SimpleScreenCallbacks {
        override fun onOptionChosen(option: SimpleOption) = this@SimpleMode.onOptionChosen(option)
        override fun onVoice() = this@SimpleMode.onVoice()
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

    /** «Ver la app como es» o el servicio se cierra. No cancela una tarea del motor ya enviada. */
    fun stop() {
        if (!isActive) return
        isActive = false
        job?.cancel(); job = null
        choosing = false
        dismissBanner()
        dismissConfirmation()
        surface.stopSpeaking()
        surface.unlockTouches()
        screenHost.hideSimpleScreen()
        shown = null
        lastShown = null
        surface.onSimpleExited()
    }

    // ── Entrada ───────────────────────────────────────────────────────────────

    fun onOptionChosen(option: SimpleOption) {
        if (!isActive || choosing) return
        val (_, state, _) = shown ?: return
        launchTask { choose(option, state) }
    }

    fun onVoice() {
        if (!isActive || choosing) return
        launchTask { listenAndChoose() }
    }

    private fun launchTask(block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // El modo nunca debe quedar con la pantalla bloqueada ni la ventana a medias.
                Timber.e("SimpleMode: error (%s)", e::class.simpleName)
                surface.unlockTouches()
                show(unavailable(SimpleTexts.FAILED))
            }
        }
    }

    // ── Leer y simplificar ────────────────────────────────────────────────────

    /** «No se pudo» en el grado vigente: en Ligero es la barra de abajo, en los otros pantalla completa. */
    private fun unavailable(reason: String) =
        // El motivo de seguridad (app de banco) siempre tapa la pantalla; los demás fallos van en la barra de Ligero.
        SimpleScreenState.Unavailable(reason, if (reason == SimpleTexts.SUSPENDED) SimplifyLevel.CARDS else level())

    private suspend fun refresh(notice: String? = null) {
        // Ligero con una barra a la vista: se mantiene (apagada) mientras se prepara la nueva.
        val previous = (lastShown as? SimpleScreenState.Showing)?.takeIf { it.level == SimplifyLevel.LIGHT }?.screen
        shown = null
        blockedReason()?.let { show(unavailable(it)); return }
        stabilizer.awaitStable(STABLE_QUIET_MS, STABLE_TIMEOUT_MS)
        val state = readScreen()
        val pkg = state?.activePackage
        if (state == null || pkg == null || state.nodes.isEmpty()) {
            show(unavailable(SimpleTexts.NO_SCREEN))
            return
        }
        // La app pudo cambiar a una de banco mientras se leía.
        blockedReason()?.let { show(unavailable(it)); return }
        val currentLevel = level()
        val signature = signer.signatureOf(state)
        val cached = cache.get(signature, state)?.let { validator.validate(it, state).screen }
        if (cached != null) {
            Timber.i("SimpleMode: caché acertó (%d opciones)", cached.options.size)
            present(cached, state, currentLevel, notice)
            return
        }
        show(SimpleScreenState.Preparing(appLabel(pkg), currentLevel, previous))
        val production = producer.produce(state, currentLevel)
        val validation = production.validation
        val screen = validation?.screen
        if (screen == null) {
            Timber.i("SimpleMode: sin pantalla simple (motivo=%s quitadas=%d)",
                production.failure?.logName ?: "desconocido", validation?.droppedOptions ?: -1)
            show(unavailable(SimpleTexts.FAILED))
            notice?.let(::showNotice)
            return
        }
        Timber.i("SimpleMode: pantalla lista (opciones=%d quitadas=%d datos quitados=%d)",
            screen.options.size, validation.droppedOptions, validation.droppedData)
        cache.put(signature, screen, state)
        present(screen, state, currentLevel, notice)
    }

    private fun present(screen: SimpleScreen, state: ScreenState, level: SimplifyLevel, notice: String?) {
        shown = Triple(screen, state, level)
        val showing = SimpleScreenState.Showing(screen, level)
        show(showing)
        if (notice != null) showNotice(notice)
        else SimplePresentation.spokenPrompt(showing)?.let(surface::speak)
    }

    private fun show(state: SimpleScreenState) {
        if (!isActive) return
        lastShown = state
        screenHost.showSimpleScreen(state, callbacks)
    }

    // ── Elegir una tarjeta ────────────────────────────────────────────────────

    private suspend fun choose(option: SimpleOption, state: ScreenState) {
        choosing = true
        try {
            chooseNow(option, state)
        } finally {
            choosing = false
        }
    }

    private suspend fun chooseNow(option: SimpleOption, state: ScreenState) {
        surface.stopSpeaking()
        dismissBanner()
        val nodeId = option.nodeId
        if (nodeId == null) {
            val goal = option.goal?.takeIf { it.isNotBlank() } ?: return
            runGoal(goal, SimpleTexts.working(option.text))
            return
        }
        val node = state.nodes.firstOrNull { it.nodeId == nodeId }
        val action = AgentAction.TapElement(nodeId)
        val validation = ActionSandbox().validate(action, node)
        if (node == null || validation is ActionSandbox.ValidationResult.Rejected) {
            refresh(notice = SimpleTexts.tapFailed(option.text))
            return
        }
        val ask = SimplePresentation.needsConfirmation(
            option,
            sandboxAsksConfirmation = validation is ActionSandbox.ValidationResult.RequiresConfirmation,
            isCommit = FinalActionPolicy.isCommit(action, node, null),
            turbo = turbo()
        )
        if (ask && !confirm(SimpleTexts.confirm(option.text))) return // se queda en la misma pantalla

        val working = SimpleTexts.working(option.text)
        show(SimpleScreenState.Working(working))
        surface.lockTouches(working) { launchTask { refresh() } }
        // Reintentar con un toque real solo en tarjetas inocuas (ni sensibles ni confirmadas ni acción final).
        val allowRetry = !option.sensitive && !ask && validation !is ActionSandbox.ValidationResult.RequiresConfirmation
        val tapped = try {
            tapper.tap(nodeId, state, allowRetry)
        } finally {
            surface.unlockTouches()
        }
        refresh(notice = when {
            tapped -> null
            tapper.lastTapHadNoEffect -> SimpleTexts.NO_EFFECT
            else -> SimpleTexts.tapFailed(option.text)
        })
    }

    private suspend fun confirm(question: String): Boolean {
        val host = host ?: return false
        surface.speakIfEnabled(question)
        return try {
            suspendCancellableCoroutine { cont ->
                confirming = true
                host.showConfirmation(question, SimpleTexts.CONFIRM_LABEL, AuraTexts.CANCEL) { approved ->
                    confirming = false
                    if (cont.isActive) cont.resume(approved)
                }
                cont.invokeOnCancellation { dismissConfirmation() }
            }
        } finally {
            surface.stopSpeaking()
        }
    }

    /** Manda [goal] al motor, espera a que termine y vuelve a simplificar. */
    private suspend fun runGoal(goal: String, working: String) {
        val engine = engine ?: return
        show(SimpleScreenState.Working(working))
        engine.send(EngineEvent.Goal(FinalActionPolicy.messagingGoal(goal, messagingApp()), turbo()))
        // Con StateFlow un arranque y final muy rápidos pueden no verse: el tope evita esperar para siempre.
        val started = withTimeoutOrNull(engineStartTimeoutMs) { engine.state.first { it.isRunning() } } != null
        if (started) awaitEngineFinished(working)
        delay(resumeDelayMs)
        refresh()
    }

    /**
     * Espera a que el motor termine. Cuando pregunta algo ([EngineState.NeedsClarification], p. ej. «¿qué mensaje
     * quieres mandar?») la pregunta vive en la hoja de AURA (ventana de aplicación), que queda DEBAJO de la ventana
     * Simple (ventana de accesibilidad): se quita la ventana mientras se responde y se vuelve a poner después.
     */
    private suspend fun awaitEngineFinished(working: String) {
        val engine = engine ?: return
        while (true) {
            val state = engine.state.first { it.isFinished() || it is EngineState.NeedsClarification }
            if (state.isFinished()) return
            screenHost.suspendSimpleScreen()
            val answered = waitForAnswer(engine)
            // La cubierta vuelve antes de mirar cómo terminó: la app no se ve y los avisos quedan encima.
            show(SimpleScreenState.Working(working, cover = level() != SimplifyLevel.LIGHT))
            if (!answered || engine.state.value.isFinished()) return
        }
    }

    /** Espera a que la aclaración se conteste; si la hoja se cerró o pasó demasiado tiempo, cancela y sigue. */
    private suspend fun waitForAnswer(engine: AuraEngine): Boolean {
        var waited = 0L
        while (true) {
            if (withTimeoutOrNull(CLARIFICATION_POLL_MS) { engine.state.first { it !is EngineState.NeedsClarification } } != null) return true
            waited += CLARIFICATION_POLL_MS
            val sheetGone = waited >= CLARIFICATION_GRACE_MS && !surface.isClarificationVisible
            if (sheetGone || waited >= CLARIFICATION_TIMEOUT_MS) {
                engine.send(EngineEvent.Cancel)
                return false
            }
        }
    }

    // ── Voz ───────────────────────────────────────────────────────────────────

    private suspend fun listenAndChoose() {
        surface.stopSpeaking()
        val current = shown
        showNotice(SimpleTexts.LISTENING, autoDismiss = false)
        val result = try { surface.listen() } finally { dismissBanner() }
        when (result) {
            is VoiceResult.Heard -> {
                val visible = current?.let { (screen, _, lvl) -> SimplePresentation.visibleOptions(screen, lvl) }.orEmpty()
                val match = VoiceOptionMatcher.match(result.text, visible)
                if (match != null && current != null) choose(match, current.second)
                else runGoal(result.text, AuraTexts.WORKING)
            }
            VoiceResult.NotUnderstood -> showNotice(SimpleTexts.NOT_UNDERSTOOD)
            VoiceResult.MicUnavailable -> showNotice(SimpleTexts.MIC_UNAVAILABLE)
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

    private fun dismissConfirmation() {
        if (!confirming) return
        confirming = false
        host?.hideConfirmation()
    }

    private fun EngineState.isRunning() = this is EngineState.Thinking || this is EngineState.Acting ||
        this is EngineState.NeedsConfirmation

    private fun EngineState.isFinished() =
        this is EngineState.Done || this is EngineState.Failed || this is EngineState.Cancelled

    companion object {
        /** Deja leer el aviso del modo Normal (mínimo de [ResultBanner.autoDismissMs]) antes de tapar la app. */
        const val RESUME_DELAY_MS = 4_000L
        const val ENGINE_START_TIMEOUT_MS = 2_000L
        const val CLARIFICATION_POLL_MS = 500L
        const val CLARIFICATION_GRACE_MS = 3_000L
        const val CLARIFICATION_TIMEOUT_MS = 120_000L
        const val STABLE_QUIET_MS = 300L
        const val STABLE_TIMEOUT_MS = 2_000L
    }
}
