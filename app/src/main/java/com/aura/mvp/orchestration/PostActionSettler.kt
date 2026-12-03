package com.aura.mvp.orchestration

import com.aura.mvp.engine.contracts.ScreenStabilizer
import com.aura.mvp.orchestration.agent.AgentAction

/**
 * Política de espera posterior a una acción física: sustituye las pausas fijas por
 * [ScreenStabilizer]. Pura (sin Android) para poder probarla con reloj virtual.
 *
 * Un `false` del estabilizador (video, animaciones o SystemUI con eventos continuos) significa
 * "seguir", nunca error: el bucle de percepción vuelve a leer la pantalla de todos modos.
 */
class PostActionSettler(private val stabilizer: ScreenStabilizer) {

    data class Policy(val quietMs: Long, val timeoutMs: Long)

    /** Ejecuta [gesture] suscrito a los cambios de pantalla y espera a que se estabilice. */
    suspend fun <T> runAndSettle(action: AgentAction, gesture: suspend () -> T): T {
        val policy = policyFor(action)
        // Suscribirse antes del gesto: el evento del toque puede emitirse antes de que empiece la espera.
        return stabilizer.runAndAwaitStable(policy.quietMs, policy.timeoutMs, gesture).first
    }

    /** Espera corta tras una excepción al ejecutar el gesto (la UI pudo mutar bajo nosotros). */
    suspend fun settleAfterFailure() {
        stabilizer.awaitStable(FAILURE.quietMs, FAILURE.timeoutMs)
    }

    companion object {
        // Quietud 250 ms: más corta que el tiempo típico de una transición de ventana (~300 ms) pero
        // suficiente para que la app procese el toque; las pausas fijas anteriores eran 400-500 ms.
        // Timeout 1.2 s: con video o animación continua cada paso espera el tope; se mantiene bajo para
        // no sumar demasiado en tareas de 12 pasos (revisión B1).
        val DEFAULT = Policy(quietMs = 250, timeoutMs = 1_200)

        // Escribir dispara varios eventos de contenido seguidos (teclado, sugerencias): quietud algo mayor.
        val TYPE_TEXT = Policy(quietMs = 300, timeoutMs = 1_200)

        // Abrir una app tarda más (arranque en frío, splash): timeout 3 s; con video continuo no conviene bloquear más el TouchLock. El bucle de percepción
        // aún espera hasta 5 s por nodos interactivos, así que este tope no es crítico.
        val LAUNCH = Policy(quietMs = 300, timeoutMs = 3_000)

        // Tras un fallo del gesto casi no hay cambios que esperar; solo una pausa breve.
        val FAILURE = Policy(quietMs = 250, timeoutMs = 1_000)

        fun policyFor(action: AgentAction): Policy = when (action) {
            is AgentAction.DiagnoseAndLaunchApp -> LAUNCH
            is AgentAction.TypeText -> TYPE_TEXT
            else -> DEFAULT
        }
    }
}
