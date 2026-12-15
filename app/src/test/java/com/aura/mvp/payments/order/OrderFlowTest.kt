package com.aura.mvp.payments.order

import com.aura.mvp.payments.api.FakePaymentsApi
import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.api.ScanRequest
import com.aura.mvp.payments.api.ScanResponse
import com.aura.mvp.payments.ui.PayUiState
import com.aura.mvp.payments.voice.PaymentsVoiceHandler
import com.aura.mvp.payments.voice.PaymentsVoiceRouter
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private val PEDIDO = Pedido(
    saleId = "s1", qrString = """{"TYP":1,"v":"01","ic":0,"IDC":"ABC123"}""", negocio = "don-pepe",
    items = listOf(LineaPedido("tortillas", "Tortillas (1 kg)", 1, 24.0)), total = 24.0,
)

private class Client(
    private val respaldo: String? = "Laura",
    private val respuesta: PedidoRespuesta = PedidoRespuesta("¿Confirmas?", PEDIDO),
    private val falla: Boolean = false,
) : OrderClient {
    override suspend fun pedir(usuario: String, texto: String): PedidoRespuesta = if (falla) error("sin red") else respuesta
    override suspend fun respaldo(usuario: String): String? = respaldo
}

private class Espia(private val real: PaymentsApi) : PaymentsApi by real {
    val scans = mutableListOf<ScanRequest>()
    override suspend fun scan(req: ScanRequest): ScanResponse {
        scans += req
        return real.scan(req)
    }
}

class OrderFlowTest {
    private fun flow(
        api: PaymentsApi,
        client: OrderClient = Client(),
        celular: String? = "5512345678",
        spoken: MutableList<String> = mutableListOf(),
    ) = OrderFlow(client, api, "sofi", celular, { spoken += it }, sleep = {})

    @Test fun `el pedido muestra la tarjeta con quien paga y no cobra nada`() = runTest {
        val api = Espia(FakePaymentsApi())
        val f = flow(api)
        f.pedir("pide mis tortillas a Don Pepe")
        assertEquals(OrderUiState.Tarjeta(PEDIDO, "Laura"), f.state.value)
        assertTrue(api.scans.isEmpty())
    }

    @Test fun `si cobra con el qr del pedido al respaldo y espera el pagado`() = runTest {
        val api = Espia(FakePaymentsApi(respaldo = "Laura"))
        val f = flow(api)
        f.pedir("x")
        f.si()
        assertEquals(PEDIDO.qrString, api.scans.single().qrString)
        assertEquals("respaldo", api.scans.single().pagador)
        assertEquals(PayUiState.Pagado("Laura", 45.0), f.pago.value)
    }

    @Test fun `sin respaldo paga la persona con su celular`() = runTest {
        val api = Espia(FakePaymentsApi())
        val spoken = mutableListOf<String>()
        val f = flow(api, Client(respaldo = null), spoken = spoken)
        f.pedir("x")
        f.si()
        assertEquals("yo", api.scans.single().pagador)
        assertEquals("5512345678", api.scans.single().celular)
        assertTrue(spoken.none { it.contains("respaldo") })
    }

    @Test fun `no cancela sin cobrar y despues un si no hace nada`() = runTest {
        val api = Espia(FakePaymentsApi())
        val f = flow(api)
        f.pedir("x")
        f.no()
        f.si()
        assertEquals(OrderUiState.Cancelado, f.state.value)
        assertTrue(api.scans.isEmpty())
    }

    @Test fun `un segundo si no cobra dos veces`() = runTest {
        val api = Espia(FakePaymentsApi())
        val f = flow(api)
        f.pedir("x")
        f.si()
        f.si()
        assertEquals(1, api.scans.size)
    }

    @Test fun `necesita permiso y al pedirlo se manda conPermiso`() = runTest {
        val api = Espia(FakePaymentsApi(monto = 150.0))
        val f = flow(api)
        f.pedir("x")
        f.si()
        assertTrue(f.pago.value is PayUiState.NecesitaPermiso)
        f.pedirPermiso()
        assertEquals(listOf(false, true), api.scans.map { it.conPermiso })
        assertTrue(f.pago.value is PayUiState.Pagado)
    }

    @Test fun `sin pedido o sin red no hay tarjeta`() = runTest {
        val api = Espia(FakePaymentsApi())
        val sin = flow(api, Client(respuesta = PedidoRespuesta("No encontré «caviar».")))
        sin.pedir("x")
        assertEquals(OrderUiState.SinPedido("No encontré «caviar»."), sin.state.value)
        val rota = flow(api, Client(falla = true))
        rota.pedir("x")
        assertEquals(OrderUiState.SinPedido(OrderMessages.ERROR), rota.state.value)
    }

    @Test fun `la frase con tienda va al pedido del servidor`() {
        val calls = mutableListOf<String>()
        val h = object : PaymentsVoiceHandler {
            override fun openPay() {}
            override fun inviteBackup(nombre: String, relacion: String?) {}
            override fun confirmCharge(proposal: com.aura.mvp.payments.voice.ChargeProposal) {}
            override fun sell(intent: com.aura.mvp.payments.sell.SellIntent) {}
            override fun buy(goal: String) { calls += "agente" }
            override fun order(utterance: String, goal: String) { calls += utterance }
            override fun ask(question: String) {}
        }
        assertTrue(PaymentsVoiceRouter(h).route("pide mis tortillas a Don Pepe"))
        assertEquals(listOf("pide mis tortillas a Don Pepe"), calls)
    }
}
