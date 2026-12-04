package com.aura.mvp.engine.replies

import com.aura.mvp.engine.contracts.BannerKind
import com.aura.mvp.engine.contracts.IncomingChat
import com.aura.mvp.engine.contracts.IncomingChatSource
import com.aura.mvp.engine.contracts.ReplyCardCallbacks
import com.aura.mvp.engine.contracts.ReplyCardHost
import com.aura.mvp.engine.contracts.ReplyCardState
import com.aura.mvp.engine.contracts.ReplySender
import com.aura.mvp.engine.contracts.ReplySuggester
import com.aura.mvp.engine.contracts.ResultBanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/** Textos de la Fase 5 que dice el coordinador (palabras simples; la tarjeta tiene los suyos). */
object ReplyCoordinatorTexts {
    const val NO_SUGGESTIONS = "No pude pensar respuestas ahora. Puedes contestar con tu voz."
    const val NOT_UNDERSTOOD = "No te escuché bien. Puedes intentarlo otra vez con tu voz."
    const val MIC_UNAVAILABLE =
        "No pude usar el micrófono. Revisa que ninguna otra app lo esté usando y que AURA tenga permiso."
    const val SEND = "Enviar"
    fun sendFailed(contact: String, app: String) =
        "No pude enviar tu respuesta a $contact. Ábrelo en $app para intentarlo."

    fun confirmation(contact: String, text: String) = "¿Le envío esto a $contact?\n«$text»"
    fun sent(contact: String) = "Le envié tu respuesta a $contact"
}

/** Lo que el overlay presta al coordinador además de la tarjeta: confirmación, banner y voz. */
interface ReplyDialogs {
    /** Muestra la confirmación; [onDecision] recibe true al Enviar, false al Cancelar. */
    fun confirmSend(question: String, onDecision: (Boolean) -> Unit)
    fun hideConfirmation()
    fun showResult(banner: ResultBanner)

    /** Escucha una frase. Al cancelarse la corrutina debe apagar el micrófono. */
    suspend fun listen(): VoiceResult
}

/** Resultado de escuchar la voz de la persona. */
sealed interface VoiceResult {
    data class Heard(val text: String) : VoiceResult

    /** El micrófono funcionó pero no hubo frase utilizable. */
    data object NotUnderstood : VoiceResult

    /** Micrófono ocupado, sin permiso o sin reconocedor. */
    data object MicUnavailable : VoiceResult
}

/**
 * Une fuente -> sugeridor -> tarjeta -> confirmación -> envío -> banner (Fase 5, §15).
 * Todo ocurre en [scope] (hilo principal en producción), así que las llamadas al host van en Main.
 * Nunca registra contenido de mensajes.
 */
