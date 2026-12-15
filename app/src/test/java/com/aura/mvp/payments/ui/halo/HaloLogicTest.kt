package com.aura.mvp.payments.ui.halo

import androidx.compose.ui.graphics.Color
import com.aura.mvp.presentation.theme.AuraBrand
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HaloLogicTest {
    @Test fun pasosMarcaHechoActualYPendiente() {
        assertEquals(
            listOf(PasoEstado.Hecho, PasoEstado.Ahora, PasoEstado.Falta),
            pasosEstado(total = 3, actual = 1),
        )
        assertEquals(listOf(PasoEstado.Ahora, PasoEstado.Falta, PasoEstado.Falta), pasosEstado(3, 0))
        // pasado el último, todos hechos
        assertEquals(List(3) { PasoEstado.Hecho }, pasosEstado(3, 3))
        assertEquals("(hecho)", PasoEstado.Hecho.descripcion)
        assertEquals("(ahora)", PasoEstado.Ahora.descripcion)
    }

    @Test fun medidorRecortaFraccionEntreCeroYUno() {
        assertEquals(0f, medidorFraccion(-0.5f), 0f)
        assertEquals(1f, medidorFraccion(1.7f), 0f)
        assertEquals(0.83f, medidorFraccion(0.83f), 0f)
        assertEquals(0f, medidorFraccion(Float.NaN), 0f)
    }

    @Test fun brandContrasteAAA() {
        assertEquals(21.0, contraste(Color.Black, Color.White), 0.01)
        val pares = mapOf(
            "Pay ink/paper" to (AuraBrand.Pay.ink to AuraBrand.Pay.paper),
            "Pay ink/soft" to (AuraBrand.Pay.ink to AuraBrand.Pay.soft),
            "Pay onAccent/accent" to (AuraBrand.Pay.onAccent to AuraBrand.Pay.accent),
            "Pay accent/paper" to (AuraBrand.Pay.accent to AuraBrand.Pay.paper),
            "Negocios ink/paper" to (AuraBrand.Negocios.ink to AuraBrand.Negocios.paper),
            "Negocios ink/soft" to (AuraBrand.Negocios.ink to AuraBrand.Negocios.soft),
            "Negocios onAccent/accent" to (AuraBrand.Negocios.onAccent to AuraBrand.Negocios.accent),
            "ok/blanco" to (AuraBrand.Ok to Color.White),
            "help/blanco" to (AuraBrand.Help to Color.White),
        )
        pares.forEach { (nombre, p) ->
            val c = contraste(p.first, p.second)
            assertTrue(c >= 7.0, "$nombre = $c < 7")
        }
    }
}
