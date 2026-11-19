package com.aura.mvp.orchestration

import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ConfirmationQuestionTest {
    @Test fun `message question names the observed recipient without repeating the draft`() {
        val screen = ScreenState(nodes = listOf(
            ScreenNode("n0", text = "Ana", viewIdResourceName = "chat:id/conversation_contact_name"),
            ScreenNode("n1", text = "Texto muy largo del mensaje", isEditable = true)))
        assertEquals("¿Quieres enviar este mensaje a «Ana»?",
            ConfirmationQuestion.describe(ScreenNode("n2", contentDescription = "Enviar"), screen))
    }

    @Test fun `installation question names the observed app`() {
        val screen = ScreenState(nodes = listOf(ScreenNode("n0", text = "Signal", viewIdResourceName = "store:id/app_name")))
        assertEquals("¿Quieres instalar «Signal»?", ConfirmationQuestion.describe(ScreenNode("n1", text = "Instalar"), screen))
        assertEquals("¿Quieres desinstalar «Signal»?", ConfirmationQuestion.describe(ScreenNode("n1", text = "Desinstalar"), screen))
    }

    @Test fun `unknown destinations are never invented`() {
        val question = ConfirmationQuestion.describe(ScreenNode("n0", viewIdResourceName = "chat:id/send_button"), ScreenState())
        assertEquals("¿Quieres enviarlo al destinatario que aparece en pantalla?", question)
    }
}
