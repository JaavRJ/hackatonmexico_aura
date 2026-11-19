package com.aura.spike.gemma.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StatsCsvTest {

    @Test
    fun `p50 y p90 con cinco muestras`() {
        val v = listOf(50.0, 10.0, 30.0, 20.0, 40.0)
        assertEquals(30.0, Stats.p50(v))
        assertEquals(50.0, Stats.p90(v))
        assertEquals(10.0, Stats.percentile(v, 0.0))
    }

    @Test
    fun `lista vacia da null y p invalido falla`() {
        assertNull(Stats.p50(emptyList()))
        assertNull(Stats.media(emptyList()))
        assertThrows(IllegalArgumentException::class.java) { Stats.percentile(listOf(1.0), 101.0) }
    }

    @Test
    fun `una sola muestra`() {
        assertEquals(7.0, Stats.p90(listOf(7.0)))
    }

    private fun fila(lat: Long, valido: Boolean, error: String? = null) = FilaResultado(
        "b", "c", 1, "CPU", 1000, 200, lat, 10.0, 20, 900.0, valido, if (valido) "ok" else "mal", error
    )

    @Test
    fun `resumen ignora filas con error para latencias pero cuenta validas`() {
        val r = Stats.resumir(
            "b",
            listOf(fila(100, true), fila(200, true), fila(300, false), fila(0, false, "boom"))
        )
        assertEquals(4, r.ejecuciones)
        assertEquals(2, r.validas)
        assertEquals(0.5, r.tasaValidez)
        assertEquals(200.0, r.latenciaP50Ms)
        assertEquals(300.0, r.latenciaP90Ms)
        assertEquals(900.0, r.pssMaxMb)
    }

    @Test
    fun `csv escapa comas y comillas`() {
        assertEquals("\"a,b\"", CsvResultados.escapar("a,b"))
        assertEquals("\"di \"\"hola\"\"\"", CsvResultados.escapar("di \"hola\""))
        assertEquals("plano", CsvResultados.escapar("plano"))
    }

    @Test
    fun `csv completo tiene encabezado y una linea por fila`() {
        val csv = CsvResultados.completo(listOf(fila(100, false)))
        val lineas = csv.trim().lines()
        assertEquals(2, lineas.size)
        assertTrue(lineas[0].startsWith("benchmark,caso,iteracion"))
        assertEquals(CsvResultados.ENCABEZADO.size, lineas[0].split(",").size)
        assertTrue(lineas[1].contains("false"))
    }

    @Test
    fun `tokens por segundo estimados`() {
        // 40 caracteres ~ 10 tokens en 500 ms de decodificacion = 20 tok/s
        val t = Benchmarks.tokensPorSegundoEstimado("x".repeat(40), 500, 1000)
        assertEquals(20.0, t!!, 0.001)
        assertNull(Benchmarks.tokensPorSegundoEstimado("", 0, 1000))
        assertNull(Benchmarks.tokensPorSegundoEstimado("hola", 1000, 1000))
    }
}
