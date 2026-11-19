package com.aura.spike.gestos.gesture

/**
 * Clasifica micro-gestos a partir de blendshapes por cuadro. Kotlin puro, sin Android.
 *
 * Reglas:
 *  - Un gesto debe superar su umbral de forma continua durante [ConfigGestos.sostenMs].
 *  - Tras disparar hay un periodo refractario ([ConfigGestos.refractarioMs]) y ademas el gesto debe
 *    soltarse (bajar del umbral) antes de poder disparar otra vez: mantener la mirada no repite.
 *  - Con los ojos cerrados no se evalua ningun gesto (los blendshapes de mirada no son fiables con
 *    el parpado cerrado), de modo que un parpadeo normal no dispara nada.
 *  - Ojos cerrados de forma continua durante [ConfigGestos.pausaMs] emite PAUSA y alterna [pausado];
 *    en pausa solo se vigila el mismo gesto de pausa para reanudar.
 *
 * No es seguro entre hilos: llamar siempre desde el mismo hilo.
 */
class GestureClassifier(var config: ConfigGestos = ConfigGestos()) {

    var pausado: Boolean = false
        private set

    private var candidato: EventoGesto? = null
    private var inicioCandidato = 0L
    private var ultimoVistoCandidato = 0L
    private var armado = true
    private var ultimoDisparo = Long.MIN_VALUE / 2

    private var inicioCierre: Long? = null
    private var pausaYaEmitida = false

    /** Procesa un cuadro. [blend] nulo o vacio significa sin rostro. Devuelve el evento o null. */
    fun procesar(blend: Map<String, Float>?, tsMs: Long): EventoGesto? {
        if (blend.isNullOrEmpty()) {
            // Sin rostro: se tolera un hueco corto; uno largo lo detecta la regla de continuidad abajo.
            if (candidato != null && tsMs - ultimoVistoCandidato > config.toleranciaHuecoMs) candidato = null
            inicioCierre = null
            pausaYaEmitida = false
            return null
        }
        val cfg = config

        // --- Pausa: ojos cerrados de forma sostenida ---
        val cerrados = Puntajes.ojosCerrados(blend) >= cfg.umbralOjosCerrados
        if (cerrados) {
            val ini = inicioCierre ?: tsMs.also { inicioCierre = it }
            if (!pausaYaEmitida && tsMs - ini >= cfg.pausaMs) {
                pausaYaEmitida = true
                pausado = !pausado
                candidato = null
                armado = false
                ultimoDisparo = tsMs
                return EventoGesto.PAUSA
            }
        } else {
            inicioCierre = null
            pausaYaEmitida = false
        }
        if (pausado) return null
        if (cerrados) {
            candidato = null
            return null
        }

        // --- Gestos: el de mayor puntaje relativo a su umbral ---
        val activo = elegirActivo(blend, cfg)
        if (activo == null) {
            if (maxRelativo(blend, cfg) < cfg.histeresisRearme) armado = true
            if (candidato != null && tsMs - ultimoVistoCandidato > cfg.toleranciaHuecoMs) candidato = null
            return null
        }
        if (activo != candidato || tsMs - ultimoVistoCandidato > cfg.toleranciaHuecoMs) {
            candidato = activo
            inicioCandidato = tsMs
        }
        ultimoVistoCandidato = tsMs

        if (armado && tsMs - inicioCandidato >= cfg.sostenMs && tsMs - ultimoDisparo >= cfg.refractarioMs) {
            armado = false
            ultimoDisparo = tsMs
            candidato = null
            return activo
        }
        return null
    }

    /** Mayor puntaje relativo (puntaje / umbral) entre los tres gestos. */
    private fun maxRelativo(blend: Map<String, Float>, cfg: ConfigGestos): Float = maxOf(
        Puntajes.miradaIzquierda(blend, cfg.invertirLados) / cfg.umbralIzquierda,
        Puntajes.miradaDerecha(blend, cfg.invertirLados) / cfg.umbralDerecha,
        Puntajes.deRasgo(cfg.terceroEs, blend) / cfg.umbralDe(cfg.terceroEs),
    )

    private fun elegirActivo(blend: Map<String, Float>, cfg: ConfigGestos): EventoGesto? {
        var mejor: EventoGesto? = null
        var mejorRel = 0f
        fun evaluar(ev: EventoGesto, puntaje: Float, umbral: Float) {
            if (puntaje >= umbral) {
                val rel = puntaje / umbral
                if (rel > mejorRel) {
                    mejorRel = rel
                    mejor = ev
                }
            }
        }
        evaluar(EventoGesto.IZQUIERDA, Puntajes.miradaIzquierda(blend, cfg.invertirLados), cfg.umbralIzquierda)
        evaluar(EventoGesto.DERECHA, Puntajes.miradaDerecha(blend, cfg.invertirLados), cfg.umbralDerecha)
        evaluar(EventoGesto.TERCERO, Puntajes.deRasgo(cfg.terceroEs, blend), cfg.umbralDe(cfg.terceroEs))
        return mejor
    }

    fun reiniciar() {
        candidato = null
        armado = true
        pausado = false
        inicioCierre = null
        pausaYaEmitida = false
        ultimoDisparo = Long.MIN_VALUE / 2
    }
}
