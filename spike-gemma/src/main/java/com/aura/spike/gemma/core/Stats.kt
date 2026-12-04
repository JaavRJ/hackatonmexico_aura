package com.aura.spike.gemma.core

import kotlin.math.ceil

/** Estadisticas simples para resumir las N ejecuciones de cada benchmark. Sin dependencias de Android. */
object Stats {

    /**
     * Percentil por el metodo "nearest-rank": el menor valor tal que al menos p% de las
     * muestras es menor o igual. Con N=5, p50 = 3er valor y p90 = 5to valor.
     */
    fun percentile(valores: List<Double>, p: Double): Double? {
        require(p in 0.0..100.0) { "p fuera de rango: $p" }
        if (valores.isEmpty()) return null
        val ordenados = valores.sorted()
        val rango = ceil(p / 100.0 * ordenados.size).toInt().coerceIn(1, ordenados.size)
        return ordenados[rango - 1]
    }

    fun p50(valores: List<Double>): Double? = percentile(valores, 50.0)

    fun p90(valores: List<Double>): Double? = percentile(valores, 90.0)

    fun media(valores: List<Double>): Double? =
        if (valores.isEmpty()) null else valores.sum() / valores.size

    /** Resumen de un benchmark: latencias y tasa de JSON valido sobre las ejecuciones dadas. */
    data class Resumen(
        val benchmark: String,
        val ejecuciones: Int,
        val validas: Int,
        val latenciaP50Ms: Double?,
        val latenciaP90Ms: Double?,
        val primerTokenP50Ms: Double?,
        val tokensPorSegundoMedia: Double?,
        val pssMaxMb: Double?
    ) {
        val tasaValidez: Double get() = if (ejecuciones == 0) 0.0 else validas.toDouble() / ejecuciones
    }

    fun resumir(benchmark: String, filas: List<FilaResultado>): Resumen {
        val ok = filas.filter { it.error == null }
        return Resumen(
            benchmark = benchmark,
            ejecuciones = filas.size,
            validas = filas.count { it.jsonValido },
            latenciaP50Ms = p50(ok.map { it.latenciaTotalMs.toDouble() }),
            latenciaP90Ms = p90(ok.map { it.latenciaTotalMs.toDouble() }),
            primerTokenP50Ms = p50(ok.mapNotNull { it.primerTokenMs?.toDouble() }),
            tokensPorSegundoMedia = media(ok.mapNotNull { it.tokensPorSegundo }),
            pssMaxMb = filas.mapNotNull { it.pssMb }.maxOrNull()
        )
    }
}
