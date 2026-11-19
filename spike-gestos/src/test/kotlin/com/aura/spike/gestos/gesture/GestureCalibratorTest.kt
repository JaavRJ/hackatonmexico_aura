package com.aura.spike.gestos.gesture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GestureCalibratorTest {

    private fun cuadro(vararg p: Pair<String, Float>): Map<String, Float> = mapOf(*p)

    private fun reposo(n: Int = 150) = List(n) { i ->
        // Ruido pequeno y determinista alrededor de 0.03.
        val r = 0.03f + (i % 5) * 0.005f
        cuadro(
            "eyeLookOutLeft" to r, "eyeLookInRight" to r, "eyeLookInLeft" to r, "eyeLookOutRight" to r,
            "jawOpen" to r, "browInnerUp" to r,
        )
    }

    private fun repeticion(clave: List<String>, valor: Float, n: Int = 60) =
        List(n) { cuadro(*clave.map { it to valor }.toTypedArray()) }

    private val izq = listOf("eyeLookOutLeft", "eyeLookInRight")
    private val der = listOf("eyeLookInLeft", "eyeLookOutRight")

    @Test
    fun `calcula el umbral como punto medio y marca distinguible`() {
        val reps = mapOf(
            Rasgo.MIRADA_IZQUIERDA to List(3) { repeticion(izq, 0.8f) },
            Rasgo.MIRADA_DERECHA to List(3) { repeticion(der, 0.7f) },
            Rasgo.BOCA to List(3) { repeticion(listOf("jawOpen"), 0.9f) },
            Rasgo.CEJAS to List(3) { repeticion(listOf("browInnerUp"), 0.6f) },
        )
        val res = GestureCalibrator().calibrar(reposo(), reps)
        val boca = res.rasgos.getValue(Rasgo.BOCA)
        assertTrue(boca.distinguible)
        // p95 del reposo es 0.05; mediana del gesto 0.9; punto medio 0.475.
        assertEquals(0.475f, boca.umbral, 0.01f)
        assertTrue(res.rasgos.values.all { it.distinguible })
        assertFalse(res.sugiereInvertirLados)
    }

    @Test
    fun `un gesto indistinguible del reposo se reporta`() {
        val reps = mapOf(
            Rasgo.MIRADA_IZQUIERDA to List(3) { repeticion(izq, 0.8f) },
            Rasgo.CEJAS to List(3) { repeticion(listOf("browInnerUp"), 0.10f) }, // casi igual al reposo
        )
        val res = GestureCalibrator().calibrar(reposo(), reps)
        val cejas = res.rasgos.getValue(Rasgo.CEJAS)
        assertFalse(cejas.distinguible)
        assertTrue(cejas.motivo.startsWith("Poca separacion"), cejas.motivo)
        assertTrue(res.rasgos.getValue(Rasgo.MIRADA_IZQUIERDA).distinguible)
    }

    @Test
    fun `una repeticion floja hace el gesto no distinguible`() {
        val reps = mapOf(
            Rasgo.BOCA to listOf(
                repeticion(listOf("jawOpen"), 0.9f),
                repeticion(listOf("jawOpen"), 0.9f),
                repeticion(listOf("jawOpen"), 0.2f), // la tercera no llega
            ),
        )
        val boca = GestureCalibrator().calibrar(reposo(), reps).rasgos.getValue(Rasgo.BOCA)
        assertFalse(boca.distinguible)
    }

    @Test
    fun `sin muestras el rasgo no es distinguible`() {
        val res = GestureCalibrator().calibrar(emptyList(), emptyMap())
        assertTrue(res.rasgos.values.none { it.distinguible })
    }

    @Test
    fun `detecta lados invertidos de la camara`() {
        // La persona mira a su izquierda pero el modelo activa los blendshapes del otro lado.
        val reps = mapOf(
            Rasgo.MIRADA_IZQUIERDA to List(3) { repeticion(der, 0.8f) },
            Rasgo.MIRADA_DERECHA to List(3) { repeticion(izq, 0.8f) },
        )
        val res = GestureCalibrator().calibrar(reposo(), reps)
        assertTrue(res.sugiereInvertirLados)
        assertTrue(res.aConfig().invertirLados)
    }

    @Test
    fun `aConfig elige como tercero el rasgo mas separable`() {
        val reps = mapOf(
            Rasgo.BOCA to List(3) { repeticion(listOf("jawOpen"), 0.5f) },
            Rasgo.CEJAS to List(3) { repeticion(listOf("browInnerUp"), 0.9f) },
        )
        val cfg = GestureCalibrator().calibrar(reposo(), reps).aConfig()
        assertEquals(Rasgo.CEJAS, cfg.terceroEs)
    }

    @Test
    fun `percentiles y mediana`() {
        val v = (1..100).map { it.toFloat() }
        assertEquals(95f, Estadistica.percentil(v, 95f))
        assertEquals(50.5f, Estadistica.mediana(v))
        assertEquals(0f, Estadistica.percentil(emptyList(), 95f))
    }

    @Test
    fun `ventana de metricas calcula fps y latencia`() {
        val m = MetricasVentana(2_000)
        for (t in 0..1_990 step 100) { m.registrarCuadro(t.toLong()); m.registrarLatencia(t.toLong(), 20f) }
        assertEquals(10f, m.fps(2_000), 0.6f)
        assertEquals(20f, m.latenciaMedia(), 0.01f)
        // Mucho despues, la ventana queda vacia.
        assertEquals(0f, m.fps(10_000), 0.001f)
    }

    @Test
    fun `con lados invertidos la mirada sigue siendo distinguible con umbral calibrado`() {
        val reps = mapOf(
            Rasgo.MIRADA_IZQUIERDA to List(3) { repeticion(der, 0.8f) },
            Rasgo.MIRADA_DERECHA to List(3) { repeticion(izq, 0.8f) },
        )
        val res = GestureCalibrator().calibrar(reposo(), reps)
        assertTrue(res.sugiereInvertirLados)
        for (r in listOf(Rasgo.MIRADA_IZQUIERDA, Rasgo.MIRADA_DERECHA)) {
            val x = res.rasgos.getValue(r)
            assertTrue(x.distinguible, "${r.name}: ${x.motivo}")
            // p95 de reposo 0.05 y gesto 0.8: punto medio 0.425, no el umbral por defecto 0.45.
            assertEquals(0.425f, x.umbral, 0.01f)
        }
        val cfg = res.aConfig()
        assertEquals(0.425f, cfg.umbralIzquierda, 0.01f)
        assertTrue(cfg.invertirLados)
    }

    @Test
    fun `los cuadros con ojos cerrados se excluyen de reposo y repeticiones`() {
        val cerrado = cuadro(
            "eyeBlinkLeft" to 0.9f, "eyeBlinkRight" to 0.9f,
            "eyeLookOutLeft" to 0.9f, "eyeLookInRight" to 0.9f, "jawOpen" to 0.9f, "browInnerUp" to 0.9f,
        )
        // Reposo con parpadeos contaminados (puntajes altos de mirada con el ojo cerrado).
        val reposoSucio = reposo() + List(30) { cerrado }
        val repsBoca = List(3) { repeticion(listOf("jawOpen"), 0.9f) + List(10) { cerrado.plus("jawOpen" to 0.0f) } }
        val res = GestureCalibrator().calibrar(reposoSucio, mapOf(Rasgo.BOCA to repsBoca))
        val boca = res.rasgos.getValue(Rasgo.BOCA)
        assertTrue(boca.distinguible, boca.motivo)
        assertEquals(0.05f, boca.p95Reposo, 0.01f)
        assertEquals(0.9f, boca.medianaGesto, 0.01f)
    }
}
