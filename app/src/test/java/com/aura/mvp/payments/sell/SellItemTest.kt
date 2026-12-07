package com.aura.mvp.payments.sell

import com.aura.mvp.payments.api.ChargeResponse
import com.aura.mvp.payments.api.EstadoCobro
import com.aura.mvp.payments.api.FakePaymentsApi
import com.aura.mvp.payments.api.TipoCharge
import com.aura.mvp.payments.charge.ChargeStatusSource
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SellItemTest {
    private fun src(vararg e: EstadoCobro): ChargeStatusSource {
        var i = 0
        return ChargeStatusSource { id -> ChargeResponse(id, TipoCharge.LINK, e[minOf(i++, e.lastIndex)]) }
    }

    @Test fun montos() {
        assertEquals(1500.0, SellParser.amount("1,500"))
        assertEquals(1500.0, SellParser.amount("1500"))
        assertEquals(1500.0, SellParser.amount("1.500"))
        assertEquals(1500.5, SellParser.amount("1,500.50"))
        assertEquals(1500.0, SellParser.amount("mil quinientos"))
        assertEquals(2000.0, SellParser.amount("dos mil"))
        assertEquals(1000.0, SellParser.amount("mil"))
        assertNull(SellParser.amount("pronto"))
    }

    @Test fun frase() {
        assertEquals(SellIntent("bici", 1500.0, null), SellParser.parse("Vende la bici en 1,500"))
        assertEquals(SellIntent("bici", 1500.0, "Juan"), SellParser.parse("vende la bici en mil quinientos a Juan"))
        assertEquals(SellIntent("bici", 1500.0, "Juan"), SellParser.parse("Vende mi bici en 1500 pesos a Juan"))
        assertNull(SellParser.parse("llama a Juan"))
    }

    @Test fun flujoCompleto() = runTest {
        val sent = mutableListOf<Pair<String, String>>()
        val asked = mutableListOf<String>()
        val r = SellItem(
            FakePaymentsApi(), src(EstadoCobro.ABIERTO, EstadoCobro.PAGADO),
            { b, t -> sent += b to t; true }, { asked += it; true }, sleep = {},
        ).run("u", SellIntent("bici", 1500.0, "Juan"))
        assertEquals(SellResult.Pagado(1500.0, "Ya te pagaron 1500"), r)
        assertEquals(1, sent.size)
        assertEquals("Juan", sent[0].first)
        assertTrue(sent[0].second.contains("http"))
        assertEquals(1, asked.size)
    }

    @Test fun sinConfirmacionNoEnvia() = runTest {
        var sent = false
        val r = SellItem(FakePaymentsApi(), src(EstadoCobro.PAGADO), { _, _ -> sent = true; true }, { false }, sleep = {})
            .run("u", SellIntent("bici", 1500.0, "Juan"))
        assertTrue(r is SellResult.Cancelado)
        assertTrue(!sent)
    }

    @Test fun sinCompradorPregunta() = runTest {
        val r = SellItem(FakePaymentsApi(), src(EstadoCobro.PAGADO), { _, _ -> true }, { true }, sleep = {})
            .run("u", SellIntent("bici", 1500.0, null))
        assertTrue(r is SellResult.NeedBuyer)
    }

    @Test fun falloDeEnvio() = runTest {
        val r = SellItem(FakePaymentsApi(), src(EstadoCobro.PAGADO), { _, _ -> false }, { true }, sleep = {})
            .run("u", SellIntent("bici", 1500.0, "Juan"))
        assertTrue(r is SellResult.Error)
    }

    @Test fun vencido() = runTest {
        val r = SellItem(FakePaymentsApi(), src(EstadoCobro.VENCIDO), { _, _ -> true }, { true }, sleep = {})
            .run("u", SellIntent("bici", 10.0, "Ana"))
        assertTrue(r is SellResult.Terminado && r.estado == EstadoCobro.VENCIDO)
    }
}
