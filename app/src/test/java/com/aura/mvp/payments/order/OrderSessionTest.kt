package com.aura.mvp.payments.order

import com.aura.mvp.payments.api.FakePaymentsApi
import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.api.ScanRequest
import com.aura.mvp.payments.api.ScanResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OrderSessionTest {
    @Test fun `recrear la pantalla no vuelve a pedir ni cobra dos veces`() = runTest {
        var pedidos = 0
        var cobros = 0
        val client = object : OrderClient {
            override suspend fun pedir(usuario: String, texto: String): PedidoRespuesta {
                pedidos++
                val qr = """{"TYP":1,"v":"01","ic":0,"IDC":"ABC123"}"""
                return PedidoRespuesta("¿Confirmas?", Pedido("s1", qr, "don-pepe", emptyList(), 24.0))
            }
            override suspend fun respaldo(usuario: String): String? = "Laura"
        }
        val real = FakePaymentsApi()
        val api = object : PaymentsApi by real {
            override suspend fun scan(req: ScanRequest): ScanResponse {
                cobros++
                return real.scan(req)
            }
        }
        val session = OrderSession { CoroutineScope(UnconfinedTestDispatcher(testScheduler)) }
        val crear = { OrderFlow(client, api, "sofi", "5512345678", sleep = {}) }

        val primera = session.abrir("pide tortillas a Don Pepe", crear)
        session.lanzar { it.si() }
        val segunda = session.abrir("pide tortillas a Don Pepe", crear)
        session.lanzar { it.si() }
        testScheduler.advanceUntilIdle()

        assertSame(primera, segunda)
        assertEquals(1, pedidos)
        assertEquals(1, cobros)
    }
}
