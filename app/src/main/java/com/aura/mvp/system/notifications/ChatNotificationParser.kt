package com.aura.mvp.system.notifications

import com.aura.mvp.engine.contracts.ChatMessage
import com.aura.mvp.engine.contracts.IncomingChat

/** Un mensaje de la notificación ya extraído de `MessagingStyle` (sin clases de Android). */
data class RawChatMessage(
    /** Nombre de quien lo envió; null si el mensaje es propio o la notificación no lo dice. */
    val sender: String?,
    val text: String,
    val timeMs: Long,
    val fromMe: Boolean
)

/**
 * Lo que la capa Android ([NotificationExtractor]) lee de una `StatusBarNotification`.
 * Es un data class plano para poder probar el parser en JVM sin Robolectric.
 *
 * @param messages vacío si la notificación no trae `MessagingStyle`.
 * @param title `conversationTitle` o, sin MessagingStyle, `EXTRA_TITLE`.
 * @param contentText `EXTRA_TEXT`: respaldo cuando no hay `MessagingStyle`.
 */
data class RawChatNotification(
    val packageName: String,
    val shortcutId: String?,
    val isGroupSummary: Boolean,
    val title: String?,
    /** `conversationTitle` del MessagingStyle (null en un 1:1 típico; en grupos es el nombre del grupo). */
    val conversationTitle: String?,
    val isGroupConversation: Boolean,
    val messages: List<RawChatMessage>,
    val hasTextReplyAction: Boolean,
    val postTimeMs: Long,
    val contentText: String?
)

/** Lógica pura: decide si una notificación es un chat individual al que se puede responder. */
object ChatNotificationParser {

    /** Apps de v1 con su nombre de respaldo (el listener usa antes el nombre real del sistema). */
    val SUPPORTED_APPS: Map<String, String> = mapOf(
        "com.whatsapp" to "WhatsApp",
        "com.whatsapp.w4b" to "WhatsApp Business",
        "org.telegram.messenger" to "Telegram",
        "com.google.android.apps.messaging" to "Mensajes"
    )

    const val MAX_MESSAGES = 6

    /** «3 mensajes nuevos», «2 new messages», «5 mensajes de 2 chats»: avisos de resumen, no mensajes. */
    private val SUMMARY_TEXT = Regex(
        """^\d+\s+((nuevos?|new)\s+)?(mensajes?|messages?)(\s+(nuevos?|new))?""" +
            """(\s+(de|from)\s+\d+\s+(chats?|conversaciones?|conversations?))?\.?$""",
        RegexOption.IGNORE_CASE
    )

    fun isSummaryText(text: String): Boolean = SUMMARY_TEXT.matches(text.trim())

    /**
     * Clave estable de la conversación: `paquete:shortcutId` si la notificación trae shortcutId
     * (WhatsApp y Mensajes lo ponen por conversación); si no, `paquete:título`.
     * Dos notificaciones de la misma conversación dan la misma clave aunque cambie su contenido.
     */
    fun conversationKey(raw: RawChatNotification): String =
        raw.packageName + ":" + (raw.shortcutId?.takeIf { it.isNotBlank() } ?: raw.title.orEmpty())

    /**
     * Grupo si Android lo dice, si hay ≥ 2 remitentes entrantes distintos (en todo el historial,
     * antes de recortar) o si la notificación trae `conversationTitle` distinto del remitente de los
     * entrantes (en un 1:1 el título, si existe, es el propio contacto).
     */
    private fun looksLikeGroup(raw: RawChatNotification, messages: List<RawChatMessage>): Boolean {
        if (raw.isGroupConversation) return true
        val senders = messages.filter { !it.fromMe }.mapNotNull { it.sender?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .distinctBy { it.lowercase() }
        if (senders.size >= 2) return true
        val convo = raw.conversationTitle?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return senders.any { !it.equals(convo, ignoreCase = true) }
    }

    fun parse(raw: RawChatNotification, appLabel: String): IncomingChat? {
        if (raw.packageName !in SUPPORTED_APPS) return null
        if (raw.isGroupSummary || raw.isGroupConversation) return null
        if (!raw.hasTextReplyAction) return null

        val source = if (raw.messages.isNotEmpty()) {
            raw.messages
        } else {
            // Sin MessagingStyle: un único mensaje entrante con título y texto de la notificación.
            val text = raw.contentText
            if (text.isNullOrBlank() || raw.title.isNullOrBlank()) return null
            listOf(RawChatMessage(raw.title, text, raw.postTimeMs, fromMe = false))
        }

        val valid = source.filter { it.text.isNotBlank() && !isSummaryText(it.text) }
        if (looksLikeGroup(raw, valid)) return null

        val messages = valid
            .takeLast(MAX_MESSAGES)
            .map { ChatMessage(it.sender ?: if (it.fromMe) "Yo" else "", it.text, it.fromMe, it.timeMs) }
        if (messages.isEmpty() || messages.last().fromMe) return null

        val lastIncomingSender = messages.last { !it.fromMe }.sender
        val contact = raw.title?.takeIf { it.isNotBlank() } ?: lastIncomingSender.takeIf { it.isNotBlank() }
            ?: return null

        return IncomingChat(
            key = conversationKey(raw),
            appPackage = raw.packageName,
            appLabel = appLabel,
            contactName = contact,
            isGroup = false,
            messages = messages,
            postedAtMs = raw.postTimeMs
        )
    }
}
