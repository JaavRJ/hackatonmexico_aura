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

    /** Escucha una frase. Devuelve null si no se entendió. Al cancelarse la corrutina debe apagar el micrófono. */
    suspend fun listen(): String?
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
    private val onChatAccepted: (IncomingChat) -> Unit = {}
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
    private val queue = LinkedHashMap<String, IncomingChat>()
    private var collectors: Job? = null

    fun start() {
        if (collectors != null) return
        collectors = scope.launch {
            launch { source.chats.collect { onChat(it) } }
            launch { source.dismissed.collect { onDismissed(it) } }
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

    // ── Entrada ───────────────────────────────────────────────────────────────

    private fun canShow(chat: IncomingChat): Boolean =
        enabled() && !suspended() && !chat.isGroup && !engineBusy() &&
            foregroundPackage() != chat.appPackage

    private fun onChat(chat: IncomingChat) {
        if (!canShow(chat)) {
            queue.remove(chat.key)
            Timber.d("Respuestas: tarjeta omitida para %s", chat.appPackage)
            return
        }
        val s = current
        when {
            s == null -> open(chat)
            s.chat.key == chat.key -> updateCurrent(s, chat)
            else -> {
                queue.remove(chat.key) // solo el más reciente por conversación, al final de la fila
                queue[chat.key] = chat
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
        think(s)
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
                suggester.suggest(asked)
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
            if (current === s && s.phase != Phase.SENDING && s.phase != Phase.CONFIRMING) close()
        }
    }

    private fun cancelJobs(s: Session) {
        s.thinkJob?.cancel()
        s.timerJob?.cancel()
        s.workJob?.cancel()
    }

    private fun close() {
        val s = current ?: return
        cancelJobs(s)
        if (s.phase == Phase.CONFIRMING) dialogs.hideConfirmation()
        card.hideReplyCard()
        current = null
        openNext()
    }

    private fun openNext() {
        while (queue.isNotEmpty()) {
            val key = queue.keys.first()
            val chat = queue.remove(key) ?: continue
            if (canShow(chat)) {
                open(chat)
                return
            }
        }
    }

    // ── Elegir, confirmar, enviar ─────────────────────────────────────────────

    private fun chooseReply(s: Session, text: String) {
        if (s.phase != Phase.CARD) return
        s.thinkJob?.cancel()
        s.timerJob?.cancel()
        proceedWithText(s, text)
    }

    private fun proceedWithText(s: Session, text: String) {
        if (turbo()) {
            send(s, text)
            return
        }
        s.phase = Phase.CONFIRMING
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
            val heard = try {
                dialogs.listen()?.trim()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w("Respuestas: falló la voz (%s)", e::class.simpleName)
                null
            }
            if (current !== s || s.phase != Phase.LISTENING) return@launch
            if (heard.isNullOrEmpty()) restoreCard(s, ReplyCoordinatorTexts.NOT_UNDERSTOOD.takeIf { s.lastState !is ReplyCardState.Ready })
            else proceedWithText(s, heard)
        }
    }

    companion object {
        const val AUTO_CLOSE_MS = 60_000L
    }
}
