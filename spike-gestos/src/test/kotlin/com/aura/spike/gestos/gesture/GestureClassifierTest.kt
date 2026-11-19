package com.aura.spike.gestos.gesture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GestureClassifierTest {

    private val paso = 33L // ~30 fps

    private val reposo: Map<String, Float> = mapOf(
        "eyeLookOutLeft" to 0.02f, "eyeLookInRight" to 0.02f,
        "eyeLookInLeft" to 0.02f, "eyeLookOutRight" to 0.02f,
        "jawOpen" to 0.03f, "browInnerUp" to 0.05f,
        "eyeBlinkLeft" to 0.05f, "eyeBlinkRight" to 0.05f,
    )
    private val miraIzq = reposo + mapOf("eyeLookOutLeft" to 0.8f, "eyeLookInRight" to 0.8f)
    private val miraDer = reposo + mapOf("eyeLookInLeft" to 0.8f, "eyeLookOutRight" to 0.8f)
    private val bocaAbierta = reposo + mapOf("jawOpen" to 0.8f)
    private val ojosCerrados = reposo + mapOf("eyeBlinkLeft" to 0.9f, "eyeBlinkRight" to 0.9f)

    /** Alimenta [cuadro] durante [duracionMs] desde [desde]; devuelve eventos con su instante. */
    private fun alimentar(
        c: GestureClassifier,
        cuadro: Map<String, Float>,
        desde: Long,
        duracionMs: Long,
    ): List<Pair<Long, EventoGesto>> {
        val eventos = mutableListOf<Pair<Long, EventoGesto>>()
        var t = desde
        while (t < desde + duracionMs) {
            c.procesar(cuadro, t)?.let { eventos += t to it }
            t += paso
        }
        return eventos
    }

    @Test
    fun `dispara izquierda tras el sosten minimo`() {
        val c = GestureClassifier()
        val ev = alimentar(c, miraIzq, 0, 1_000)
        assertEquals(1, ev.size)
        assertEquals(EventoGesto.IZQUIERDA, ev[0].second)
        assertTrue(ev[0].first >= 600, "No debe disparar antes del sosten: ${ev[0].first}")
    }

    @Test
    fun `dispara derecha y tercero con boca o cejas`() {
        val d = GestureClassifier()
        assertEquals(EventoGesto.DERECHA, alimentar(d, miraDer, 0, 1_000).single().second)

        val boca = GestureClassifier()
        assertEquals(EventoGesto.TERCERO, alimentar(boca, bocaAbierta, 0, 1_000).single().second)

        val cejas = GestureClassifier(ConfigGestos(terceroEs = Rasgo.CEJAS))
        val cejasArriba = reposo + mapOf("browInnerUp" to 0.9f)
        assertEquals(EventoGesto.TERCERO, alimentar(cejas, cejasArriba, 0, 1_000).single().second)
        // Con cejas como tercero, la boca ya no dispara.
        assertTrue(alimentar(GestureClassifier(ConfigGestos(terceroEs = Rasgo.CEJAS)), bocaAbierta, 0, 1_500).isEmpty())
    }

    @Test
    fun `un pico corto no dispara nada`() {
        val c = GestureClassifier()
        val ev = alimentar(c, miraIzq, 0, 300) + alimentar(c, reposo, 300, 1_000)
        assertTrue(ev.isEmpty())
    }

    @Test
    fun `mantener el gesto no repite hasta soltarlo`() {
        val c = GestureClassifier()
        val ev = alimentar(c, miraIzq, 0, 5_000)
        assertEquals(1, ev.size)
    }

    @Test
    fun `refractario impide un segundo disparo inmediato`() {
        val c = GestureClassifier(ConfigGestos(sostenMs = 300, refractarioMs = 1_000))
        val primero = alimentar(c, miraIzq, 0, 500).single()
        // Se suelta un instante y se repite enseguida: dentro del refractario no debe disparar.
        alimentar(c, reposo, 500, 100)
        val dentro = alimentar(c, miraIzq, 600, 300)
        assertTrue(dentro.isEmpty(), "Disparo dentro del refractario: $dentro")
        // Se mantiene hasta pasar el refractario: ahora si dispara (sigue armado tras soltar).
        val despues = alimentar(c, miraIzq, 900, 1_000)
        assertEquals(1, despues.size)
        assertTrue(despues[0].first - primero.first >= 1_000)
    }

    @Test
    fun `un parpadeo normal se ignora`() {
        val c = GestureClassifier()
        val ev = alimentar(c, reposo, 0, 500) +
            alimentar(c, ojosCerrados, 500, 250) + // parpadeo de 250 ms
            alimentar(c, reposo, 750, 1_000)
        assertTrue(ev.isEmpty())
    }

    @Test
    fun `un parpadeo durante la mirada reinicia el sosten`() {
        val c = GestureClassifier()
        val ev = alimentar(c, miraIzq, 0, 400) +
            alimentar(c, ojosCerrados, 400, 200) +
            alimentar(c, miraIzq, 600, 400) // 400 ms tras el parpadeo, menos que el sosten
        assertTrue(ev.isEmpty())
    }

    @Test
    fun `un giro breve de mirada no dispara`() {
        val c = GestureClassifier()
        val ev = alimentar(c, miraDer, 0, 400) + alimentar(c, reposo, 400, 600) + alimentar(c, miraDer, 1_000, 400)
        assertTrue(ev.isEmpty())
    }

    @Test
    fun `ojos cerrados dos segundos emiten pausa y pausan la deteccion`() {
        val c = GestureClassifier()
        val pausa = alimentar(c, ojosCerrados, 0, 2_500)
        assertEquals(1, pausa.size)
        assertEquals(EventoGesto.PAUSA, pausa[0].second)
        assertTrue(pausa[0].first >= 2_000)
        assertTrue(c.pausado)
        // En pausa, la mirada sostenida no dispara.
        assertTrue(alimentar(c, miraIzq, 3_000, 2_000).isEmpty())
    }

    @Test
    fun `repetir la pausa reanuda la deteccion`() {
        val c = GestureClassifier()
        alimentar(c, ojosCerrados, 0, 2_500)
        alimentar(c, reposo, 2_500, 500)
        val segunda = alimentar(c, ojosCerrados, 3_000, 2_500)
        assertEquals(EventoGesto.PAUSA, segunda.single().second)
        assertFalse(c.pausado)
        alimentar(c, reposo, 5_500, 500)
        assertEquals(EventoGesto.IZQUIERDA, alimentar(c, miraIzq, 6_000, 1_000).single().second)
    }

    @Test
    fun `sin rostro reinicia el sosten`() {
        val c = GestureClassifier()
        val ev = mutableListOf<EventoGesto>()
        var t = 0L
        while (t < 400) { c.procesar(miraIzq, t)?.let { ev += it }; t += paso }
        val finHueco = t + 300 // 300 ms sin rostro: mayor que la tolerancia a huecos
        while (t < finHueco) { c.procesar(null, t); t += paso }
        val fin = t + 400
        while (t < fin) { c.procesar(miraIzq, t)?.let { ev += it }; t += paso }
        assertTrue(ev.isEmpty())
    }

    @Test
    fun `invertir lados intercambia izquierda y derecha`() {
        val c = GestureClassifier(ConfigGestos(invertirLados = true))
        assertEquals(EventoGesto.DERECHA, alimentar(c, miraIzq, 0, 1_000).single().second)
    }

    @Test
    fun `huecos de un cuadro no reinician el sosten`() {
        val c = GestureClassifier()
        val ev = mutableListOf<EventoGesto>()
        var t = 0L
        var i = 0
        while (t < 1_000) {
            // Cada 5 cuadros hay uno por debajo del umbral (ruido del modelo).
            val cuadro = if (i % 5 == 4) reposo else miraIzq
            c.procesar(cuadro, t)?.let { ev += it }
            t += paso; i++
        }
        assertEquals(listOf(EventoGesto.IZQUIERDA), ev)
    }

    @Test
    fun `histeresis impide repetir cuando el puntaje oscila cerca del umbral`() {
        // Umbral 0.45: 0.50 / 0.44 / 0.50. El 0.44 no baja de 0.8 * umbral, asi que no rearma.
        val c = GestureClassifier(ConfigGestos(sostenMs = 300, refractarioMs = 100))
        val alto = reposo + mapOf("eyeLookOutLeft" to 0.5f, "eyeLookInRight" to 0.5f)
        val casi = reposo + mapOf("eyeLookOutLeft" to 0.44f, "eyeLookInRight" to 0.44f)
        val ev = mutableListOf<EventoGesto>()
        var t = 0L
        var i = 0
        while (t < 4_000) {
            val cuadro = if ((i / 3) % 2 == 0) alto else casi
            c.procesar(cuadro, t)?.let { ev += it }
            t += paso; i++
        }
        assertEquals(1, ev.size)
    }

    @Test
    fun `soltar por debajo de la histeresis rearma`() {
        val c = GestureClassifier(ConfigGestos(sostenMs = 300, refractarioMs = 100))
        val primero = alimentar(c, miraIzq, 0, 600)
        alimentar(c, reposo, 600, 300)
        val segundo = alimentar(c, miraIzq, 900, 600)
        assertEquals(1, primero.size)
        assertEquals(1, segundo.size)
    }

    @Test
    fun `un cuadro sobre el umbral y el siguiente 700 ms despues no disparan`() {
        val c = GestureClassifier()
        assertEquals(null, c.procesar(miraIzq, 0))
        assertEquals(null, c.procesar(miraIzq, 700))
    }
}
