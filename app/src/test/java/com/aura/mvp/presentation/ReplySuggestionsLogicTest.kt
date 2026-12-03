package com.aura.mvp.presentation

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ReplySuggestionsLogicTest {
    @Test fun `sin permiso explica y ofrece dar permiso destacado`() {
        val u = ReplySuggestionsLogic.ui(hasAccess = false, enabled = true)
        assertEquals("Dar permiso", u.permissionButton)
        assertTrue(u.permissionButtonIsPrimary)
        assertEquals(ReplySuggestionsTexts.EXPLANATION_MISSING, u.explanation)
        assertNull(u.removeHelp)
        assertEquals(ReplySuggestionsTexts.PERMISSION_MISSING, u.statusLabel)
    }

    @Test fun `con permiso dice permiso dado y ofrece quitarlo`() {
        val u = ReplySuggestionsLogic.ui(hasAccess = true, enabled = true)
        assertEquals("Permiso dado", u.statusLabel)
        assertEquals("Quitar permiso", u.permissionButton)
        assertFalse(u.permissionButtonIsPrimary)
        assertNull(u.explanation)
        assertNotNull(u.removeHelp)
    }

    @Test fun `la nota del interruptor depende de permiso e interruptor`() {
        assertEquals(ReplySuggestionsTexts.SWITCH_OFF_NOTE, ReplySuggestionsLogic.ui(true, false).switchNote)
        assertEquals(ReplySuggestionsTexts.SWITCH_OFF_NOTE, ReplySuggestionsLogic.ui(false, false).switchNote)
        assertEquals(ReplySuggestionsTexts.SWITCH_ON_NO_PERMISSION_NOTE, ReplySuggestionsLogic.ui(false, true).switchNote)
        assertEquals(ReplySuggestionsTexts.SWITCH_ON_READY_NOTE, ReplySuggestionsLogic.ui(true, true).switchNote)
    }

    @Test fun `la privacidad nombra las apps y no usa tecnicismos`() {
        val all = ReplySuggestionsTexts.PRIVACY + ReplySuggestionsTexts.APPS
        listOf("WhatsApp", "Telegram", "Mensajes", "Solo en el teléfono", "siempre te pregunta", "grupos").forEach {
            assertTrue(all.contains(it), it)
        }
        listOf("API", "notificaciones", "servidor", "modelo", "token").forEach { assertFalse(all.contains(it), it) }
    }
}
