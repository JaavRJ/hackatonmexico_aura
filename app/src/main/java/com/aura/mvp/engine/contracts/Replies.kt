package com.aura.mvp.engine.contracts

import kotlinx.coroutines.flow.Flow

// ── Fase 5: respuestas sugeridas desde cualquier app ──────────────────────────────────────────
// La persona está en otra app (Instagram, YouTube…), le llega un mensaje de WhatsApp y AURA le
// muestra una tarjeta con 3 respuestas. El envío usa la acción «Responder» de la propia
// notificación (RemoteInput): no se navega por la app de mensajería.

/** Un mensaje de la conversación, tal como viene en la notificación (MessagingStyle). */
data class ChatMessage(
    val sender: String,
    val text: String,
    val fromMe: Boolean,
    val timeMs: Long
)

/**
 * Conversación con al menos un mensaje entrante sin responder y una acción de respuesta disponible.
 * Nunca se registra su contenido en logs (solo [appPackage] y el número de mensajes).
 *
 * @param key identificador estable de la conversación (clave de la notificación o shortcut id).
 * @param messages últimos mensajes en orden cronológico (máx. 6); el último es entrante.
 */
data class IncomingChat(
    val key: String,
    val appPackage: String,
    val appLabel: String,
    val contactName: String,
    val isGroup: Boolean,
    val messages: List<ChatMessage>,
    val postedAtMs: Long
) {
    val lastIncoming: ChatMessage get() = messages.last { !it.fromMe }
}

/** Fuente de conversaciones entrantes (la implementa el NotificationListenerService). */
interface IncomingChatSource {
    /** Emite cada mensaje nuevo que se puede responder; una conversación actualizada se vuelve a emitir. */
    val chats: Flow<IncomingChat>

    /** La notificación de [key] desapareció (la persona la leyó o respondió en otro lado). */
    val dismissed: Flow<String>

    /** true si la persona dio acceso a las notificaciones. */
    fun hasAccess(): Boolean
}

/** Envía por la acción «Responder» de la notificación. */
fun interface ReplySender {
    /** @return true si la app de mensajería aceptó el envío. Nunca lanza salvo CancellationException. */
    suspend fun send(chat: IncomingChat, text: String): Boolean
}

/**
 * Propone respuestas. Contrato de salida: exactamente 3 textos distintos, no vacíos, ≤ 100 caracteres,
 * en primera persona y en el idioma del chat; o null si no pudo (modelo no listo, sin red, salida inválida).
 * Nunca lanza salvo CancellationException.
 */
interface ReplySuggester {
    val isLocal: Boolean
    suspend fun suggest(chat: IncomingChat): List<String>?
}

/** Lo que dibuja la tarjeta. Lo produce el coordinador (Ola B) y lo consume [ReplyCardHost]. */
sealed interface ReplyCardState {
    val chat: IncomingChat

    /** Tarjeta visible con el mensaje; las respuestas todavía se están pensando. */
    data class Thinking(override val chat: IncomingChat) : ReplyCardState

    data class Ready(override val chat: IncomingChat, val replies: List<String>) : ReplyCardState

    /** No hubo sugerencias: solo «Con mi voz» y «Ahora no». [reason] es un texto para la persona. */
    data class NoSuggestions(override val chat: IncomingChat, val reason: String) : ReplyCardState

    data class Listening(override val chat: IncomingChat) : ReplyCardState
    data class Sending(override val chat: IncomingChat, val text: String) : ReplyCardState
}

interface ReplyCardCallbacks {
    fun onReplyChosen(text: String)
    fun onVoiceReply()
    fun onDismiss()
}

/** Ventana flotante de la tarjeta (Compose, mismo estilo que confirmación y banner). */
interface ReplyCardHost {
    fun showReplyCard(state: ReplyCardState, callbacks: ReplyCardCallbacks)
    fun hideReplyCard()
}
