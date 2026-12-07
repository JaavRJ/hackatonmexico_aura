package com.aura.mvp.payments.guard

import com.aura.mvp.engine.contracts.ChatMessage
import com.aura.mvp.engine.contracts.IncomingChat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class GuardTest {
    private val positivos = listOf(
        "Abue, soy Juan, cambié de número, deposítame 5,000",
        "Hola, CAMBIÉ DE NÚMERO, guarda este",
        "Mi nuevo número es 55 1234 5678",
        "Necesito $2000 urgente",
        "Transfiéreme 800 pesos por favor",
        "mandame lana porfa",
        "Préstame 300",
        "Deposita en mi cuenta 1500 pesos",
        "pásame mi clabe",
    )
    private val negativos = listOf(
        "Nos vemos a las 5 en el parque",
        "Te deposito mañana lo de la renta",
        "El café cuesta 45 pesos",
        "Feliz cumpleaños abue!",
        "¿Ya comiste?",
        "Ya te deposité, revisa",
    )

    @Test fun positivos() = positivos.forEach { assertNotNull(MoneyRequestDetector.detect(it), it) }

    @Test fun negativos() = negativos.forEach { assertNull(MoneyRequestDetector.detect(it), it) }

    @Test fun montoYNombre() {
        val r = MoneyRequestDetector.detect("Abue, soy Juan, cambié de número, deposítame 5,000")!!
        assertEquals(5000.0, r.amount)
        assertEquals("Juan", r.claimedName)
        assertEquals(2.0, MoneyRequestDetector.detect("Necesito 2 mil pesos")!!.amount!! / 1000)
    }

    private fun chat(text: String, key: String = "k") = IncomingChat(
        key, "wa", "WhatsApp", "Juan", false, listOf(ChatMessage("Juan", text, false, 0)), 0,
    )

    private class FakeClient(val estados: List<String>, val falla: Boolean = false) : VerifyClient {
        var verifyCalls = 0; var i = 0
        override suspend fun verify(usuario: String, contacto: String): VerifyResponse {
            verifyCalls++
            if (falla) throw ContactoNoVerificado()
            return VerifyResponse("v1", contacto, "PENDIENTE")
        }
        override suspend fun status(verificacionId: String) =
            VerifyResponse("v1", "Juan", estados[minOf(i++, estados.lastIndex)], avisados = listOf("Laura"))
    }

    @Test fun confirmadoDiceSiEra() = runTest {
        val said = mutableListOf<String>()
        val g = ProtectionGuard(fakeSource(), VerifyFlow(FakeClient(listOf("PENDIENTE", "CONFIRMADO")), said::add, sleep = {}), { "abuela" })
        assertEquals("Sí era Juan", g.inspect(chat("soy Juan, deposítame 5000")))
        assertEquals(listOf("Voy a comprobar que sea Juan", "Sí era Juan"), said)
    }

    @Test fun vencidoDiceNoDepositesYAviso() = runTest {
        val said = mutableListOf<String>()
        val g = ProtectionGuard(fakeSource(), VerifyFlow(FakeClient(listOf("VENCIDO")), said::add, sleep = {}), { "abuela" })
        assertEquals("Juan no confirmó. No deposites nada. Ya le avisé a Laura.", g.inspect(chat("deposítame 5000")))
    }

    @Test fun noEnCirculoNoDepositesNada() = runTest {
        val said = mutableListOf<String>()
        val g = ProtectionGuard(fakeSource(), VerifyFlow(FakeClient(emptyList(), falla = true), said::add, sleep = {}), { "abuela" })
        assertEquals(true, g.inspect(chat("deposítame 5000"))!!.contains("No deposites nada"))
    }

    @Test fun chatSinPeticionNoLlamaAlServidorYCooldown() = runTest {
        val c = FakeClient(listOf("CONFIRMADO"))
        var t = 0L
        val g = ProtectionGuard(fakeSource(), VerifyFlow(c, {}, sleep = {}), { "abuela" }, now = { t })
        assertNull(g.inspect(chat("hola, ¿cómo estás?")))
        assertEquals(0, c.verifyCalls)
        g.inspect(chat("deposítame 100")); assertNull(g.inspect(chat("deposítame 100")))
        assertEquals(1, c.verifyCalls)
        t = 120_000; g.inspect(chat("deposítame 100"))
        assertEquals(2, c.verifyCalls)
    }

    private fun fakeSource() = object : com.aura.mvp.engine.contracts.IncomingChatSource {
        override val chats = kotlinx.coroutines.flow.emptyFlow<IncomingChat>()
        override val dismissed = kotlinx.coroutines.flow.emptyFlow<String>()
        override fun hasAccess() = true
    }
}
