package com.aura.mvp.system.notifications

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatNotificationParserTest {

    private fun msg(text: String, fromMe: Boolean = false, t: Long = 1_000, sender: String? = if (fromMe) null else "Laura") =
        RawChatMessage(sender, text, t, fromMe)

    private fun raw(
        pkg: String = "com.whatsapp",
        shortcut: String? = "laura@s.whatsapp.net",
        summary: Boolean = false,
        title: String? = "Laura (hija)",
        group: Boolean = false,
        messages: List<RawChatMessage> = listOf(
            msg("Buenos días mamá, ya llegué."),
            msg("Qué bueno hija.", fromMe = true, t = 2_000),
            msg("¿Cómo sigues hoy?", t = 3_000)
        ),
        reply: Boolean = true,
        convTitle: String? = null,
        contentText: String? = null
    ) = RawChatNotification(pkg, shortcut, summary, title, convTitle, group, messages, reply, 3_000, contentText)

    private fun parse(r: RawChatNotification) = ChatNotificationParser.parse(r, "WhatsApp")

    @Test fun `chat individual valido de WhatsApp`() {
        val chat = parse(raw())
        assertNotNull(chat)
        chat!!
        assertEquals("Laura (hija)", chat.contactName)
        assertEquals("WhatsApp", chat.appLabel)
        assertEquals("com.whatsapp", chat.appPackage)
        assertFalse(chat.isGroup)
        assertEquals(3, chat.messages.size)
        assertEquals("Yo", chat.messages[1].sender)
        assertTrue(chat.messages[1].fromMe)
        assertEquals("¿Cómo sigues hoy?", chat.lastIncoming.text)
        assertEquals(3_000, chat.postedAtMs)
    }

    @Test fun `grupo descartado`() = assertNull(parse(raw(group = true)))

    @Test fun `resumen descartado`() = assertNull(parse(raw(summary = true)))

    @Test fun `sin RemoteInput descartado`() = assertNull(parse(raw(reply = false)))

    @Test fun `ultimo mensaje propio descartado`() {
        val r = raw(messages = listOf(msg("Hola"), msg("Ya voy", fromMe = true, t = 2_000)))
        assertNull(parse(r))
    }

    @Test fun `app fuera de la lista descartada`() = assertNull(parse(raw(pkg = "com.instagram.android")))

    @Test fun `apps de la lista aceptadas`() {
        for (pkg in ChatNotificationParser.SUPPORTED_APPS.keys) assertNotNull(parse(raw(pkg = pkg)), pkg)
    }

    @Test fun `recorta a los ultimos 6 mensajes`() {
        val many = (1..10).map { msg("m$it", t = it * 1_000L) }
        val chat = parse(raw(messages = many))!!
        assertEquals(6, chat.messages.size)
        assertEquals("m5", chat.messages.first().text)
        assertEquals("m10", chat.messages.last().text)
    }

    @Test fun `key estable entre dos notificaciones de la misma conversacion`() {
        val a = parse(raw())!!
        val b = parse(raw(messages = listOf(msg("Otro mensaje", t = 9_000)), title = "Laura"))!!
        assertEquals(a.key, b.key)
        assertEquals("com.whatsapp:laura@s.whatsapp.net", a.key)
    }

    @Test fun `key usa paquete y titulo sin shortcutId`() {
        val a = parse(raw(shortcut = null))!!
        assertEquals("com.whatsapp:Laura (hija)", a.key)
        val otra = parse(raw(pkg = "org.telegram.messenger", shortcut = null))!!
        assertTrue(a.key != otra.key)
    }

    @Test fun `respaldo con contentText sin MessagingStyle`() {
        val chat = parse(raw(messages = emptyList(), contentText = "¿Vienes a comer?"))!!
        assertEquals(1, chat.messages.size)
        assertEquals("¿Vienes a comer?", chat.lastIncoming.text)
        assertEquals("Laura (hija)", chat.lastIncoming.sender)
    }

    @Test fun `respaldo sin texto descartado`() {
        assertNull(parse(raw(messages = emptyList(), contentText = null)))
        assertNull(parse(raw(messages = emptyList(), contentText = "  ")))
    }

    @Test fun `texto de resumen de mensajes nuevos se ignora`() {
        assertNull(parse(raw(messages = emptyList(), contentText = "3 mensajes nuevos")))
        assertNull(parse(raw(messages = listOf(msg("2 new messages")))))
        assertNull(parse(raw(messages = emptyList(), contentText = "5 mensajes de 2 chats")))
        val chat = parse(raw(messages = listOf(msg("Hola"), msg("3 mensajes nuevos", t = 2_000))))!!
        assertEquals(listOf("Hola"), chat.messages.map { it.text })
    }

    @Test fun `un mensaje real que menciona mensajes no se ignora`() {
        assertFalse(ChatNotificationParser.isSummaryText("3 mensajes tengo sin leer, llámame"))
    }

    @Test fun `grupo por conversationTitle distinto del remitente`() {
        assertNull(parse(raw(convTitle = "Familia", title = "Familia")))
    }

    @Test fun `grupo por dos remitentes entrantes distintos aunque el recorte deje uno`() {
        val many = listOf(msg("hola", sender = "Ana", t = 1)) +
            (2..9).map { msg("m$it", sender = "Laura", t = it * 1_000L) }
        assertNull(parse(raw(messages = many)))
    }

    @Test fun `1 a 1 con conversationTitle igual al contacto sigue pasando`() {
        assertNotNull(parse(raw(convTitle = "Laura", title = "Laura")))
    }

    @Test fun `deduplicacion por ultimo mensaje entrante`() {
        val d = ChatDeduper()
        val a = parse(raw())!!
        assertTrue(d.shouldEmit(a))
        assertFalse(d.shouldEmit(parse(raw())!!))
        val nuevo = parse(raw(messages = listOf(msg("Otro", t = 9_000))))!!
        assertTrue(d.shouldEmit(nuevo))
        d.forget(a.key)
        assertTrue(d.shouldEmit(nuevo))
    }
}
