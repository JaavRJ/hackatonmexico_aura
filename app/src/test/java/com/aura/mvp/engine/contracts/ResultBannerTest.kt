package com.aura.mvp.engine.contracts

import com.aura.mvp.presentation.AuraTexts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ResultBannerTest {

    @Test fun `exito lleva la marca`() {
        val b = ResultBanner("Listo", BannerKind.SUCCESS)
        assertEquals("✓  Listo", b.displayText)
        assertEquals("Listo", b.contentDescription)
    }

    @Test fun `neutral va sin adornos`() {
        val b = ResultBanner("Tarea cancelada", BannerKind.NEUTRAL)
        assertEquals("Tarea cancelada", b.displayText)
        assertEquals("Tarea cancelada", b.contentDescription)
    }

    @Test fun `error invita a corregir`() {
        val b = ResultBanner("Falló", BannerKind.ERROR)
        assertEquals("Falló\n${AuraTexts.TAP_TO_FIX}", b.displayText)
        assertEquals("Falló. ${AuraTexts.TAP_TO_FIX}", b.contentDescription)
    }

    @Test fun `autodescarte minimo 4 s`() {
        assertEquals(4_000L, ResultBanner("corto", BannerKind.SUCCESS).autoDismissMs)
    }

    @Test fun `autodescarte crece con el texto`() {
        assertEquals(60 * 85L, ResultBanner("x".repeat(60), BannerKind.SUCCESS).autoDismissMs)
    }

    @Test fun `autodescarte maximo 8 s`() {
        assertEquals(8_000L, ResultBanner("x".repeat(500), BannerKind.ERROR).autoDismissMs)
    }
}
