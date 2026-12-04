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
    fun readyAnnouncement(count: Int) = if (count == 1) "Hay 1 respuesta sugerida" else "Hay $count respuestas sugeridas"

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

    /** Orden de lectura de TalkBack (el botón Cerrar va al final). */
    fun readingOrder(state: ReplyCardState): List<String> = buildList {
        add("mensaje")
        val sec = sections(state)
        if (sec.thinking) add("pensando")
        if (sec.listening) add("escuchando")
        if (sec.sending) add("enviando")
        if (sec.reason) add("motivo")
        if (state is ReplyCardState.Ready) repeat(state.replies.size) { add("respuesta") }
        if (sec.footer) { add("voz"); add("ahora_no") }
        add("cerrar")
    }

    /** Anuncio al cambiar de estado, o null si no hay nada que decir. */
    fun transitionAnnouncement(previous: ReplyCardState?, current: ReplyCardState): String? = when {
        current is ReplyCardState.Ready && previous !is ReplyCardState.Ready ->
            ReplyCardTexts.readyAnnouncement(current.replies.size)
        else -> null
    }
}
