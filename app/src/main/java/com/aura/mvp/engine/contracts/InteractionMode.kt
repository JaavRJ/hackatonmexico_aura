package com.aura.mvp.engine.contracts

/** Normal hoy; Simple y Neuro-Switch después. Traduce entrada → eventos y estado → pantalla. */
interface InteractionMode {
    val id: String
    fun attach(engine: AuraEngine, host: OverlayHost)
    fun detach()
}
