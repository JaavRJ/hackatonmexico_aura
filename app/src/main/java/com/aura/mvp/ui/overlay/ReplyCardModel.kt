package com.aura.mvp.ui.overlay

import com.aura.mvp.engine.contracts.ChatMessage
import com.aura.mvp.engine.contracts.ReplyCardState

/** Textos de la tarjeta de respuestas (español de México). */
object ReplyCardTexts {
    const val THINKING = "Pensando respuestas…"
    const val REPLY_HEADER = "Responder:"
    const val LISTENING = "Te escucho…"
    const val SENDING = "Enviando…"
    const val VOICE = "Con mi voz"
    const val NOT_NOW = "Ahora no"
    const val CLOSE = "Cerrar"
    const val READY_ANNOUNCEMENT = "Hay 3 respuestas sugeridas"

    fun incoming(contact: String, app: String, message: String) =
        "Mensaje de $contact en $app: $message"
}

/** Secciones que la tarjeta muestra según el estado. */
data class ReplyCardSections(
    val thinking: Boolean = false,
    val replies: Boolean = false,
    val reason: Boolean = false,
    val listening: Boolean = false,
    val sending: Boolean = false,
    val footer: Boolean = false
)

object ReplyCardModel {
    const val MAX_BUBBLE_LINES = 4
    const val MAX_INCOMING_SHOWN = 2

    fun sections(state: ReplyCardState): ReplyCardSections = when (state) {
        is ReplyCardState.Thinking -> ReplyCardSections(thinking = true, footer = true)
        is ReplyCardState.Ready -> ReplyCardSections(replies = true, footer = true)
        is ReplyCardState.NoSuggestions -> ReplyCardSections(reason = true, footer = true)
        is ReplyCardState.Listening -> ReplyCardSections(listening = true)
        is ReplyCardState.Sending -> ReplyCardSections(sending = true)
    }

    /** Primera letra visible del nombre, en mayúscula; «?» si no hay ninguna letra o dígito. */
    fun initial(contactName: String): String {
        var i = 0
        while (i < contactName.length) {
            val cp = contactName.codePointAt(i)
            if (Character.isLetterOrDigit(cp)) {
                return String(Character.toChars(cp)).uppercase()
            }
            i += Character.charCount(cp)
        }
        return "?"
    }

    /** Últimos mensajes entrantes seguidos (máx. 2), en orden cronológico. */
    fun incomingToShow(messages: List<ChatMessage>): List<ChatMessage> {
        val run = messages.takeLastWhile { !it.fromMe }
        return run.takeLast(MAX_INCOMING_SHOWN)
    }

    /** Lo que TalkBack lee al aparecer la tarjeta. */
    fun announcement(state: ReplyCardState): String {
        val chat = state.chat
        val shown = incomingToShow(chat.messages).joinToString(" ") { it.text }
            .ifBlank { chat.lastIncoming.text }
        return ReplyCardTexts.incoming(chat.contactName, chat.appLabel, shown)
    }

    /** Anuncio al cambiar de estado, o null si no hay nada que decir. */
    fun transitionAnnouncement(previous: ReplyCardState?, current: ReplyCardState): String? = when {
        current is ReplyCardState.Ready && previous !is ReplyCardState.Ready ->
            ReplyCardTexts.READY_ANNOUNCEMENT
        else -> null
    }
}
