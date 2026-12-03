package com.aura.mvp.engine.contracts

/** Reemplaza las pausas fijas: espera a que la pantalla deje de cambiar. */
interface ScreenStabilizer {
    /**
     * Suspende hasta que pasen [quietMs] sin eventos de cambio de ventana/contenido.
     * @return true si se estabilizó; false si se alcanzó [timeoutMs] con eventos continuos.
     * Nunca tarda más de [timeoutMs] (+ tolerancia del despachador). Cancelable.
     */
    suspend fun awaitStable(quietMs: Long = 300, timeoutMs: Long = 3_000): Boolean
}
