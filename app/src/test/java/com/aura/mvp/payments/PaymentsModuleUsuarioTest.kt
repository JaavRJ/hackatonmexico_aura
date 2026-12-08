package com.aura.mvp.payments

import com.aura.mvp.payments.api.EstadoVinculo
import com.aura.mvp.payments.api.RespaldoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaymentsModuleUsuarioTest {
    @Test fun usaCelularGuardado() = assertEquals("5512345678", PaymentsModule.resolveUsuario("5512345678"))
    @Test fun sinCelularCaeEnLaura() {
        assertEquals("laura", PaymentsModule.resolveUsuario(null))
        assertEquals("laura", PaymentsModule.resolveUsuario(" "))
    }
    @Test fun vinculoDelTutor() {
        val rs = listOf(
            RespaldoItem("v1", "Ana", "5500000001", EstadoVinculo.VERIFICADO),
            RespaldoItem("v2", "Luis", "5500000002", EstadoVinculo.VERIFICADO),
        )
        assertEquals("v2", PaymentsModule.vinculoDe(rs, "5500000002"))
        assertNull(PaymentsModule.vinculoDe(rs, "5599999999"))
    }
}
