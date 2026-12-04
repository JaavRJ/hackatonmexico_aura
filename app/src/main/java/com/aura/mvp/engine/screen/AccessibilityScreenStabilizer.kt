package com.aura.mvp.engine.screen

import com.aura.mvp.engine.contracts.ScreenStabilizer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Implementa [ScreenStabilizer] sobre una fuente de "ticks" de cambio de pantalla.
 *
 * La lógica es pura (sin Android): usa solo corrutinas, así que con `runTest` el tiempo es virtual.
 * En producción [changes] es `AuraAccessibilityService.screenChanges`.
 */
class AccessibilityScreenStabilizer(
    private val changes: Flow<Long>,
) : ScreenStabilizer {

    override suspend fun awaitStable(quietMs: Long, timeoutMs: Long): Boolean =
        runAndAwaitStable(quietMs, timeoutMs) { }.second

    override suspend fun <T> runAndAwaitStable(
        quietMs: Long,
        timeoutMs: Long,
        block: suspend () -> T,
    ): Pair<T, Boolean> = coroutineScope {
        // CONFLATED: basta saber que hubo al menos un cambio desde la última lectura.
        val pending = Channel<Unit>(Channel.CONFLATED)
        // UNDISPATCHED: la suscripción queda activa antes de ejecutar [block] y de contar quietud.
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            changes.collect { pending.trySend(Unit) }
        }
        try {
            // Los eventos emitidos durante [block] quedan en [pending] y reinician la ventana abajo.
            val result = block()
            val stable = withTimeoutOrNull(timeoutMs) {
                // Cada cambio reinicia la ventana de quietud; null en receive = pasaron quietMs en calma.
                while (withTimeoutOrNull(quietMs) { pending.receive() } != null) { /* reiniciar */ }
                true
            }
            result to (stable == true)
        } finally {
            collector.cancel()
            pending.close()
        }
    }
}