class ReplyCoordinator(
    private val source: IncomingChatSource,
    private val suggester: ReplySuggester,
    private val sender: ReplySender,
    private val card: ReplyCardHost,
    private val dialogs: ReplyDialogs,
    private val scope: CoroutineScope,
    private val enabled: () -> Boolean,
    private val suspended: () -> Boolean,
    private val foregroundPackage: () -> String?,
    private val engineBusy: () -> Boolean,
    private val turbo: () -> Boolean,
    private val autoCloseMs: Long = AUTO_CLOSE_MS,
    private val onChatAccepted: (IncomingChat) -> Unit = {},
    /** Se llama cuando termina cada petición al sugeridor (para reprogramar la liberación del modelo). */
    private val onSuggestionFinished: () -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    private val pollMs: Long = RULES_POLL_MS,
    private val queueMaxAgeMs: Long = QUEUE_MAX_AGE_MS
) {
    private enum class Phase { CARD, LISTENING, CONFIRMING, SENDING }

    private inner class Session(var chat: IncomingChat) : ReplyCardCallbacks {
        var phase = Phase.CARD
        var lastState: ReplyCardState? = null
        /** Llegó un mensaje nuevo mientras se confirmaba o escuchaba: al volver se piensa de nuevo. */
        var stale = false
        var thinkJob: Job? = null
        var timerJob: Job? = null
        var workJob: Job? = null
        var watchJob: Job? = null

        override fun onReplyChosen(text: String) {
            if (current === this) chooseReply(this, text)
        }

        override fun onVoiceReply() {
            if (current === this) startVoice(this)
        }

        override fun onDismiss() {
            if (current === this && phase != Phase.SENDING && phase != Phase.CONFIRMING) close()
        }
    }

    private var current: Session? = null
    private class Queued(val chat: IncomingChat, val atMs: Long)

    private val queue = LinkedHashMap<String, Queued>()

    /** true mientras hay una tarjeta, confirmación, escucha o envío en curso. */
    val isActive: Boolean get() = current != null

    private var collectors: Job? = null

    fun start() {
        if (collectors != null) return
        collectors = scope.launch {
            launch { source.chats.collect { guarded("onChat") { onChat(it) } } }
            launch { source.dismissed.collect { guarded("onDismissed") { onDismissed(it) } } }
        }
    }

    /** Una excepción en el manejo de un evento no debe matar el proceso ni detener la recolección. */
    private inline fun guarded(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e("Respuestas: falló %s (%s)", what, e::class.simpleName)
        }
    }

    fun stop() {
        collectors?.cancel()
        collectors = null
        current?.let { s ->
            cancelJobs(s)
            if (s.phase == Phase.CONFIRMING) dialogs.hideConfirmation()
            card.hideReplyCard()
        }
        current = null
        queue.clear()
    }

    /**
     * Cierra lo que haya (tarjeta, escucha, confirmación) y vacía la fila: la persona o el motor pasan
     * a ocupar la pantalla y los chats en espera ya no son oportunos (la notificación sigue ahí).
     * Un envío en curso no se interrumpe: termina y muestra su banner.
     */
    fun abort() {
        queue.clear()
        val s = current ?: return
        if (s.phase != Phase.SENDING) close(advance = false)
    }

    // ── Entrada ───────────────────────────────────────────────────────────────

    private fun canShow(chat: IncomingChat): Boolean =
        enabled() && !suspended() && !chat.isGroup && !engineBusy() &&
            foregroundPackage() != chat.appPackage

    private fun onChat(chat: IncomingChat) {
        if (!canShow(chat)) {
            queue.remove(chat.key)
            Timber.d("Respuestas: tarjeta omitida para %s", chat.appPackage)
            // Un mensaje no mostrable de la conversación visible: la tarjeta ya no corresponde.
            current?.let { if (it.chat.key == chat.key && it.phase != Phase.SENDING) close() }
            return
        }
        val s = current
        when {
            s == null -> open(chat)
            s.chat.key == chat.key -> updateCurrent(s, chat)
            else -> {
                queue.remove(chat.key) // solo el más reciente por conversación, al final de la fila
                queue[chat.key] = Queued(chat, clock())
            }
        }
    }

    private fun updateCurrent(s: Session, chat: IncomingChat) {
        when (s.phase) {
            Phase.SENDING -> Unit
            Phase.CARD -> {
                s.chat = chat
                s.thinkJob?.cancel()
                think(s)
            }
            Phase.CONFIRMING, Phase.LISTENING -> {
                s.chat = chat
                s.stale = true
            }
        }
    }

    private fun onDismissed(key: String) {
        queue.remove(key)
        val s = current ?: return
        if (s.chat.key != key) return
        // WhatsApp reemplaza la notificación al responder: se ignora al confirmar o enviar.
        if (s.phase == Phase.CARD || s.phase == Phase.LISTENING) close()
    }

    // ── Tarjeta ───────────────────────────────────────────────────────────────

    private fun open(chat: IncomingChat) {
        val s = Session(chat)
        current = s
        onChatAccepted(chat)
        watchRules(s)
        think(s)
    }

    /** Reevalúa cada [pollMs] las reglas de no mostrar; si dejan de cumplirse, cierra (salvo enviando). */
    private fun watchRules(s: Session) {
        s.watchJob = scope.launch {
            while (true) {
                delay(pollMs)
                if (current !== s) return@launch
                try {
                    if (s.phase != Phase.SENDING && !canShow(s.chat)) {
                        Timber.d("Respuestas: se cierra la tarjeta (reglas)")
                        close()
                        return@launch
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e("Respuestas: falló la revisión de reglas (%s)", e::class.simpleName)
                }
            }
        }
    }

    private fun show(s: Session, state: ReplyCardState) {
        s.lastState = state
        card.showReplyCard(state, s)
        restartTimer(s)
    }

    private fun think(s: Session) {
        s.stale = false
        show(s, ReplyCardState.Thinking(s.chat))
        val asked = s.chat
        s.thinkJob = scope.launch {
            val replies = try {
                suggester.suggest(asked).also { onSuggestionFinished() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w("Respuestas: falló el sugeridor (%s)", e::class.simpleName)
                null
            }
            if (current !== s || s.phase != Phase.CARD) return@launch
            show(
                s,
                if (replies.isNullOrEmpty()) ReplyCardState.NoSuggestions(asked, ReplyCoordinatorTexts.NO_SUGGESTIONS)
                else ReplyCardState.Ready(asked, replies)
            )
        }
    }

    /** Vuelve a mostrar la tarjeta tras cancelar la confirmación o la voz. */
    private fun restoreCard(s: Session, noSuggestionsReason: String? = null) {
        s.phase = Phase.CARD
        val last = s.lastState
        when {
            s.stale -> think(s)
            last is ReplyCardState.Ready -> show(s, last)
            last is ReplyCardState.NoSuggestions ->
                show(s, noSuggestionsReason?.let { last.copy(reason = it) } ?: last)
            // Aún pensando (o sin estado): se piensa de nuevo.
            noSuggestionsReason != null -> show(s, ReplyCardState.NoSuggestions(s.chat, noSuggestionsReason))
            else -> think(s)
        }
    }

    private fun restartTimer(s: Session) {
        s.timerJob?.cancel()
        s.timerJob = scope.launch {
            delay(autoCloseMs)
            // También en confirmación y escucha: si la ventana se perdió, no queda atascado.
            if (current === s && s.phase != Phase.SENDING) close()
        }
    }

    private fun cancelJobs(s: Session) {
        s.thinkJob?.cancel()
        s.timerJob?.cancel()
        s.workJob?.cancel()
        s.watchJob?.cancel()
    }

    private fun close(advance: Boolean = true) {
        val s = current ?: return
        cancelJobs(s)
        if (s.phase == Phase.CONFIRMING) dialogs.hideConfirmation()
        card.hideReplyCard()
        current = null
        if (advance) openNext()
    }

    private fun openNext() {
        while (queue.isNotEmpty()) {
            val key = queue.keys.first()
            val queued = queue.remove(key) ?: continue
            val chat = queued.chat
            if (clock() - queued.atMs <= queueMaxAgeMs && canShow(chat)) {
                open(chat)
                return
            }
        }
    }

    // ── Elegir, confirmar, enviar ─────────────────────────────────────────────

    private fun chooseReply(s: Session, text: String) {
        if (s.phase != Phase.CARD) return
        s.thinkJob?.cancel()
        proceedWithText(s, text, forceConfirm = false)
    }

    private fun proceedWithText(s: Session, text: String, forceConfirm: Boolean) {
        // Con voz siempre se confirma: el reconocimiento puede equivocarse, ni siquiera en turbo.
        if (turbo() && !forceConfirm) {
            send(s, text)
            return
        }
        s.phase = Phase.CONFIRMING
        restartTimer(s) // si la confirmación se pierde o se ignora, se cierra a los 60 s
        card.hideReplyCard()
        dialogs.confirmSend(ReplyCoordinatorTexts.confirmation(s.chat.contactName, text)) { approved ->
            if (current !== s || s.phase != Phase.CONFIRMING) return@confirmSend
            if (approved) send(s, text) else restoreCard(s)
        }
    }

    private fun send(s: Session, text: String) {
        s.phase = Phase.SENDING
        s.timerJob?.cancel()
        val chat = s.chat
        card.showReplyCard(ReplyCardState.Sending(chat, text), s)
        s.workJob = scope.launch {
            val ok = try {
                sender.send(chat, text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w("Respuestas: falló el envío (%s)", e::class.simpleName)
                false
            }
            if (current !== s) return@launch
            s.workJob = null // close() cancela los trabajos y este es uno de ellos
            close()
            dialogs.showResult(
                if (ok) ResultBanner(ReplyCoordinatorTexts.sent(chat.contactName), BannerKind.SUCCESS)
                else ResultBanner(ReplyCoordinatorTexts.sendFailed(chat.contactName, chat.appLabel), BannerKind.ERROR, errorHint = null)
            )
        }
    }

    // ── Voz ───────────────────────────────────────────────────────────────────

    private fun startVoice(s: Session) {
        if (s.phase != Phase.CARD) return
        s.thinkJob?.cancel()
        s.phase = Phase.LISTENING
        card.showReplyCard(ReplyCardState.Listening(s.chat), s)
        restartTimer(s)
        s.workJob = scope.launch {
            val result = try {
                dialogs.listen()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w("Respuestas: falló la voz (%s)", e::class.simpleName)
                VoiceResult.NotUnderstood
            }
            if (current !== s || s.phase != Phase.LISTENING) return@launch
            when (result) {
                is VoiceResult.Heard ->
                    if (result.text.isBlank()) notUnderstood(s) else proceedWithText(s, result.text.trim(), forceConfirm = true)
                VoiceResult.NotUnderstood -> notUnderstood(s)
                VoiceResult.MicUnavailable -> {
                    restoreCard(s, ReplyCoordinatorTexts.MIC_UNAVAILABLE)
                    // Si se siguen mostrando respuestas, el motivo se dice con un aviso.
                    if (s.lastState is ReplyCardState.Ready) {
                        dialogs.showResult(ResultBanner(ReplyCoordinatorTexts.MIC_UNAVAILABLE, BannerKind.ERROR, errorHint = null))
                    }
                }
            }
        }
    }

    private fun notUnderstood(s: Session) =
        restoreCard(s, ReplyCoordinatorTexts.NOT_UNDERSTOOD.takeIf { s.lastState !is ReplyCardState.Ready })

    companion object {
        const val AUTO_CLOSE_MS = 60_000L
        const val RULES_POLL_MS = 500L
        const val QUEUE_MAX_AGE_MS = 2 * 60_000L
    }
}
