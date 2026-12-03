package com.aura.mvp.system.notifications

import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.aura.mvp.engine.contracts.IncomingChat
import com.aura.mvp.engine.contracts.IncomingChatSource
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap

/** Quién sabe qué acción de respuesta corresponde a una conversación. */
fun interface ReplyActionStore {
    fun actionFor(chatKey: String): NotificationCompat.Action?
}

/**
 * Instancia compartida de [IncomingChatSource]: el servicio la alimenta y la app la consume
 * (`ChatNotifications.chats`). Llamar a [init] una vez con el contexto de aplicación para que
 * [hasAccess] funcione antes de que el servicio exista.
 */
object ChatNotifications : IncomingChatSource, ReplyActionStore {
    override val chats = MutableSharedFlow<IncomingChat>(
        extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val dismissed = MutableSharedFlow<String>(
        extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    @Volatile private var appContext: Context? = null

    /** chatKey -> acción de respuesta más reciente. */
    private val actions = ConcurrentHashMap<String, NotificationCompat.Action>()

    /** sbn.key -> chatKey, para saber qué conversación desapareció en onNotificationRemoved. */
    private val sbnToChat = ConcurrentHashMap<String, String>()

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    override fun hasAccess(): Boolean {
        val ctx = appContext ?: return false
        return hasAccess(ctx)
    }

    fun hasAccess(context: Context): Boolean =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    override fun actionFor(chatKey: String): NotificationCompat.Action? = actions[chatKey]

    internal fun onChat(sbnKey: String, chat: IncomingChat, action: NotificationCompat.Action) {
        actions[chat.key] = action
        sbnToChat[sbnKey] = chat.key
        chats.tryEmit(chat)
    }

    /** @return true si esa notificación tenía una conversación registrada (y se emitió `dismissed`). */
    internal fun onGone(sbnKey: String): Boolean {
        val chatKey = sbnToChat.remove(sbnKey) ?: return false
        if (sbnToChat.values.none { it == chatKey }) actions.remove(chatKey)
        dismissed.tryEmit(chatKey)
        return true
    }

    internal fun clear() {
        actions.clear()
        sbnToChat.clear()
    }
}

/**
 * Lee notificaciones de mensajería y las publica en [ChatNotifications]. Nunca registra textos ni
 * nombres: solo el paquete y el número de mensajes.
 */
class AuraNotificationListener : NotificationListenerService() {

    override fun onCreate() {
        super.onCreate()
        ChatNotifications.init(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in ChatNotificationParser.SUPPORTED_APPS) return
        try {
            val raw = NotificationExtractor.toRaw(sbn)
            val chat = ChatNotificationParser.parse(raw, appLabel(sbn.packageName))
            val action = NotificationExtractor.findReplyAction(sbn.notification)
            if (chat != null && action != null) {
                Timber.d("Chat entrante de %s (%d mensajes)", chat.appPackage, chat.messages.size)
                ChatNotifications.onChat(sbn.key, chat, action)
            } else if (ChatNotifications.onGone(sbn.key)) {
                // La notificación cambió y ya no es respondible (p. ej. el último mensaje es mío).
                Timber.d("Chat de %s ya no es respondible", sbn.packageName)
            }
        } catch (e: Exception) {
            Timber.w(e, "No se pudo leer la notificación de %s", sbn.packageName)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (ChatNotifications.onGone(sbn.key)) Timber.d("Chat de %s descartado", sbn.packageName)
    }

    override fun onListenerDisconnected() {
        ChatNotifications.clear()
        super.onListenerDisconnected()
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        ChatNotificationParser.SUPPORTED_APPS[pkg] ?: pkg
    }
}
