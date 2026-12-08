package com.aura.mvp.payments.voice

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** PAY-022: los disparadores de pagos no deben secuestrar comandos normales de AURA. */
class PaymentsVoiceFalsePositivesTest {

    private val negatives = listOf(
        "haz un respaldo de mis fotos", "quiero ver el respaldo de WhatsApp", "restaura mi respaldo de Google Drive",
        "paga mi recibo", "pagar la luz", "pagar un servicio", "¿cuánto es el pago mínimo de mi tarjeta?",
        "abre el pago de Netflix", "pago de nómina", "llama a Pago Fácil",
        "busca el cobro de la luz", "cobra la tarea", "llama al que me cobró",
        "vende mi coche en Facebook", "busca cómo vender en Mercado Libre",
        "compra pan en la tienda", "pide la tienda",
        "paga la tarjeta", "quiero pagar el recibo de la luz", "pagar con tarjeta el servicio",
    )

    @Test fun `comandos normales no se enrutan a pagos`() {
        for (t in negatives) assertNull(PaymentsVoiceParser.parse(t), t)
    }

    @Test fun `el router no despacha comandos normales`() {
        val calls = mutableListOf<String>()
        val h = object : PaymentsVoiceHandler {
            override fun openPay() { calls += "pay" }
            override fun inviteBackup(nombre: String, relacion: String?) { calls += "backup" }
            override fun confirmCharge(proposal: ChargeProposal) { calls += "charge" }
            override fun sell(intent: com.aura.mvp.payments.sell.SellIntent) { calls += "sell" }
            override fun buy(goal: String) { calls += "buy" }
            override fun ask(question: String) { calls += "ask" }
        }
        val r = PaymentsVoiceRouter(h)
        for (t in negatives) assertEquals(false, r.route(t), t)
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun `los positivos siguen enrutando`() {
        assertEquals(PaymentsVoiceAction.Charge(150.0, "Juan"), PaymentsVoiceParser.parse("cóbrale 150 a Juan"))
        assertEquals(PaymentsVoiceAction.InviteBackup("Laura", "hija"), PaymentsVoiceParser.parse("mi respaldo es mi hija Laura"))
        assertEquals(PaymentsVoiceAction.OpenPay, PaymentsVoiceParser.parse("pagar"))
        assertEquals(PaymentsVoiceAction.OpenPay, PaymentsVoiceParser.parse("quiero pagar con mi respaldo"))
        assertEquals(PaymentsVoiceAction.OpenPay, PaymentsVoiceParser.parse("paga esto"))
        assertEquals(PaymentsVoiceAction.OpenPay, PaymentsVoiceParser.parse("escanea el QR para pagar"))
        assertEquals(PaymentsVoiceAction.Buy(com.aura.mvp.payments.agent.TiendaTask.goal()), PaymentsVoiceParser.parse("pide mis tortillas a Don Pepe"))
        assertEquals(PaymentsVoiceAction.Buy(com.aura.mvp.payments.agent.TiendaTask.goal()), PaymentsVoiceParser.parse("compra tortillas en la tienda de Don Pepe"))
    }
}
