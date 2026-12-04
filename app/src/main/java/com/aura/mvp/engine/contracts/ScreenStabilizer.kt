package com.aura.mvp.engine.contracts

/** Reemplaza las pausas fijas: espera a que la pantalla deje de cambiar. */
interface ScreenStabilizer {
    /**
     * Suspende hasta que pasen [quietMs] sin eventos de cambio de ventana/contenido.
     * @return true si se estabilizó; false si se alcanzó [timeoutMs] con eventos continuos.
     * Nunca tarda más de [timeoutMs] (+ tolerancia del despachador). Cancelable.
     */
    suspend fun awaitStable(quietMs: Long = 300, timeoutMs: Long = 3_000): Boolean

    /**
     * Ejecuta [block] (p. ej. un gesto) y luego espera estabilidad, sin perder los eventos
     * que el propio gesto provoque: la implementación debe suscribirse ANTES de ejecutar [block],
     * contar como "cambio" los eventos emitidos durante él y medir [quietMs]/[timeoutMs] desde que
     * [block] termina. Devuelve el resultado de [block] y el booleano de [awaitStable].
     *
     * Tiene implementación por defecto (ejecutar y luego [awaitStable]) para no romper otras
     * implementaciones; esa versión por defecto SÍ puede perder el evento del gesto.
     */
    suspend fun <T> runAndAwaitStable(
        quietMs: Long = 300,
        timeoutMs: Long = 3_000,
        block: suspend () -> T,
    ): Pair<T, Boolean> {
        val result = block()
        return result to awaitStable(quietMs, timeoutMs)
    }
}
