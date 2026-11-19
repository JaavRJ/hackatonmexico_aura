package com.aura.mvp.orchestration

import com.aura.mvp.orchestration.agent.ActionSandbox
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.system.accessibility.ScreenNode
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class FinalActionPolicyTest {
    private val tap = AgentAction.TapElement("n1")

    @Test fun `send icons and localized action labels need review`() {
        listOf("Enviar", "Send", "Publicar", "Compartir", "Llamar", "Confirmar compra", "Instalar").forEach { label ->
            assertTrue(FinalActionPolicy.isCommit(tap, ScreenNode("n1", text = label), null), label)
        }
        listOf("send", "send_button", "sendButton", "send_message").forEach { id ->
            assertTrue(FinalActionPolicy.isCommit(tap, ScreenNode("n1", viewIdResourceName = "app:id/$id"), null), id)
        }
    }

    @Test fun `navigation and editing do not require final review`() {
        assertFalse(FinalActionPolicy.isCommit(tap, ScreenNode("n1", text = "Buscar"), null))
        assertFalse(FinalActionPolicy.isCommit(AgentAction.TypeText("n1", "hola"), ScreenNode("n1"), null))
        assertFalse(FinalActionPolicy.isCommit(AgentAction.GoBack, null, null))
    }

    @Test fun `anonymous action after writing and form submission require review`() {
        val previous = AgentAction.TypeText("n0", "hola")
        assertTrue(FinalActionPolicy.isCommit(tap, ScreenNode("n1"), previous))
        assertTrue(FinalActionPolicy.isCommit(tap, ScreenNode("n1", text = "Guardar"), previous))
    }

    @Test fun `turbo skips ordinary final review but never sensitive actions`() {
        val send = ScreenNode("n1", text = "Enviar")
        assertTrue(FinalActionPolicy.requiresReview(tap, send, null, false, ActionSandbox.ValidationResult.Approved))
        assertFalse(FinalActionPolicy.requiresReview(tap, send, null, true, ActionSandbox.ValidationResult.Approved))
        listOf("Pagar", "Comprar", "Eliminar", "Borrar", "Cerrar sesión").forEach { label ->
            val target = ScreenNode("n1", text = label)
            val validation = ActionSandbox().validate(tap, target)
            assertTrue(FinalActionPolicy.requiresReview(tap, target, null, true, validation), label)
        }
    }

    @Test fun `messaging preference only fills in missing app choices`() {
        assertTrue(FinalActionPolicy.messagingGoal("Dile a Ana que ya voy", "Telegram").contains("Telegram"))
        assertEquals("Envía un mensaje en WhatsApp", FinalActionPolicy.messagingGoal("Envía un mensaje en WhatsApp", "Telegram"))
        assertEquals("Abre YouTube", FinalActionPolicy.messagingGoal("Abre YouTube", "Telegram"))
        assertEquals("Envía un mensaje", FinalActionPolicy.messagingGoal("Envía un mensaje", "Preguntar siempre"))
        assertTrue(FinalActionPolicy.needsMessagingChoice("Mándale un mensaje a Ana"))
        assertFalse(FinalActionPolicy.needsMessagingChoice("Manda un SMS a Ana"))
    }

    @Test fun `sensitive icons keep confirmation in turbo`() {
        listOf("deleteButton", "pay_button", "uninstall").forEach { id ->
            val node = ScreenNode("n1", viewIdResourceName = "app:id/$id")
            assertTrue(FinalActionPolicy.requiresReview(tap, node, null, true, ActionSandbox().validate(tap, node)), id)
        }
    }

    @Test fun `coordinates cannot bypass the control being reviewed`() {
        val node = ScreenNode("n1", text = "Buscar")
        val action = AgentAction.TapElement("n1", x = 500f, y = 100f)
        assertTrue(ActionSandbox().validate(action, node) is ActionSandbox.ValidationResult.Rejected)
    }

    @Test fun `permission review does not prevent a later send and duplicate sends retain identity`() {
        val screen = com.aura.mvp.system.accessibility.ScreenState(activePackage = "chat.app", nodes = listOf(
            ScreenNode("n0", text = "Ana", viewIdResourceName = "chat.app:id/conversation_contact_name"),
            ScreenNode("n2", text = "Hola", isEditable = true)))
        val send = ScreenNode("n1", contentDescription = "Enviar", viewIdResourceName = "chat.app:id/send")
        val permission = ScreenNode("n3", text = "Permitir")
        assertNotEquals(FinalActionPolicy.commitKey(tap, permission, screen), FinalActionPolicy.commitKey(tap, send, screen))
        assertEquals(FinalActionPolicy.commitKey(tap, send, screen), FinalActionPolicy.commitKey(tap, send.copy(nodeId = "n50"), screen))
        val otherRecipient = screen.copy(nodes = screen.nodes.map { if (it.nodeId == "n0") it.copy(text = "Pedro") else it })
        assertNotEquals(FinalActionPolicy.commitKey(tap, send, screen), FinalActionPolicy.commitKey(tap, send, otherRecipient))
    }
}
