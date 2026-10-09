package com.aura.mvp.orchestration

import com.aura.mvp.orchestration.agent.*
import com.aura.mvp.system.accessibility.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NavigationRegressionTest {
    @Test fun `chat recipient context takes priority over the message composer`() {
        val screen = ScreenState(nodes = listOf(
            ScreenNode("n0", isEditable = true),
            ScreenNode("n1", text = "Pedro", viewIdResourceName = "com.whatsapp:id/conversation_contact_name")
        ))
        val hint = NavigationContext.describe(screen).orEmpty()
        assertTrue(hint.contains("Pedro"))
        assertTrue(hint.contains("destinatario"))
        assertFalse(hint.contains("Escribe el mensaje"))
    }
    @Test fun `editable fields never imply that a profile or installation is complete`() {
        val screen = ScreenState(nodes = listOf(ScreenNode("n0", text = "Seguidores"), ScreenNode("n1", text = "Abrir")))
        assertNull(NavigationContext.describe(screen))
    }
    @Test fun `scrolling through changed screens is progress`() {
        val guard = NavigationLoopGuard()
        repeat(6) { assertFalse(guard.isStuck(ScreenState(stateHash = "screen-$it"), AgentAction.Scroll(ScrollDirection.DOWN))) }
    }
    @Test fun `third identical attempt on unchanged screen stops a loop`() {
        val guard = NavigationLoopGuard()
        val screen = ScreenState(stateHash = "same")
        assertFalse(guard.isStuck(screen, AgentAction.TapElement("n0")))
        assertFalse(guard.isStuck(screen, AgentAction.TapElement("n0")))
        assertTrue(guard.isStuck(screen, AgentAction.TapElement("n0")))
    }
    @Test fun `three back steps on different screens are legitimate`() {
        val guard = NavigationLoopGuard()
        repeat(3) { assertFalse(guard.isStuck(ScreenState(stateHash = "level-$it"), AgentAction.GoBack)) }
    }
    @Test fun `same labels in separate applications do not cause loop detection`() {
        val guard = NavigationLoopGuard()
        listOf("app.a", "app.b", "app.c").forEach {
            assertFalse(guard.isStuck(ScreenState(activePackage = it, stateHash = "same"), AgentAction.GoBack))
        }
    }
    @Test fun `compound flashlight commands are never reduced to a single setting`() {
        assertNull(LocalIntentResolver.resolve("Enciende la linterna y abre WhatsApp"))
        assertNull(LocalIntentResolver.resolve("Busca Luz en WhatsApp"))
        assertEquals(AgentAction.ToggleSystemSetting(SystemSetting.FLASHLIGHT, false), LocalIntentResolver.resolve("Apaga la linterna"))
        assertEquals(AgentAction.DiagnoseAndLaunchApp("whatsapp"), LocalIntentResolver.resolve("Abre WhatsApp"))
        assertNull(LocalIntentResolver.resolve("Abre WhatsApp y escribe hola"))
        assertNull(LocalIntentResolver.resolve("Pon un video"))
        assertNull(LocalIntentResolver.resolve("Pon música relajante"))
        assertEquals(AgentAction.DiagnoseAndLaunchApp("youtube"), LocalIntentResolver.resolve("Pon YouTube"))
    }
    @Test fun `sensitive targets are blocked and invalid editing targets are rejected`() {
        val sandbox = ActionSandbox()
        assertTrue(sandbox.validate(AgentAction.TapElement("n0"), ScreenNode("n0", text = "Confirmar compra")) is ActionSandbox.ValidationResult.RequiresConfirmation)
        assertTrue(sandbox.validate(AgentAction.TypeText("n0", "Hola"), ScreenNode("n0", text = "Pedro")) is ActionSandbox.ValidationResult.Rejected)
        assertTrue(sandbox.validate(AgentAction.TapElement("n0"), ScreenNode("n0", isEnabled = false)) is ActionSandbox.ValidationResult.Rejected)
        assertTrue(sandbox.validate(AgentAction.TapElement("n0")) is ActionSandbox.ValidationResult.Rejected)
    }
    @Test fun `ambiguous labels are rejected and explicit ids still resolve`() {
        val screen = ScreenState(nodes = listOf(ScreenNode("n0", text = "Buscar"), ScreenNode("n1", text = "Buscar")))
        assertNull(screen.resolveNode("Buscar"))
        assertEquals("n1", screen.resolveNode("1")?.nodeId)
        assertEquals("n0", screen.resolveNode("n0")?.nodeId)
    }
}
