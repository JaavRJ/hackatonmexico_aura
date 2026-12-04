package com.aura.mvp.engine.routines

import com.aura.mvp.engine.fakes.sampleBankState
import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

class StructuralScreenSignerTest {

    private val signer = StructuralScreenSigner()

    @Test fun `misma pantalla con otro saldo da la misma firma`() {
        assertEquals(signer.signatureOf(sampleBankState("$4,820")), signer.signatureOf(sampleBankState("$12.50")))
    }

    @Test fun `es determinista y lleva el paquete`() {
        val a = signer.signatureOf(sampleBankState())
        val b = signer.signatureOf(sampleBankState())
        assertEquals(a, b)
        assertEquals("mx.banco.demo", a.packageName)
        assertEquals(32, a.hash.length)
    }

    @Test fun `los ids n de cada lectura no cambian la firma`() {
        val state = sampleBankState()
        val renumbered = state.copy(nodes = state.nodes.mapIndexed { i, n -> n.copy(nodeId = "n${i + 40}") })
        assertEquals(signer.signatureOf(state), signer.signatureOf(renumbered))
    }

    @Test fun `una lista con mas filas iguales da la misma firma`() {
        fun chats(count: Int) = ScreenState(
            activePackage = "com.whatsapp", activeActivity = "HomeActivity",
            nodes = listOf(ScreenNode("n0", text = "WhatsApp", viewIdResourceName = "com.whatsapp:id/toolbar_title")) +
                (1..count).map {
                    ScreenNode("n$it", text = "Contacto $it", className = "android.widget.LinearLayout",
                        isClickable = true, viewIdResourceName = "com.whatsapp:id/contact_row")
                }
        )
        assertEquals(signer.signatureOf(chats(5)), signer.signatureOf(chats(7)))
    }

    @Test fun `otra pantalla de la misma app da otra firma`() {
        val home = sampleBankState()
        val pay = home.copy(
            activeActivity = "HomeActivity",
            nodes = home.nodes + ScreenNode("n9", className = "android.widget.EditText", isEditable = true,
                viewIdResourceName = "mx.banco.demo:id/amount")
        )
        assertNotEquals(signer.signatureOf(home), signer.signatureOf(pay))
        assertNotEquals(signer.signatureOf(home), signer.signatureOf(home.copy(activeActivity = "PayActivity")))
    }

    @Test fun `otra app con la misma estructura da otra firma por el paquete`() {
        val a = signer.signatureOf(sampleBankState())
        val b = signer.signatureOf(sampleBankState().copy(activePackage = "mx.otro.banco"))
        assertNotEquals(a, b)
    }

    @Test fun `pantallas sin ids se distinguen por sus botones pero no por sus datos`() {
        fun compose(button: String, data: String) = ScreenState(
            activePackage = "mx.app.compose", activeActivity = "MainActivity",
            nodes = listOf(
                ScreenNode("n0", text = data, className = "android.view.View"),
                ScreenNode("n1", text = button, className = "android.view.View", isClickable = true)
            )
        )
        assertEquals(signer.signatureOf(compose("Pagar", "10:41")), signer.signatureOf(compose("Pagar", "10:42")))
        assertNotEquals(signer.signatureOf(compose("Pagar", "10:41")), signer.signatureOf(compose("Ajustes", "10:41")))
    }
}
