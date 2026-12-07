package com.aura.mvp.payments.voice

import com.aura.mvp.engine.contracts.IntentKind
import com.aura.mvp.engine.contracts.ParsedIntent
import com.aura.mvp.engine.local.IntentPrompt
import com.aura.mvp.payments.api.TipoCharge
import com.aura.mvp.payments.sell.SellIntent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PaymentsVoiceTest {

    @Test fun `montos 150 1500 mil quinientos y 45 pesos`() {
        assertEquals(150.0, VoiceAmount.extract("cóbrale 150 a Juan"))
        assertEquals(1500.0, VoiceAmount.extract("vende la bici en 1,500"))
        assertEquals(1500.0, VoiceAmount.extract("cóbrale mil quinientos a Juan"))
        assertEquals(45.0, VoiceAmount.extract("cóbrale $45 a Juan"))
        assertEquals(45.0, VoiceAmount.extract("son 45 pesos"))
        assertEquals(2000.0, VoiceAmount.extract("dos mil pesos"))
        assertEquals(45.5, VoiceAmount.extract("45.50"))
    }

    @Test fun `sin monto o con celular no inventa monto`() {
        assertNull(VoiceAmount.extract("cóbrale a Juan"))
        assertNull(VoiceAmount.extract("cóbrale una vez a Juan"))
        assertNull(VoiceAmount.extract("llámale al 5512345678"))
    }

    @Test fun `cobrale 150 a Juan`() {
        assertEquals(PaymentsVoiceAction.Charge(150.0, "Juan"), PaymentsVoiceParser.parse("cóbrale 150 a Juan"))
        assertEquals(PaymentsVoiceAction.Charge(150.0, "Juan"), PaymentsVoiceParser.parse("cóbrale a Juan 150 pesos"))
        assertEquals(PaymentsVoiceAction.Charge(1500.0, "Don Pepe"), PaymentsVoiceParser.parse("cobra mil quinientos a Don Pepe"))
        assertEquals(PaymentsVoiceAction.Charge(90.0, null), PaymentsVoiceParser.parse("quiero cobrar 90 pesos"))
    }

    @Test fun `cobrar sin monto pregunta`() {
        val a = PaymentsVoiceParser.parse("cóbrale a Juan")
        assertTrue(a is PaymentsVoiceAction.NeedInfo && a.kind == "cobrar")
    }

    @Test fun `respaldo`() {
        assertEquals(PaymentsVoiceAction.InviteBackup("Laura", "hija"), PaymentsVoiceParser.parse("mi respaldo es mi hija Laura"))
        assertEquals(PaymentsVoiceAction.InviteBackup("Pedro", "hijo"), PaymentsVoiceParser.parse("agrega a mi hijo Pedro como respaldo"))
        assertEquals(PaymentsVoiceAction.InviteBackup("Marta", null), PaymentsVoiceParser.parse("quiero que Marta sea mi respaldo"))
    }

    @Test fun `vender`() {
        assertEquals(
            PaymentsVoiceAction.Sell(SellIntent("bici", 1500.0, null)),
            PaymentsVoiceParser.parse("vende la bici en 1,500"),
        )
        assertTrue(PaymentsVoiceParser.parse("vende mi bici") is PaymentsVoiceAction.NeedInfo)
    }

    @Test fun `comprar y pagar`() {
        assertTrue(PaymentsVoiceParser.parse("pide mis tortillas a Don Pepe") is PaymentsVoiceAction.Buy)
        assertEquals(PaymentsVoiceAction.OpenPay, PaymentsVoiceParser.parse("quiero pagar"))
        assertEquals(PaymentsVoiceAction.OpenPay, PaymentsVoiceParser.parse("pagar"))
    }

    @Test fun `frases que no son de pagos no se enrutan`() {
        for (t in listOf("abre WhatsApp", "mándale a Laura que ya llegué", "busca recetas de mole", "qué hora es", "quiero ver mis fotos")) {
            assertNull(PaymentsVoiceParser.parse(t), t)
        }
    }

    @Test fun `el modelo no decide montos`() {
        val hint = ParsedIntent(IntentKind.OTHER, null, mapOf("pago" to "cobrar", "contacto" to "Juan", "monto" to "9999"))
        val a = PaymentsVoiceParser.fromHint("cóbrale a Juan ciento cincuenta", hint)
        assertEquals(PaymentsVoiceAction.Charge(150.0, "Juan"), a)
        val sin = PaymentsVoiceParser.fromHint("cóbrale a Juan", hint)
        assertTrue(sin is PaymentsVoiceAction.NeedInfo)
    }

    @Test fun `IntentPrompt acepta intenciones de pagos como OTHER con marca y sin monto del modelo`() {
        val r = IntentPrompt.parse("""{"intencion":"cobrar","app":null,"parametros":{"contacto":"Juan","monto":"150"}}""")
        assertEquals(IntentKind.OTHER, r?.kind)
        assertEquals(mapOf("contacto" to "Juan", "pago" to "cobrar"), r?.params)
        for (k in listOf("pagar", "vender", "comprar", "respaldo")) {
            assertEquals(k, IntentPrompt.parse("""{"intencion":"$k","app":null,"parametros":{}}""")?.params?.get("pago"))
        }
    }

    @Test fun `intenciones viejas siguen igual`() {
        val msg = IntentPrompt.parse("""{"intencion":"enviar_mensaje","app":"WhatsApp","parametros":{"contacto":"Laura","mensaje":"ya llegué"}}""")
        assertEquals(ParsedIntent(IntentKind.SEND_MESSAGE, "WhatsApp", mapOf("contacto" to "Laura", "mensaje" to "ya llegué")), msg)
        assertEquals(ParsedIntent(IntentKind.OPEN_APP, "YouTube"), IntentPrompt.parse("""{"intencion":"abrir_app","app":"YouTube","parametros":{}}"""))
        assertEquals(ParsedIntent(IntentKind.OTHER), IntentPrompt.parse("""{"intencion":"otro","app":null,"parametros":{}}"""))
        assertNull(IntentPrompt.parse("""{"intencion":"volar","app":null,"parametros":{}}"""))
    }

    private class Rec : PaymentsVoiceHandler {
        val calls = mutableListOf<String>()
        override fun openPay() { calls += "pay" }
        override fun inviteBackup(nombre: String, relacion: String?) { calls += "backup:$nombre" }
        override fun confirmCharge(proposal: ChargeProposal) { calls += "charge:${proposal.question()}" }
        override fun sell(intent: SellIntent) { calls += "sell:${intent.item}" }
        override fun buy(goal: String) { calls += "buy" }
        override fun ask(question: String) { calls += "ask:$question" }
    }

    @Test fun `el router despacha y el cobro solo propone, no envia`() {
        val h = Rec()
        val r = PaymentsVoiceRouter(h)
        assertTrue(r.route("cóbrale 150 a Juan"))
        assertTrue(r.route("mi respaldo es mi hija Laura"))
        assertTrue(r.route("pagar"))
        assertTrue(r.route("pide mis tortillas a Don Pepe"))
        assertTrue(r.route("vende la bici en 1,500"))
        assertFalse(r.route("qué hora es"))
        assertEquals(listOf("charge:¿Cobro 150 pesos a Juan?", "backup:Laura", "pay", "buy", "sell:bici"), h.calls)
    }

    @Test fun `propuesta de cobro arma el request solo con confirmacion`() {
        val p = ChargeProposal(150.0, "Juan")
        assertEquals(TipoCharge.QR, p.toRequest("u1").tipo)
        val push = p.toRequest("u1", "5512345678")
        assertEquals(TipoCharge.PUSH, push.tipo)
        assertEquals(150.0, push.monto)
    }
}
