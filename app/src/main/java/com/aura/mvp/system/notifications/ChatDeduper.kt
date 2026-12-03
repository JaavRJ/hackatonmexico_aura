package com.aura.mvp.system.notifications

import com.aura.mvp.engine.contracts.IncomingChat

/**
 * Evita re-emitir una conversación cuando el último mensaje entrante (texto y hora) es el mismo
 * que ya se emitió para esa key (WhatsApp republica la notificación al actualizarla).
 */
class ChatDeduper {
    private val last = HashMap<String, Pair<String, Long>>()

    /** @return true si [chat] trae un mensaje entrante nuevo (y lo recuerda). */
    @Synchronized
    fun shouldEmit(chat: IncomingChat): Boolean {
        val m = chat.lastIncoming
        val sig = m.text to m.timeMs
        if (last[chat.key] == sig) return false
        last[chat.key] = sig
        return true
    }

    @Synchronized
    fun forget(key: String) {
        last.remove(key)
    }

    @Synchronized
    fun clear() = last.clear()
}
