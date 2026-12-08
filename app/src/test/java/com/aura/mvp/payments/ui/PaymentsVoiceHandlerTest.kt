package com.aura.mvp.payments.ui

import com.aura.mvp.engine.contracts.AuraEngine
import com.aura.mvp.engine.contracts.EngineEvent
import com.aura.mvp.engine.contracts.EngineState
import com.aura.mvp.engine.contracts.IncomingChat
import com.aura.mvp.payments.api.FakePaymentsApi
import com.aura.mvp.payments.api.TipoCharge
import com.aura.mvp.payments.sell.SellIntent
import com.aura.mvp.payments.sell.SellResult
import com.aura.mvp.payments.voice.PaymentsVoiceRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PaymentsVoiceHandlerTest {
    private val spoken = mutableListOf<String>()
    private val goals = mutableListOf<String>()
    private val urls = mutableListOf<String>()
    private var opened = 0
    private val sells = mutableListOf<SellIntent>()
    private val requests = PaymentsRequests()
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private fun handler(backend: Boolean = true, api: FakePaymentsApi = FakePaymentsApi()) = AuraPaymentsVoiceHandler(
        usuario = "laura", api = api, requests = requests, scope = scope,
        speak = { spoken += it }, openApp = { opened++ }, startGoal = { goals += it }, openUrl = { urls += it },
        sellRunner = { sells += it; SellResult.Pagado(it.monto, "Ya te pagaron ${it.monto}") },
        backendAvailable = backend, baseUrl = "http://x:8000", buyDelayMs = 0,
    )

    private fun route(h: AuraPaymentsVoiceHandler, text: String) = PaymentsVoiceRouter(h).route(text)

    @Test fun `cobrar pide confirmar el monto y no muestra el cobro sin un si`() {
        val h = handler()
        assertTrue(route(h, "cóbrale 150 a Juan"))
        val confirm = requests.current.value as PaymentsRequest.Confirm
        assertTrue(confirm.question.contains("150") && confirm.question.contains("Juan"))
        assertEquals(listOf(confirm.question), spoken)
        confirm.onDecision(false)
        assertNull(requests.current.value)
    }

    @Test fun `cobrar tras el si muestra ChargeScreen con el monto confirmado`() {
        val h = handler()
        route(h, "cóbrale 150 a Juan")
        (requests.current.value as PaymentsRequest.Confirm).onDecision(true)
        val charge = requests.current.value as PaymentsRequest.Charge
        assertEquals(150.0, charge.request.monto)
        assertEquals("laura", charge.request.usuario)
        assertEquals(TipoCharge.QR, charge.request.tipo)
    }

    @Test fun `sin servidor de pagos no cobra ni vende`() {
        val h = handler(backend = false)
        route(h, "cóbrale 150 a Juan")
        route(h, "vende la bici en 1,500 a Juan")
        assertNull(requests.current.value)
        assertTrue(sells.isEmpty())
        assertEquals(2, spoken.count { it == AuraPaymentsVoiceHandler.UNAVAILABLE })
    }

    @Test fun `vender confirma el monto antes de crear el link`() {
        val h = handler()
        route(h, "vende la bici en 1,500 a Juan")
        assertTrue(sells.isEmpty())
        val confirm = requests.current.value as PaymentsRequest.Confirm
        assertTrue(confirm.question.contains("1500"))
        confirm.onDecision(true)
        assertEquals(1500.0, sells.single().monto)
        assertTrue(spoken.last().startsWith("Ya te pagaron"))
    }

    @Test fun `vender con no no corre SellItem`() {
        val h = handler()
        route(h, "vende la bici en 1,500 a Juan")
        (requests.current.value as PaymentsRequest.Confirm).onDecision(false)
        assertTrue(sells.isEmpty())
    }

    @Test fun `respaldo pide celular confirma y luego invita`() {
        val api = FakePaymentsApi()
        val h = handler(api = api)
        assertTrue(route(h, "mi respaldo es mi hija Laura"))
        val ask = requests.current.value as PaymentsRequest.AskPhone
        ask.onPhone("55 1234 5678")
        val confirm = requests.current.value as PaymentsRequest.Confirm
        assertTrue(confirm.question.contains("5512345678"))
        assertTrue(spoken.none { it.startsWith("Listo") })
        confirm.onDecision(true)
        assertTrue(spoken.last().startsWith("Listo"))
        assertEquals(1, runBlocking { api.circle("laura").respaldos.size })
    }

    @Test fun `celular invalido no invita`() {
        val h = handler()
        route(h, "mi respaldo es mi hija Laura")
        (requests.current.value as PaymentsRequest.AskPhone).onPhone("123")
        assertNull(requests.current.value)
        assertTrue(spoken.last().contains("10 dígitos"))
    }

    @Test fun `pagar abre PayScreen y la app`() {
        val h = handler()
        assertTrue(route(h, "quiero pagar"))
        assertEquals(PaymentsRequest.Pay, requests.current.value)
        assertEquals(1, opened)
    }

    @Test fun `comprar tortillas abre la tienda y corre el objetivo`() {
        val h = handler()
        assertTrue(route(h, "pide mis tortillas"))
        assertEquals(listOf("http://x:8000/static/tienda/"), urls)
        assertEquals(1, goals.size)
    }

    @Test fun `ask habla`() {
        handler().ask("¿Cuánto quieres cobrar?")
        assertEquals(listOf("¿Cuánto quieres cobrar?"), spoken)
    }

    private class FakeEngine : AuraEngine {
        val events = mutableListOf<EngineEvent>()
        override val state: StateFlow<EngineState> = MutableStateFlow(EngineState.Idle)
        override fun send(event: EngineEvent) { events += event }
    }

    @Test fun `el motor con pagos desvia solo frases de pagos`() {
        val inner = FakeEngine()
        val seen = mutableListOf<String>()
        val e = PaymentsAwareEngine(inner) { seen += it; it.contains("cóbrale") }
        e.send(EngineEvent.Goal("cóbrale 5 a Ana"))
        e.send(EngineEvent.Goal("abre youtube"))
        e.send(EngineEvent.Cancel)
        assertEquals(listOf("abre youtube"), inner.events.filterIsInstance<EngineEvent.Goal>().map { it.text })
        assertEquals(2, inner.events.size)
        assertEquals(listOf("cóbrale 5 a Ana", "abre youtube"), seen)
    }

    @Test fun `si el router falla la frase sigue al motor`() {
        val inner = FakeEngine()
        PaymentsAwareEngine(inner) { error("boom") }.send(EngineEvent.Goal("abre youtube"))
        assertEquals(1, inner.events.size)
    }

    @Test fun `normalizePhone`() {
        assertEquals("5512345678", normalizePhone("55 1234-5678"))
        assertEquals("5512345678", normalizePhone("+52 55 1234 5678"))
        assertNull(normalizePhone("1234"))
    }

    @Test fun `codigo desconocido lleva qrString y respaldo`() = runBlocking {
        val api = FakePaymentsApi(respaldo = "Laura")
        api.inviteRespaldo(com.aura.mvp.payments.api.CircleInviteRequest("laura", com.aura.mvp.payments.api.Contacto("Laura", "5512345678")))
        val vm = PaymentFlowViewModel(api, "laura")
        assertNull(vm.codigoAjeno.value)
        vm.onQrScanned("https://tienda.example/pago/123")
        assertEquals(PayUiState.CodigoDesconocido, vm.state.value)
        val a = vm.codigoAjeno.value
        assertNotNull(a)
        assertEquals("https://tienda.example/pago/123", a!!.qrString)
        assertEquals("Laura", a.respaldo)
        vm.reset()
        assertNull(vm.codigoAjeno.value)
    }

    @Test fun `match de chat del comprador`() {
        fun chat(name: String, at: Long, group: Boolean = false) =
            IncomingChat("k$name$at", "wa", "WhatsApp", name, group, emptyList(), at)
        val chats = listOf(chat("Juan Pérez", 1), chat("Juan Pérez", 5), chat("Juana", 9), chat("Juan", 7, group = true))
        assertEquals(5L, ReplySenderSellMessenger.match(chats, "juan")!!.postedAtMs)
        assertNull(ReplySenderSellMessenger.match(chats, "Pedro"))
        assertFalse(ReplySenderSellMessenger.match(chats, "Juan")!!.isGroup)
    }
}
