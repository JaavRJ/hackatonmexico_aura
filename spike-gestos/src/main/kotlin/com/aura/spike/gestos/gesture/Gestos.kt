package com.aura.spike.gestos.gesture

/** Eventos que emite el clasificador hacia el resto de la app. */
enum class EventoGesto { IZQUIERDA, DERECHA, TERCERO, PAUSA }

/** Rasgos faciales que se calibran por separado. */
enum class Rasgo(val etiqueta: String) {
    MIRADA_IZQUIERDA("Mirar a la izquierda"),
    MIRADA_DERECHA("Mirar a la derecha"),
    BOCA("Abrir la boca"),
    CEJAS("Levantar las cejas"),
}

/** Nombres exactos de blendshapes de MediaPipe Face Landmarker (convencion ARKit). */
object Blendshape {
    const val OJO_MIRA_AFUERA_IZQ = "eyeLookOutLeft"
    const val OJO_MIRA_ADENTRO_IZQ = "eyeLookInLeft"
    const val OJO_MIRA_AFUERA_DER = "eyeLookOutRight"
    const val OJO_MIRA_ADENTRO_DER = "eyeLookInRight"
    const val MANDIBULA_ABIERTA = "jawOpen"
    const val CEJAS_INTERNAS_ARRIBA = "browInnerUp"
    const val PARPADEO_IZQ = "eyeBlinkLeft"
    const val PARPADEO_DER = "eyeBlinkRight"
}

/**
 * Convierte el mapa de blendshapes de un cuadro en puntajes 0..1 por rasgo.
 *
 * Izquierda/derecha son las del SUJETO (la persona mirando la camara). Si se comprobara que la
 * camara frontal entrega los lados invertidos, se activa [invertirLados] (la calibracion lo sugiere).
 */
object Puntajes {
    private fun v(m: Map<String, Float>, k: String): Float = m[k] ?: 0f

    fun miradaIzquierda(m: Map<String, Float>, invertirLados: Boolean = false): Float =
        if (!invertirLados) {
            (v(m, Blendshape.OJO_MIRA_AFUERA_IZQ) + v(m, Blendshape.OJO_MIRA_ADENTRO_DER)) / 2f
        } else {
            (v(m, Blendshape.OJO_MIRA_ADENTRO_IZQ) + v(m, Blendshape.OJO_MIRA_AFUERA_DER)) / 2f
        }

    fun miradaDerecha(m: Map<String, Float>, invertirLados: Boolean = false): Float =
        miradaIzquierda(m, !invertirLados)

    fun boca(m: Map<String, Float>): Float = v(m, Blendshape.MANDIBULA_ABIERTA)

    fun cejas(m: Map<String, Float>): Float = v(m, Blendshape.CEJAS_INTERNAS_ARRIBA)

    /** Ojos cerrados: ambos parpadeos altos a la vez (el minimo evita guinos). */
    fun ojosCerrados(m: Map<String, Float>): Float =
        minOf(v(m, Blendshape.PARPADEO_IZQ), v(m, Blendshape.PARPADEO_DER))

    fun deRasgo(r: Rasgo, m: Map<String, Float>, invertirLados: Boolean = false): Float = when (r) {
        Rasgo.MIRADA_IZQUIERDA -> miradaIzquierda(m, invertirLados)
        Rasgo.MIRADA_DERECHA -> miradaDerecha(m, invertirLados)
        Rasgo.BOCA -> boca(m)
        Rasgo.CEJAS -> cejas(m)
    }
}

/** Configuracion del clasificador (todos los tiempos en milisegundos). */
data class ConfigGestos(
    val umbralIzquierda: Float = 0.45f,
    val umbralDerecha: Float = 0.45f,
    val umbralBoca: Float = 0.50f,
    val umbralCejas: Float = 0.50f,
    /** Que rasgo dispara el evento TERCERO. */
    val terceroEs: Rasgo = Rasgo.BOCA,
    val sostenMs: Long = 600,
    val refractarioMs: Long = 1_000,
    val pausaMs: Long = 2_000,
    val umbralOjosCerrados: Float = 0.60f,
    /** Huecos de datos mas cortos que esto no reinician el sosten (perdida de un cuadro). */
    val toleranciaHuecoMs: Long = 150,
    val invertirLados: Boolean = false,
    /** Histeresis: tras disparar, solo se rearma si todos los puntajes bajan de esta fraccion del umbral. */
    val histeresisRearme: Float = 0.8f,
) {
    fun umbralDe(r: Rasgo): Float = when (r) {
        Rasgo.MIRADA_IZQUIERDA -> umbralIzquierda
        Rasgo.MIRADA_DERECHA -> umbralDerecha
        Rasgo.BOCA -> umbralBoca
        Rasgo.CEJAS -> umbralCejas
    }
}
