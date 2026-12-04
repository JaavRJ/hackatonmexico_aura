package com.aura.mvp.orchestration

import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.delay

/**
 * Espera a que la pantalla deje de moverse antes de que el modelo decida.
 *
 * El estabilizador escucha eventos de accesibilidad, pero algunas animaciones (el selector de hora del
 * Reloj al abrirse) no los emiten: la lectura salía a mitad de la entrada, con la ventana de atrás aún
 * presente y los botones en otra posición. Al tocar, la revisión de identidad (con razón) rechazaba el
 * botón movido y la tarea se enredaba creando alarmas de más.
 *
 * Aquí se lee otra vez tras [intervalMs]: si la huella (que incluye las posiciones) coincide, la pantalla
 * está quieta. Si no, se sigue hasta [maxMs] y se devuelve la última lectura (video o animación continua).
 * Pura salvo [capture] para probarla con reloj virtual.
 */
internal object SteadyScreen {
    const val INTERVAL_MS = 150L
    const val MAX_MS = 1_500L

    suspend fun await(
        first: ScreenState,
        intervalMs: Long = INTERVAL_MS,
        maxMs: Long = MAX_MS,
        capture: suspend () -> ScreenState
    ): ScreenState {
        // Sin huella (estados armados a mano) no hay con qué comparar.
        if (first.stateHash.isEmpty()) return first
        var previous = first
        var waited = 0L
        while (waited < maxMs) {
            delay(intervalMs)
            waited += intervalMs
            val next = capture()
            // Lectura vacía: la pantalla sigue cambiando (o no se ve); seguir esperando con la anterior.
            if (next.nodes.isEmpty()) continue
            if (next.stateHash == previous.stateHash) return next
            previous = next
        }
        return previous
    }
}
