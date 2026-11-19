package com.aura.mvp.orchestration

import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ConfirmationGateTest {
    private val before = ScreenState(activePackage = "chat.app", nodes = listOf(
        ScreenNode("n0", text = "Ana"), ScreenNode("n1", text = "Hola", isEditable = true),
        ScreenNode("n2", contentDescription = "Enviar", isClickable = true)))

    @Test fun `only explicit approval and unchanged content authorize continuation`() = runBlocking {
        assertEquals(ConfirmationGate.Result.APPROVED,
            ConfirmationGate.review(before, "Enviar Hola a Ana", { true }, { before.copy() }))
    }

    @Test fun `declining never captures or approves a screen`() = runBlocking {
        assertEquals(ConfirmationGate.Result.CANCELLED,
            ConfirmationGate.review(before, "Enviar", { false }, { error("No capture expected") }))
    }

    @Test fun `a changed recipient text control or application invalidates approval`() = runBlocking {
        val changed = listOf(
            before.copy(activePackage = "different.app"),
            before.copy(nodes = before.nodes.map { if (it.nodeId == "n0") it.copy(text = "Pedro") else it }),
            before.copy(nodes = before.nodes.map { if (it.nodeId == "n1") it.copy(text = "Adiós") else it }),
            before.copy(nodes = before.nodes.map { if (it.nodeId == "n2") it.copy(isEnabled = false) else it }),
            before.copy(nodes = emptyList()))
        changed.forEach { after ->
            assertEquals(ConfirmationGate.Result.SCREEN_CHANGED,
                ConfirmationGate.review(before, "Enviar", { true }, { after }))
        }
    }

    @Test fun `cancellation while reviewing propagates without approval`() {
        assertThrows(CancellationException::class.java) {
            runBlocking { ConfirmationGate.review(before, "Enviar", { throw CancellationException() }, { before }) }
        }
    }
}
