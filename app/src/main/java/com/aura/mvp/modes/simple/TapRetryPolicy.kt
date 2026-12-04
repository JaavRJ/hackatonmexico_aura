package com.aura.mvp.modes.simple

import com.aura.mvp.engine.contracts.ScreenSignature

/** Decisión pura: ¿el toque no hizo nada? (la pantalla de después es idéntica a la de antes). */
object TapRetryPolicy {

    /** Si no se pudo leer la pantalla de después ([after] null) no se sabe: no se reintenta. */
    fun screenUnchanged(before: ScreenSignature?, after: ScreenSignature?): Boolean =
        before != null && after != null && before == after
}
