package com.aura.mvp.ui.overlay

import com.aura.mvp.engine.contracts.ChatMessage
import com.aura.mvp.engine.contracts.ReplyCardState
import com.aura.mvp.engine.fakes.sampleChat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReplyCardModelTest {
    private val chat = sampleChat()
    private val replies = listOf("a", "b", "c")

    @Test fun inicialNormalYEnMayuscula() = assertEquals("L", ReplyCardModel.initial("laura"))
    @Test fun inicialVaciaOEspacios() {
        assertEquals("?", ReplyCardModel.initial(""))
        assertEquals("?", ReplyCardModel.initial("   "))
    }
    @Test fun inicialConParentesis() = assertEquals("L", ReplyCardModel.initial("(Laura) hija"))
    @Test fun inicialConEmoji() {
        assertEquals("M", ReplyCardModel.initial("\uD83D\uDE00 Mamá"))
        assertEquals("?", ReplyCardModel.initial("\uD83D\uDE00"))
    }
    @Test fun inicialConAcento() = assertEquals("Á", ReplyCardModel.initial("álvaro"))

    @Test fun seccionesPorEstado() {
        val t = ReplyCardModel.sections(ReplyCardState.Thinking(chat))
        assertTrue(t.thinking && t.footer && !t.replies)
        val r = ReplyCardModel.sections(ReplyCardState.Ready(chat, replies))
        assertTrue(r.replies && r.footer && !r.thinking)
        val n = ReplyCardModel.sections(ReplyCardState.NoSuggestions(chat, "x"))
        assertTrue(n.reason && n.footer && !n.replies)
        val l = ReplyCardModel.sections(ReplyCardState.Listening(chat))
        assertTrue(l.listening && !l.footer)
        val s = ReplyCardModel.sections(ReplyCardState.Sending(chat, "hola"))
        assertTrue(s.sending && !s.footer)
    }

    @Test fun anuncioInicial() {
        assertEquals(
            "Mensaje de Laura (hija) en WhatsApp: ¿Cómo sigues hoy?",
            ReplyCardModel.announcement(ReplyCardState.Thinking(chat))
        )
    }

    @Test fun muestraSoloUltimosDosEntrantesSeguidos() {
        val msgs = listOf(
            ChatMessage("L", "uno", false, 1), ChatMessage("Yo", "mio", true, 2),
            ChatMessage("L", "dos", false, 3), ChatMessage("L", "tres", false, 4),
            ChatMessage("L", "cuatro", false, 5)
        )
        assertEquals(listOf("tres", "cuatro"), ReplyCardModel.incomingToShow(msgs).map { it.text })
        assertEquals(listOf("uno"), ReplyCardModel.incomingToShow(msgs.take(1)).map { it.text })
    }

    @Test fun anuncioDeTransicion() {
        val thinking = ReplyCardState.Thinking(chat)
        val ready = ReplyCardState.Ready(chat, replies)
        assertEquals("Hay 3 respuestas sugeridas", ReplyCardModel.transitionAnnouncement(thinking, ready))
        assertNull(ReplyCardModel.transitionAnnouncement(ready, ready.copy(replies = listOf("x", "y", "z"))))
        assertNull(ReplyCardModel.transitionAnnouncement(null, thinking))
        assertFalse(ReplyCardTexts.readyAnnouncement(2).isBlank())
    }

    @Test fun ordenDeLecturaTerminaEnCerrar() {
        assertEquals(
            listOf("mensaje", "respuesta", "respuesta", "respuesta", "voz", "ahora_no", "cerrar"),
            ReplyCardModel.readingOrder(ReplyCardState.Ready(chat, replies))
        )
        assertEquals("cerrar", ReplyCardModel.readingOrder(ReplyCardState.Sending(chat, "x")).last())
    }
}
