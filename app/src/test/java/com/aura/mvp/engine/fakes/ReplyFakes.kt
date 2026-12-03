package com.aura.mvp.engine.fakes

import com.aura.mvp.engine.contracts.ChatMessage
import com.aura.mvp.engine.contracts.IncomingChat
import com.aura.mvp.engine.contracts.IncomingChatSource
import com.aura.mvp.engine.contracts.ReplyCardCallbacks
import com.aura.mvp.engine.contracts.ReplyCardHost
import com.aura.mvp.engine.contracts.ReplyCardState
import com.aura.mvp.engine.contracts.ReplySender
import com.aura.mvp.engine.contracts.ReplySuggester
import kotlinx.coroutines.flow.MutableSharedFlow

/** Fakes compartidos de la Fase 5 (contratos de engine/contracts/Replies.kt). */

fun sampleChat(
    key: String = "whatsapp:laura",
    contact: String = "Laura (hija)",
    last: String = "¿Cómo sigues hoy?",
    isGroup: Boolean = false
) = IncomingChat(
    key = key,
    appPackage = "com.whatsapp",
    appLabel = "WhatsApp",
    contactName = contact,
    isGroup = isGroup,
    messages = listOf(
        ChatMessage("Laura", "Buenos días mamá, ya llegué a la oficina.", fromMe = false, timeMs = 1_000),
        ChatMessage("Yo", "Qué bueno hija, avísame cuando salgas.", fromMe = true, timeMs = 2_000),
        ChatMessage("Laura", last, fromMe = false, timeMs = 3_000)
    ),
    postedAtMs = 3_000
)

class FakeIncomingChatSource(var access: Boolean = true) : IncomingChatSource {
    override val chats = MutableSharedFlow<IncomingChat>(extraBufferCapacity = 16)
    override val dismissed = MutableSharedFlow<String>(extraBufferCapacity = 16)
    override fun hasAccess(): Boolean = access
}

class FakeReplySender(var result: Boolean = true) : ReplySender {
    val sent = mutableListOf<Pair<String, String>>()
    override suspend fun send(chat: IncomingChat, text: String): Boolean {
        sent += chat.key to text
        return result
    }
}

class FakeReplySuggester(
    var replies: List<String>? = listOf("Mucho mejor, gracias hija", "Bien, ¿y tú?", "Ahorita te marco"),
    override val isLocal: Boolean = true
) : ReplySuggester {
    val calls = mutableListOf<IncomingChat>()
    override suspend fun suggest(chat: IncomingChat): List<String>? {
        calls += chat
        return replies
    }
}

class FakeReplyCardHost : ReplyCardHost {
    val shown = mutableListOf<ReplyCardState>()
    var callbacks: ReplyCardCallbacks? = null
    var hidden = 0
    val current: ReplyCardState? get() = shown.lastOrNull()?.takeIf { hidden == 0 || shownAfterHide }
    private var shownAfterHide = false

    override fun showReplyCard(state: ReplyCardState, callbacks: ReplyCardCallbacks) {
        shown += state
        this.callbacks = callbacks
        shownAfterHide = true
    }

    override fun hideReplyCard() {
        hidden++
        shownAfterHide = false
    }
}
