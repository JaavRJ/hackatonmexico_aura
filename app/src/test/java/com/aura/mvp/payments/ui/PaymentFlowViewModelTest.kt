package com.aura.mvp.payments.ui

import com.aura.mvp.payments.api.FakePaymentsApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PaymentFlowViewModelTest {
    private val qr = """{"TYP":1,"v":"01","ic":0,"IDC":"ABC123"}"""

    private fun vm(api: FakePaymentsApi, spoken: MutableList<String>, maxPolls: Int = 10, sleeps: MutableList<Long> = mutableListOf()) =
        PaymentFlowViewModel(api, "laura", { spoken += it }, pollMs = 2_000, maxPolls = maxPolls, sleep = { sleeps += it })

    @Test fun pagaDespuesDeEsperar() = runTest {
        val spoken = mutableListOf<String>()
        val sleeps = mutableListOf<Long>()
        val v = vm(FakePaymentsApi(respaldo = "Laura"), spoken, sleeps = sleeps)
        v.onQrScanned(qr)
        assertEquals(PayUiState.Pagado("Laura", 45.0), v.state.value)
        assertEquals(listOf("¡Laura ya pagó!"), spoken)
        assertTrue(sleeps.all { it == 2_000L } && sleeps.size == 3)
    }

    @Test fun vencidoPreguntaSiReintenta() = runTest {
        val spoken = mutableListOf<String>()
        val v = vm(FakePaymentsApi(respaldo = "Laura", pollsHastaPagar = 100), spoken, maxPolls = 3)
        v.onQrScanned(qr)
        assertEquals(PayUiState.NoConfirmo("Laura"), v.state.value)
        assertEquals(listOf("Laura no confirmó. ¿Lo intento otra vez?"), spoken)
    }

    @Test fun reintentarVuelveAEsperar() = runTest {
        val spoken = mutableListOf<String>()
        val v = vm(FakePaymentsApi(respaldo = "Laura", pollsHastaPagar = 4), spoken, maxPolls = 3)
        v.onQrScanned(qr)
        assertTrue(v.state.value is PayUiState.NoConfirmo)
        v.retry()
        assertTrue(v.state.value is PayUiState.NoConfirmo)
        assertEquals(2, spoken.size)
    }

    @Test fun qrDesconocido() = runTest {
        val v = vm(FakePaymentsApi(), mutableListOf())
        v.onQrScanned("hola")
        assertEquals(PayUiState.CodigoDesconocido, v.state.value)
    }

    @Test fun montoGrandePideYLuegoPaga() = runTest {
        val spoken = mutableListOf<String>()
        val v = vm(FakePaymentsApi(monto = 500.0, limitePorPago = 100.0), spoken)
        v.onQrScanned(qr)
        val s = v.state.value as PayUiState.NecesitaPermiso
        assertEquals("Laura", s.respaldo)
        v.confirmarPermiso()
        assertEquals(PayUiState.Pagado("Laura", 500.0), v.state.value)
    }

    @Test fun errorDeRedMuestraMensaje() = runTest {
        val api = object : com.aura.mvp.payments.api.PaymentsApi by FakePaymentsApi() {
            override suspend fun scan(req: com.aura.mvp.payments.api.ScanRequest): com.aura.mvp.payments.api.ScanResponse =
                throw java.io.IOException("sin red")
        }
        val v = PaymentFlowViewModel(api, "laura", sleep = {})
        v.onQrScanned(qr)
        assertEquals(PayUiState.Error(PayMessages.ERROR), v.state.value)
    }

    @Test fun mensajes() {
        assertEquals("Esperando a Laura…", PayMessages.esperando("Laura"))
        assertEquals("\$45", PayMessages.monto(45.0))
        assertEquals("\$45.50", PayMessages.monto(45.5))
    }
}
