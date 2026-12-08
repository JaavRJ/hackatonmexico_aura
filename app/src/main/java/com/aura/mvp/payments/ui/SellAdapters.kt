package com.aura.mvp.payments.ui

import com.aura.mvp.engine.contracts.IncomingChat
import com.aura.mvp.engine.contracts.ReplySender
import com.aura.mvp.engine.replies.ReplyDialogs
import com.aura.mvp.payments.sell.SellConfirmer
import com.aura.mvp.payments.sell.SellMessenger
import kotlinx.coroutines.suspendCancellableCoroutine
import java.text.Normalizer
import kotlin.coroutines.resume

private fun norm(s: String) =
    Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").trim()

/**
 * [SellMessenger] sobre [ReplySender]: responde en el chat reciente de [buyer] si hay uno; si no, usa [fallback]
 * (p. ej. abrir WhatsApp con el texto listo para enviar).
 */
class ReplySenderSellMessenger(
    private val sender: ReplySender,
    private val findChat: (String) -> IncomingChat?,
    private val fallback: suspend (buyer: String, text: String) -> Boolean,
) : SellMessenger {
    override suspend fun send(buyer: String, text: String): Boolean {
        val chat = findChat(buyer) ?: return fallback(buyer, text)
        return sender.send(chat, text)
    }

    companion object {
        /** Último chat cuyo contacto coincide con [buyer] (sin acentos ni mayúsculas). */
        fun match(chats: Collection<IncomingChat>, buyer: String): IncomingChat? {
            val b = norm(buyer)
            if (b.isEmpty()) return null
            return chats.filter { !it.isGroup && norm(it.contactName).let { n -> n == b || n.startsWith("$b ") || b.startsWith("$n ") } }
                .maxByOrNull { it.postedAtMs }
        }
    }
}

/** [SellConfirmer] sobre [ReplyDialogs.confirmSend] (la misma tarjeta de confirmación de respuestas de AURA). */
class ReplyDialogsSellConfirmer(private val dialogs: ReplyDialogs) : SellConfirmer {
    override suspend fun confirm(question: String): Boolean = suspendCancellableCoroutine { cont ->
        dialogs.confirmSend(question) { if (cont.isActive) cont.resume(it) }
        cont.invokeOnCancellation { dialogs.hideConfirmation() }
    }
}

/** [SellConfirmer] sobre la pantalla de sí/no de pagos dentro de la app. */
class RequestsSellConfirmer(private val requests: PaymentsRequests) : SellConfirmer {
    override suspend fun confirm(question: String): Boolean = requests.confirm(question)
}
