package com.aura.mvp.system.notifications

import android.app.Notification
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat

/** Capa Android delgada: de `StatusBarNotification` a [RawChatNotification] y a su acción de respuesta. */
internal object NotificationExtractor {

    fun toRaw(sbn: StatusBarNotification): RawChatNotification {
        val n = sbn.notification
        val extras = n.extras
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val user = style?.user

        val messages = style?.messages.orEmpty().mapNotNull { m ->
            val text = m.text?.toString() ?: return@mapNotNull null
            val person = m.person
            // Propio: sin remitente, o la misma Person (key o nombre) que el usuario del estilo.
            val fromMe = person == null ||
                (user?.key != null && person.key == user.key) ||
                (user?.name != null && person.name == user.name)
            RawChatMessage(person?.name?.toString(), text, m.timestamp, fromMe)
        }

        val title = style?.conversationTitle?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

        return RawChatNotification(
            packageName = sbn.packageName,
            shortcutId = NotificationCompat.getShortcutId(n),
            isGroupSummary = (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            title = title,
            isGroupConversation = style?.isGroupConversation ?: false,
            messages = messages,
            hasTextReplyAction = findReplyAction(n) != null,
            postTimeMs = sbn.postTime,
            contentText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        )
    }

    /** La acción «Responder»: preferimos la de semántica REPLY; si no, la primera con texto libre. */
    fun findReplyAction(n: Notification): NotificationCompat.Action? {
        val withFreeText = (0 until NotificationCompat.getActionCount(n))
            .mapNotNull { NotificationCompat.getAction(n, it) }
            .filter { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
        return withFreeText.firstOrNull { it.semanticAction == NotificationCompat.Action.SEMANTIC_ACTION_REPLY }
            ?: withFreeText.firstOrNull()
    }
}
