package com.aura.mvp.payments.agent

import com.aura.mvp.payments.api.ResultadoScan
import com.aura.mvp.payments.api.ScanResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PayAgentTest {
    private val codi = """{"TYP":1,"CRY":"MXN","IDC":"abc123","AMT":75.0}"""

    @Test fun `extrae el IDC de un QR CoDi`() {
        assertEquals("abc123", QrPayload.idc(codi))
        assertEquals("x", QrPayload.idc("""{"idc":"x"}"""))
    }

    @Test fun `no es CoDi`() {
        assertNull(QrPayload.idc("https://ejemplo.com"))
        assertNull(QrPayload.idc("""{"IDC":""}"""))
        assertNull(QrPayload.idc("""{"IDC":5}"""))
        assertNull(QrPayload.idc("[1]"))
        assertNull(QrPayload.idc(null))
        assertFalse(QrPayload.isCodi(""))
        assertTrue(QrPayload.isCodi(codi))
    }

    @Test fun `mapea la respuesta del scan`() {
        assertEquals(ScanOutcome.Ignorado, ScanMapper.map(ScanResponse(false, ResultadoScan.DESCONOCIDO)))
        assertEquals(
            ScanOutcome.Enviado("p1", 75.0, "don-pepe", "Laura"),
            ScanMapper.map(ScanResponse(true, ResultadoScan.ENVIADO, "p1", 75.0, "don-pepe", "Laura")),
        )
        assertEquals(
            ScanOutcome.NecesitaPermiso(900.0, "don-pepe", "excede"),
            ScanMapper.map(ScanResponse(true, ResultadoScan.NECESITA_PERMISO, null, 900.0, "don-pepe", null, "excede")),
        )
        assertEquals(ScanOutcome.Ignorado, ScanMapper.map(ScanResponse(true, ResultadoScan.ENVIADO)))
    }

    @Test fun `tarea de la tienda`() {
        assertTrue(TiendaTask.matches("pide mis tortillas"))
        assertTrue(TiendaTask.matches("Pídeme las tortillas a Don Pepe"))
        assertFalse(TiendaTask.matches("cóbrale 150 a Juan"))
        assertEquals("http://10.0.2.2:8000/static/tienda/", TiendaTask.url("http://10.0.2.2:8000/"))
    }
}
