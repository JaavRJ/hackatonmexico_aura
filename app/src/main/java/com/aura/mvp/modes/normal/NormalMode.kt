package com.aura.mvp.modes.normal

import com.aura.mvp.engine.contracts.AuraEngine
import com.aura.mvp.engine.contracts.BannerKind
import com.aura.mvp.engine.contracts.EngineEvent
import com.aura.mvp.engine.contracts.EngineState
import com.aura.mvp.engine.contracts.InteractionMode
import com.aura.mvp.engine.contracts.OverlayHost
import com.aura.mvp.engine.contracts.ResultBanner
import com.aura.mvp.orchestration.FinalActionPolicy
import com.aura.mvp.presentation.AuraTexts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Modo Normal: lo que la persona ve hoy (burbuja, hoja inferior, bloqueo táctil, avisos).
 *
 * Entrada → eventos: [submit] (con la revisión previa y la elección de app de mensajería que hace el
 * modo ANTES de enviar `Goal`), [answer], la confirmación del [OverlayHost] y [cancel].
 * Estado → pantalla: observa `engine.state` y lo traduce con [presentationFor].
 */
class NormalMode(
    private val surface: NormalSurface,
    private val scope: CoroutineScope,
    private val turbo: () -> Boolean,
    private val messagingApp: () -> String,
    /** true mientras otro modo (el Simple) muestra el resultado de la tarea: no se pone aviso ni burbuja. */
    private val resultsShownElsewhere: () -> Boolean = { false },
) : InteractionMode {

    override val id = "normal"

    private var engine: AuraEngine? = null
    private var host: OverlayHost? = null
    private var collectJob: Job? = null
    private var prestartJob: Job? = null
    private var bannerTimer: Job? = null
    private var locked = false
    private var confirming = false

    /** Última petición completa que el motor trabajó; el aviso de error la ofrece para corregirla. */
    private var lastGoal: String? = null

    override fun attach(engine: AuraEngine, host: OverlayHost) {
        detach()
        this.engine = engine
        this.host = host
        // El motor es compartido: no repintar un estado terminal que quedó de antes.
        var first = true
        collectJob = scope.launch {
            engine.state.collect { state ->
                if (first) {
                    first = false
                    if (state.isTerminal()) return@collect
                }
                try {
                    render(state)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // El colector no debe morir dejando la pantalla bloqueada.
                    Timber.e(e, "NormalMode: error dibujando $state")
                    releaseLock()
                    surface.showFab()
                }
            }
        }
    }

    override fun detach() {
        collectJob?.cancel(); collectJob = null
        prestartJob?.cancel(); prestartJob = null
        bannerTimer?.cancel(); bannerTimer = null
        if (engine != null) {
            engine?.send(EngineEvent.Cancel)
            host?.hideBanner()
            dismissConfirmation()
            surface.unlockTouches()
        }
        locked = false
        engine = null
        host = null
    }

    // ── Entrada → eventos ─────────────────────────────────────────────────────

    /** Petición nueva. [forceReview] abre «Revisa tu petición» antes de enviarla (aviso de error tocado). */
    fun submit(goal: String, forceReview: Boolean = false) {
        val engine = engine ?: return
        prestartJob?.cancel()
        prestartJob = scope.launch {
            try {
                prepareScreen()
                var effective = goal
                if (forceReview) {
                    effective = surface.awaitReview(
                        "Revisa tu petición", "Puedes corregirla antes de continuar.", effective
                    ) ?: run { surface.showFab(); return@launch }
                }
                effective = if (FinalActionPolicy.needsMessagingChoice(effective) && messagingApp() == "Preguntar siempre") {
                    val app = surface.awaitReview(
                        "¿Qué aplicación usamos?", "Escribe el nombre de la aplicación para este mensaje.", "WhatsApp"
                    ) ?: run { surface.showFab(); return@launch }
                    FinalActionPolicy.messagingGoal(effective, app)
                } else {
                    FinalActionPolicy.messagingGoal(effective, messagingApp())
                }
                lastGoal = effective
                engine.send(EngineEvent.Goal(effective, turbo()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "NormalMode: fallo preparando la petición")
                surface.showFab()
                showBanner(ResultBanner(AuraTexts.TASK_FAILED, BannerKind.ERROR))
            }
        }
    }

    /** Respuesta a una aclaración (el motor la combina con la petición original). */
    fun answer(text: String) {
        val engine = engine ?: return
        if (engine.state.value !is EngineState.NeedsClarification) {
            submit(text)   // la aclaración ya no está vigente: se trata como petición nueva
            return
        }
        prestartJob?.cancel()
        prepareScreen()
        engine.send(EngineEvent.Answer(text))
    }

    /** Botón Cancelar del bloqueo táctil (o el desbloqueo de emergencia). */
    fun cancel() {
        val engine = engine ?: return
        surface.stopSpeaking()
        prestartJob?.cancel()
        engine.send(EngineEvent.Cancel)
        val active = engine.state.value.let {
            it is EngineState.Thinking || it is EngineState.Acting || it is EngineState.NeedsConfirmation
        }
        if (!active) {
            // El motor ya no tenía nada que cancelar: no esperamos a un estado que no llegará.
            locked = false
            surface.unlockTouches()
            surface.showFab()
            showBanner(ResultBanner(AuraTexts.TASK_CANCELLED, BannerKind.NEUTRAL))
        }
    }

    /** La persona cerró la hoja inferior (× Cerrar o tocar fuera). */
    fun cancelFromSheet() {
        prestartJob?.cancel()
        engine?.send(EngineEvent.Cancel)
    }

    /** Aviso de error sin pasar por el motor (la hoja se cerró y ya no hay dónde preguntar). */
    fun showErrorBanner(text: String) = showBanner(ResultBanner(text, BannerKind.ERROR))

    // ── Estado → pantalla ─────────────────────────────────────────────────────

    private fun render(state: EngineState) {
        val presentation = presentationFor(state)
        if (presentation !is NormalPresentation.Confirmation) dismissConfirmation()
        when (presentation) {
            NormalPresentation.Nothing -> Unit
            is NormalPresentation.Busy -> showBusy(presentation)
            is NormalPresentation.Confirmation -> showConfirmation(presentation)
            is NormalPresentation.Clarification -> {
                releaseLock()
                surface.showClarification(presentation.question)
            }
            is NormalPresentation.Result -> showResult(state, presentation)
        }
    }

    private fun showBusy(p: NormalPresentation.Busy) {
        lastGoal = p.goal
        if (locked) {
            surface.updateLockMessage(p.message)
        } else {
            // Frame 4: bloqueo táctil con la barra de estado; la burbuja y la hoja se ocultan.
            surface.hideBottomSheet(restoreFab = false)
            surface.hideFab()
            surface.lockTouches(p.message, onCancel = ::cancel)
            locked = true
        }
    }

    private fun showConfirmation(p: NormalPresentation.Confirmation) {
        val engine = engine ?: return
        val host = host ?: return
        releaseLock()
        surface.hideBottomSheet(restoreFab = false)
        confirming = true
        host.showConfirmation(p.question) { approved ->
            confirming = false
            surface.stopSpeaking()
            engine.send(EngineEvent.Confirm(p.id, approved))
        }
        surface.speakIfEnabled(p.question)
    }

    private fun showResult(state: EngineState, p: NormalPresentation.Result) {
        releaseLock()
        if (resultsShownElsewhere()) {
            // El modo Simple dibuja su pantalla de resultado; solo se cierra la hoja de una aclaración.
            surface.hideBottomSheet(restoreFab = false)
            return
        }
        if (state is EngineState.Failed && surface.isSheetVisible) {
            surface.showNoticeInSheet("No pude entenderte bien: ${state.reason}")
            return
        }
        if (state is EngineState.Done) {
            surface.hideBottomSheet(restoreFab = false)
            if (state.success) lastGoal = null
        }
        surface.showFab()
        showBanner(p.banner)
    }

    private fun releaseLock() {
        locked = false
        surface.unlockTouches()
    }

    private fun prepareScreen() {
        dismissBanner()
        surface.hideBottomSheet(restoreFab = false)
        surface.hideFab()
    }

    private fun dismissConfirmation() {
        if (!confirming) return
        confirming = false
        host?.hideConfirmation()
        surface.stopSpeaking()
    }

    private fun showBanner(banner: ResultBanner) {
        val host = host ?: return
        dismissBanner()
        host.showBanner(banner) {
            dismissBanner()
            if (banner.kind == BannerKind.ERROR) submit(lastGoal.orEmpty(), forceReview = true)
        }
        surface.speakIfEnabled(banner.text)
        bannerTimer = scope.launch {
            delay(banner.autoDismissMs)
            dismissBanner()
        }
    }

    /** Cancela el autocierre del banner del modo Normal (otro banner, p. ej. el de respuestas, ocupa la ventana). */
    fun cancelBannerTimer() {
        bannerTimer?.cancel(); bannerTimer = null
    }

    private fun dismissBanner() {
        bannerTimer?.cancel(); bannerTimer = null
        host?.hideBanner()
        surface.stopSpeaking()
    }
}
