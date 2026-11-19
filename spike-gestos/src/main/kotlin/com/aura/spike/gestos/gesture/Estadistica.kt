package com.aura.spike.gestos.gesture

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Utilidades estadisticas en Kotlin puro. */
object Estadistica {
    /** Percentil por rango mas cercano; [p] entre 0 y 100. Lista vacia devuelve 0. */
    fun percentil(valores: List<Float>, p: Float): Float {
        if (valores.isEmpty()) return 0f
        val orden = valores.sorted()
        val idx = ceil(p / 100f * orden.size).toInt() - 1
        return orden[min(max(idx, 0), orden.size - 1)]
    }

    fun mediana(valores: List<Float>): Float {
        if (valores.isEmpty()) return 0f
        val o = valores.sorted()
        val n = o.size
        return if (n % 2 == 1) o[n / 2] else (o[n / 2 - 1] + o[n / 2]) / 2f
    }
}

/** Ventana deslizante para FPS y latencia; recibe los tiempos desde afuera (testeable). */
class MetricasVentana(private val ventanaMs: Long = 2_000) {
    private val cuadros = ArrayDeque<Long>()
    private val latencias = ArrayDeque<Pair<Long, Float>>()

    @Synchronized
    fun registrarCuadro(ahoraMs: Long) {
        cuadros.addLast(ahoraMs)
        recortar(ahoraMs)
    }

    @Synchronized
    fun registrarLatencia(ahoraMs: Long, latenciaMs: Float) {
        latencias.addLast(ahoraMs to latenciaMs)
        recortar(ahoraMs)
    }

    @Synchronized
    fun fps(ahoraMs: Long): Float {
        recortar(ahoraMs)
        return cuadros.size * 1000f / ventanaMs
    }

    @Synchronized
    fun latenciaMedia(): Float = if (latencias.isEmpty()) 0f else latencias.map { it.second }.average().toFloat()

    @Synchronized
    fun latenciaP95(): Float = Estadistica.percentil(latencias.map { it.second }, 95f)

    private fun recortar(ahoraMs: Long) {
        while (cuadros.isNotEmpty() && ahoraMs - cuadros.first() > ventanaMs) cuadros.removeFirst()
        while (latencias.isNotEmpty() && ahoraMs - latencias.first().first > ventanaMs) latencias.removeFirst()
    }
}
