package com.aura.mvp.modes.simple

import com.aura.mvp.engine.contracts.SimpleScreenState
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.fakes.sampleBankScreen
import com.aura.mvp.engine.contracts.ScreenSignature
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

    @Test fun `el toque sin efecto se detecta solo con firmas iguales`() {
        val a = ScreenSignature("p", "h1")
        assertTrue(TapRetryPolicy.screenUnchanged(a, ScreenSignature("p", "h1")))
        assertFalse(TapRetryPolicy.screenUnchanged(a, ScreenSignature("p", "h2")))
        assertFalse(TapRetryPolicy.screenUnchanged(a, null))
        assertFalse(TapRetryPolicy.screenUnchanged(null, a))
    }
}
