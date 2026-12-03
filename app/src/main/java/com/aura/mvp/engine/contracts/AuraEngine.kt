package com.aura.mvp.engine.contracts

import kotlinx.coroutines.flow.StateFlow

/** Único orquestador. Dueño de la FSM; los modos solo observan [state] y llaman [send]. */
interface AuraEngine {
    val state: StateFlow<EngineState>

    /** No bloquea; seguro de llamar desde el hilo principal. */
    fun send(event: EngineEvent)
}
