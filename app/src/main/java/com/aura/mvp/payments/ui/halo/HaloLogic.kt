package com.aura.mvp.payments.ui.halo

import androidx.compose.ui.graphics.Color
import kotlin.math.pow

/** Estado de un paso del indicador: palomita = hecho, reloj = ahora, número = falta. */
enum class PasoEstado(val descripcion: String) {
    Hecho("(hecho)"), Ahora("(ahora)"), Falta("(falta)"),
}

/** Estado de cada uno de [total] pasos cuando el paso [actual] (0-based) es el de ahora; pasado el último, todos hechos. */
fun pasosEstado(total: Int, actual: Int): List<PasoEstado> = List(total) { i ->
    when {
        i < actual -> PasoEstado.Hecho
        i == actual -> PasoEstado.Ahora
        else -> PasoEstado.Falta
    }
}

/** Fracción del medidor recortada a 0..1 (NaN = 0). */
fun medidorFraccion(f: Float): Float = if (f.isNaN()) 0f else f.coerceIn(0f, 1f)

private fun luminancia(c: Color): Double {
    fun lin(v: Float): Double = v.toDouble().let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
    return 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
}

/** Contraste WCAG 2.x entre dos colores opacos (1..21). */
fun contraste(a: Color, b: Color): Double {
    val la = luminancia(a); val lb = luminancia(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}
