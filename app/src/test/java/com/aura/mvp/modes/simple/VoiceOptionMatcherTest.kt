package com.aura.mvp.modes.simple

import com.aura.mvp.engine.contracts.SimpleOption
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class VoiceOptionMatcherTest {

    private val bank = listOf(
        SimpleOption("Pagar un servicio", "pagar un servicio", "n3"),
        SimpleOption("Enviar dinero", "transferir dinero", "n4", sensitive = true),
        SimpleOption("Hablar con el banco", nodeId = "n5"),
        SimpleOption("Ver mis movimientos", nodeId = "n6")
    )

    private fun m(heard: String) = VoiceOptionMatcher.match(heard, bank)?.text

    @Test fun `texto exacto, con acentos o mayusculas distintos`() {
        assertEquals("Enviar dinero", m("Enviar dinero"))
        assertEquals("Hablar con el banco", m("¡HABLAR con el Banco!"))
    }

    @Test fun `frase que contiene la tarjeta completa`() {
        assertEquals("Pagar un servicio", m("quiero pagar un servicio por favor"))
    }

    @Test fun `si contiene dos tarjetas gana la mas larga`() {
        val options = listOf(SimpleOption("Pagar", nodeId = "n1"), SimpleOption("Pagar la luz", nodeId = "n2"), SimpleOption("Ayuda", nodeId = "n3"))
        assertEquals("Pagar la luz", VoiceOptionMatcher.match("pagar la luz", options)?.text)
    }

    @Test fun `ordinales`() {
        assertEquals("Pagar un servicio", m("la primera"))
        assertEquals("Enviar dinero", m("la dos"))
        assertEquals("Hablar con el banco", m("opción tres"))
        assertEquals("Ver mis movimientos", m("la última"))
        assertNull(m("la quinta"), "no hay quinta tarjeta")
    }

    @Test fun `palabras en comun con el texto o el objetivo`() {
        assertEquals("Pagar un servicio", m("quiero pagar la luz"))
        assertEquals("Enviar dinero", m("mandar dinero a mi hija"))
        assertEquals("Enviar dinero", m("hacer una transferencia de dinero"))
        assertEquals("Ver mis movimientos", m("mis movimientos"))
        assertEquals("Pagar un servicio", m("servicios"))
    }

    @Test fun `negacion, empate o nada en comun va al modelo`() {
        assertNull(m("no quiero pagar"))
        assertNull(m("nada"))
        assertNull(m("qué hora es"))
        assertNull(m(""))
        assertNull(m("   ¿?  "))
        val tie = listOf(SimpleOption("Ver saldo", nodeId = "n1"), SimpleOption("Ver tarjetas", nodeId = "n2"), SimpleOption("Ayuda", nodeId = "n3"))
        assertNull(VoiceOptionMatcher.match("quiero ver", tie))
    }

    @Test fun `sin opciones es null`() { assertNull(VoiceOptionMatcher.match("pagar", emptyList())) }

    @Test fun `ordinal mezclado con otras palabras no cuenta como ordinal`() {
        assertEquals("Enviar dinero", m("dos pesos de dinero enviar"))
    }
}
