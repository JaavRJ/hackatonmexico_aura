package com.aura.mvp.modes.simple

import com.aura.mvp.engine.contracts.SimpleScreenState
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.fakes.sampleBankScreen
import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SimpleWindowPolicyTest {
    private val working = SimpleScreenState.Working("Abriendo")
    private val preparing = SimpleScreenState.Preparing("App")

    @Test fun `Working sobre pantalla completa conserva la ventana`() {
        assertEquals(SimpleWindowKind.FULL_SCREEN, SimpleWindowPolicy.kindFor(working, SimpleWindowKind.FULL_SCREEN))
    }

    @Test fun `Working en Ligero o sin ventana no pone ventana`() {
        assertEquals(SimpleWindowKind.NONE, SimpleWindowPolicy.kindFor(working, SimpleWindowKind.BOTTOM_BAR))
        assertEquals(SimpleWindowKind.NONE, SimpleWindowPolicy.kindFor(working, null))
    }

    @Test fun `en Ligero la espera nunca es pantalla completa, venga de donde venga`() {
        for (current in listOf(null, SimpleWindowKind.BOTTOM_BAR, SimpleWindowKind.FULL_SCREEN, SimpleWindowKind.NONE)) {
            assertEquals(SimpleWindowKind.BOTTOM_BAR, SimpleWindowPolicy.kindFor(SimpleScreenState.Preparing("App", SimplifyLevel.LIGHT), current))
            assertEquals(SimpleWindowKind.BOTTOM_BAR, SimpleWindowPolicy.kindFor(SimpleScreenState.Unavailable("x", SimplifyLevel.LIGHT), current))
        }
    }

    @Test fun `secuencia de un paso en Ligero mantiene la barra y Working la quita`() {
        var kind: SimpleWindowKind? = null
        val steps = listOf(
            SimpleScreenState.Preparing("App", SimplifyLevel.LIGHT) to SimpleWindowKind.BOTTOM_BAR,
            SimpleScreenState.Showing(sampleBankScreen(), SimplifyLevel.LIGHT) to SimpleWindowKind.BOTTOM_BAR,
            working to SimpleWindowKind.NONE,
            SimpleScreenState.Preparing("App", SimplifyLevel.LIGHT, sampleBankScreen()) to SimpleWindowKind.BOTTOM_BAR
        )
        for ((s, expected) in steps) {
            kind = SimpleWindowPolicy.kindFor(s, kind)
            assertEquals(expected, kind)
        }
    }

    @Test fun `secuencia de un paso en Tarjetas nunca queda sin ventana`() {
        var kind: SimpleWindowKind? = null
        val steps = listOf(
            SimpleScreenState.Showing(sampleBankScreen(), SimplifyLevel.CARDS), working, preparing,
            SimpleScreenState.Showing(sampleBankScreen(), SimplifyLevel.GUIDED), working,
            SimpleScreenState.Showing(sampleBankScreen(), SimplifyLevel.GUIDED)
        )
        for (s in steps) {
            kind = SimpleWindowPolicy.kindFor(s, kind)
            assertEquals(SimpleWindowKind.FULL_SCREEN, kind)
        }
    }

    private fun node(id: String = "n1", text: String? = "Buscar", desc: String? = null, cls: String = "EditText", editable: Boolean = false,
        checked: Boolean = false, checkable: Boolean = false, selected: Boolean = false) =
        ScreenNode(id, text = text, contentDescription = desc, className = cls, isEditable = editable, isClickable = true,
            isChecked = checked, isCheckable = checkable, isSelected = selected)

    private fun state(vararg nodes: ScreenNode) = ScreenState(activePackage = "p", nodes = nodes.toList())

    @Test fun `la huella fina ve un mensaje nuevo, un interruptor y el foco`() {
        val base = state(node("a", "Hola"), node("b", "Enviar"))
        assertEquals(TapRetryPolicy.fingerprint(base), TapRetryPolicy.fingerprint(state(node("a", "Hola"), node("b", "Enviar"))))
        assertNotEquals(TapRetryPolicy.fingerprint(base), TapRetryPolicy.fingerprint(state(node("a", "Hola"), node("c", "Mensaje"), node("b", "Enviar"))))
        assertNotEquals(TapRetryPolicy.fingerprint(base), TapRetryPolicy.fingerprint(state(node("a", "Hola", checked = true), node("b", "Enviar"))))
        assertNotEquals(TapRetryPolicy.fingerprint(base), TapRetryPolicy.fingerprint(state(node("a", "Hola").copy(isFocused = true), node("b", "Enviar"))))
        assertTrue(TapRetryPolicy.screenUnchanged(1, 1)); assertFalse(TapRetryPolicy.screenUnchanged(1, 2))
        assertFalse(TapRetryPolicy.screenUnchanged(1, null))
    }

    @Test fun `no reintenta acciones finales, interruptores, marcados ni tras un gesto`() {
        assertFalse(TapRetryPolicy.mayRetry(node(text = "Enviar", cls = "Button"), true, false), "commit")
        assertFalse(TapRetryPolicy.mayRetry(node(text = null, desc = "Me gusta", cls = "ImageView"), true, false), "toggle por etiqueta")
        assertFalse(TapRetryPolicy.mayRetry(node(cls = "Switch"), true, false), "switch")
        assertFalse(TapRetryPolicy.mayRetry(node(checked = true), true, false), "checked")
        assertFalse(TapRetryPolicy.mayRetry(node(selected = true), true, false), "selected")
        assertFalse(TapRetryPolicy.mayRetry(node(checkable = true), true, false), "checkable")
        assertFalse(TapRetryPolicy.mayRetry(node(), false, false), "opción sensible o confirmada")
        assertFalse(TapRetryPolicy.mayRetry(node(), true, true), "el primer intento ya fue un gesto")
        assertFalse(TapRetryPolicy.mayRetry(null, true, false))
    }

    @Test fun `si reintenta un campo editable inocuo como Buscar`() {
        assertTrue(TapRetryPolicy.mayRetry(node(text = "Buscar", editable = true), true, false))
    }
}
