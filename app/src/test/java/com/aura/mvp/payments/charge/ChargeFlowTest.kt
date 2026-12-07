package com.aura.mvp.payments.charge

import com.aura.mvp.payments.api.ChargeRequest
import com.aura.mvp.payments.api.ChargeResponse
import com.aura.mvp.payments.api.EstadoCobro
import com.aura.mvp.payments.api.FakePaymentsApi
import com.aura.mvp.payments.api.TipoCharge
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChargeFlowTest {
    private fun src(vararg estados: EstadoCobro): ChargeStatusSource {
        var i = 0
        return ChargeStatusSource { id ->
            ChargeResponse(id, TipoCharge.QR, estados[minOf(i++, estados.lastIndex)])
        }
    }

    @Test fun mensajes() {
        assertEquals("Ya te pagaron 45", ChargeMessages.yaPagaron(45.0))
        assertEquals("Ya te pagaron 45.50", ChargeMessages.yaPagaron(45.5))
        assertEquals("Ya te pagaron 1500", ChargeMessages.yaPagaron(1500.0))
        assertEquals(null, ChargeMessages.paraEstado(EstadoCobro.ABIERTO, 5.0))
        assertTrue(ChargeMessages.paraEstado(EstadoCobro.VENCIDO, 5.0)!!.contains("venció"))
    }

    @Test fun qrPagadoDiceYaTePagaron() = runTest {
        val states = mutableListOf<ChargeUiState>()
        val f = ChargeFlow(FakePaymentsApi(), src(EstadoCobro.ABIERTO, EstadoCobro.PAGADO), sleep = {})
        val last = f.run(ChargeRequest("u", TipoCharge.QR, 45.0), states::add)
        assertEquals(ChargeUiState.Pagado(45.0, "Ya te pagaron 45"), last)
        assertTrue(states[0] is ChargeUiState.Creando && states[1] is ChargeUiState.Esperando)
    }

    @Test fun vencidoTermina() = runTest {
        val last = ChargeFlow(FakePaymentsApi(), src(EstadoCobro.VENCIDO), sleep = {})
            .run(ChargeRequest("u", TipoCharge.LINK, 10.0)) {}
        assertTrue(last is ChargeUiState.Terminado && last.estado == EstadoCobro.VENCIDO)
    }

    @Test fun sinPagoAgotaPolls() = runTest {
        val last = ChargeFlow(FakePaymentsApi(), src(EstadoCobro.ABIERTO), maxPolls = 3, sleep = {})
            .run(ChargeRequest("u", TipoCharge.QR, 10.0)) {}
        assertTrue(last is ChargeUiState.Terminado)
    }

    @Test fun erroresDeRedSeReintentan() = runTest {
        var n = 0
        val s = ChargeStatusSource { id ->
            if (n++ == 0) error("red") else ChargeResponse(id, TipoCharge.QR, EstadoCobro.PAGADO)
        }
        val last = ChargeFlow(FakePaymentsApi(), s, sleep = {}).run(ChargeRequest("u", TipoCharge.QR, 45.0)) {}
        assertTrue(last is ChargeUiState.Pagado)
    }
}
