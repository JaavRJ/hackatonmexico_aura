package com.aura.spike.gestos.gesture

/** Resultado de calibrar un rasgo. */
data class ResultadoRasgo(
    val rasgo: Rasgo,
    val umbral: Float,
    val p95Reposo: Float,
    val medianaGesto: Float,
    val distinguible: Boolean,
    val motivo: String,
)

data class ResultadoCalibracion(
    val rasgos: Map<Rasgo, ResultadoRasgo>,
    /** La mirada parece venir con los lados invertidos respecto al supuesto por defecto. */
    val sugiereInvertirLados: Boolean,
) {
    /** Aplica umbrales; el tercero es el mejor distinguible entre boca y cejas. */
    fun aConfig(base: ConfigGestos = ConfigGestos()): ConfigGestos {
        fun u(r: Rasgo, defecto: Float) = rasgos[r]?.takeIf { it.distinguible }?.umbral ?: defecto
        val boca = rasgos[Rasgo.BOCA]
        val cejas = rasgos[Rasgo.CEJAS]
        val tercero = when {
            boca != null && cejas != null && boca.distinguible && cejas.distinguible ->
                if (boca.medianaGesto - boca.p95Reposo >= cejas.medianaGesto - cejas.p95Reposo) Rasgo.BOCA else Rasgo.CEJAS
            cejas?.distinguible == true -> Rasgo.CEJAS
            else -> Rasgo.BOCA
        }
        return base.copy(
            umbralIzquierda = u(Rasgo.MIRADA_IZQUIERDA, base.umbralIzquierda),
            umbralDerecha = u(Rasgo.MIRADA_DERECHA, base.umbralDerecha),
            umbralBoca = u(Rasgo.BOCA, base.umbralBoca),
            umbralCejas = u(Rasgo.CEJAS, base.umbralCejas),
            terceroEs = tercero,
            invertirLados = sugiereInvertirLados,
        )
    }
}

/**
 * Calibracion por persona en Kotlin puro.
 *
 * Entrada: cuadros (mapas de blendshapes) en reposo y, por rasgo, una lista de repeticiones
 * (cada una es la lista de cuadros capturados mientras la persona hacia el gesto).
 * Umbral = punto medio entre el p95 del reposo y la mediana de los picos del gesto.
 * Distinguible si la separacion es suficiente y TODAS las repeticiones superan el umbral.
 */
class GestureCalibrator(
    private val separacionMinima: Float = 0.15f,
    private val umbralMinimo: Float = 0.10f,
    private val umbralMaximo: Float = 0.95f,
    /** Percentil de los cuadros de cada repeticion que se toma como valor del gesto (ignora el arranque). */
    private val percentilRepeticion: Float = 75f,
    /** Cuadros con los ojos cerrados (puntaje >= este valor) se descartan: la mirada no es fiable. */
    private val umbralOjosCerrados: Float = ConfigGestos().umbralOjosCerrados,
) {
    fun calibrar(
        reposo: List<Map<String, Float>>,
        repeticionesCrudas: Map<Rasgo, List<List<Map<String, Float>>>>,
    ): ResultadoCalibracion {
        val abiertos = { f: Map<String, Float> -> Puntajes.ojosCerrados(f) < umbralOjosCerrados }
        val reposoLimpio = reposo.filter(abiertos)
        val repeticiones = repeticionesCrudas.mapValues { (_, reps) -> reps.map { it.filter(abiertos) } }
        // La inversion se decide primero para que los puntajes de mirada usen el lado correcto.
        val invertir = sugerirInversion(repeticiones)
        val resultados = mutableMapOf<Rasgo, ResultadoRasgo>()
        for (rasgo in Rasgo.values()) {
            val reps = repeticiones[rasgo].orEmpty().filter { it.isNotEmpty() }
            resultados[rasgo] = calibrarRasgo(rasgo, reposoLimpio, reps, invertir)
        }
        return ResultadoCalibracion(resultados, invertir)
    }

    private fun calibrarRasgo(
        rasgo: Rasgo,
        reposo: List<Map<String, Float>>,
        reps: List<List<Map<String, Float>>>,
        invertir: Boolean,
    ): ResultadoRasgo {
        if (reposo.isEmpty() || reps.isEmpty()) {
            return ResultadoRasgo(rasgo, 0f, 0f, 0f, false, "Faltan muestras")
        }
        val p95 = Estadistica.percentil(reposo.map { Puntajes.deRasgo(rasgo, it, invertir) }, 95f)
        val picos = reps.map { rep ->
            Estadistica.percentil(rep.map { Puntajes.deRasgo(rasgo, it, invertir) }, percentilRepeticion)
        }
        val mediana = Estadistica.mediana(picos)
        val umbral = (p95 + mediana) / 2f
        val sep = mediana - p95
        val motivo: String? = when {
            sep < separacionMinima -> "Poca separacion (%.2f < %.2f)".format(sep, separacionMinima)
            umbral < umbralMinimo -> "Umbral demasiado bajo (%.2f)".format(umbral)
            umbral > umbralMaximo -> "Umbral demasiado alto (%.2f)".format(umbral)
            picos.any { it < umbral } -> "Una repeticion no llego al umbral"
            else -> null
        }
        return ResultadoRasgo(rasgo, umbral, p95, mediana, motivo == null, motivo ?: "OK")
    }

    private fun sugerirInversion(repeticiones: Map<Rasgo, List<List<Map<String, Float>>>>): Boolean {
        fun med(r: Rasgo, f: (Map<String, Float>) -> Float): Float {
            val reps = repeticiones[r].orEmpty().filter { it.isNotEmpty() }
            return Estadistica.mediana(reps.map { rep -> Estadistica.percentil(rep.map(f), percentilRepeticion) })
        }
        val izqNormal = med(Rasgo.MIRADA_IZQUIERDA) { Puntajes.miradaIzquierda(it, false) }
        val izqInv = med(Rasgo.MIRADA_IZQUIERDA) { Puntajes.miradaIzquierda(it, true) }
        val derNormal = med(Rasgo.MIRADA_DERECHA) { Puntajes.miradaDerecha(it, false) }
        val derInv = med(Rasgo.MIRADA_DERECHA) { Puntajes.miradaDerecha(it, true) }
        // Se invierte solo si, en ambos lados, el supuesto contrario explica claramente mejor los datos.
        return izqInv - izqNormal > 0.1f && derInv - derNormal > 0.1f
    }
}
