package com.aura.mvp.system.accessibility

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ScreenIdentityTest {
    private val target = ScreenNode("n42", text = "Enviar", className = "Button", isClickable = true,
        windowId = 7, viewIdResourceName = "app:id/send", bounds = listOf(0, 0, 100, 100))

    @Test fun `enumeration changes do not change control identity`() {
        assertTrue(target.matchesControl(target.copy(nodeId = "n0")))
    }
    @Test fun `same index in another window cannot identify the target`() {
        assertFalse(target.matchesControl(target.copy(windowId = 8)))
    }
    @Test fun `changed text resource bounds or enabled state rejects a stale target`() {
        assertFalse(target.matchesControl(target.copy(text = "Eliminar")))
        assertFalse(target.matchesControl(target.copy(viewIdResourceName = "app:id/delete")))
        assertFalse(target.matchesControl(target.copy(bounds = listOf(0, 100, 100, 200))))
        assertFalse(target.matchesControl(target.copy(isEnabled = false)))
    }
    @Test fun `editing and tap capabilities must remain consistent`() {
        assertFalse(target.matchesControl(target.copy(isEditable = true)))
        assertFalse(target.matchesControl(target.copy(isClickable = false)))
    }
}
