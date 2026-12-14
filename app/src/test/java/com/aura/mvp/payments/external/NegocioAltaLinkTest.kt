package com.aura.mvp.payments.external

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class NegocioAltaLinkTest {
    @Test fun `enlace de alta apunta a static negocio sin dobles barras`() {
        assertEquals("http://10.0.2.2:8000/static/negocio/", NegocioAltaLink.enlace("http://10.0.2.2:8000"))
        assertEquals("https://aura.example/static/negocio/", NegocioAltaLink.enlace("https://aura.example/"))
    }
}
