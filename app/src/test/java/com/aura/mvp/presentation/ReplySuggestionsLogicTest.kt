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

    @Test fun `la privacidad es honesta y usa los nombres de la pantalla del ayudante`() {
        val all = ReplySuggestionsTexts.PRIVACY_READ + ReplySuggestionsTexts.PRIVACY_WHERE +
            ReplySuggestionsTexts.PRIVACY_SEND + ReplySuggestionsTexts.APPS
        listOf("WhatsApp", "Telegram", "Mensajes", "grupos", "Sin internet", "por internet", "más rápido",
            "nunca sale", "hasta que tú eliges").forEach { assertTrue(all.contains(it), it) }
        assertTrue(ReplySuggestionsTexts.PRIVACY_WHERE.contains("«${LocalModelTexts.CLOUD_AND_PHONE}»"))
        assertTrue(ReplySuggestionsTexts.PRIVACY_WHERE.contains("«${LocalModelTexts.PHONE_ONLY}»"))
        assertFalse(all.contains("siempre te pregunta"))
        listOf("API", "servidor", "modelo", "token").forEach { assertFalse(all.contains(it), it) }
    }

    @Test fun `el permiso se nombra como lo muestra Android`() {
        assertTrue(ReplySuggestionsTexts.EXPLANATION_MISSING.contains("«Acceso a notificaciones»"))
        assertTrue(ReplySuggestionsTexts.REMOVE_HELP.contains("«Acceso a notificaciones»"))
    }
}
