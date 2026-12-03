package com.aura.mvp.engine.contracts

import android.content.Context

/** Normal hoy; Simple y Neuro-Switch después. Traduce entrada → eventos y estado → pantalla. */
interface InteractionMode {
    val id: String
    fun attach(engine: AuraEngine, host: OverlayHost)
    fun detach()
}

/**
 * Superficie de overlay que el servicio presta a los modos. Mínima a propósito:
 * la tarea B2 de la Fase 1 la amplía (montar ComposeView en TYPE_ACCESSIBILITY_OVERLAY).
 */
interface OverlayHost {
    val context: Context
}
