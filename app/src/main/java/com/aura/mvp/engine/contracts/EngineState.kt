package com.aura.mvp.engine.contracts

import com.aura.mvp.orchestration.agent.AgentAction

/**
 * Lo que los modos dibujan. Un solo flujo de estados para toda la app.
 *
 * Transiciones válidas (las garantiza [AuraEngine]):
 *  Idle → Thinking → (Acting ↔ Thinking)* → Done | Failed | Cancelled | NeedsClarification
 *  Thinking/Acting → NeedsConfirmation → (Thinking/Acting | Cancelled | Failed)
 *  Cualquier estado activo → Cancelled al recibir [EngineEvent.Cancel].
 *  Los estados terminales (Done, Failed, Cancelled, NeedsClarification) se quedan hasta el siguiente Goal/Answer.
 */
sealed interface EngineState {
    data object Idle : EngineState

    /** El motor lee la pantalla o consulta al modelo. [status] es texto para la persona (p. ej. «Buscando el siguiente paso…»). */
    data class Thinking(val goal: String, val status: String) : EngineState

    /** Hay una acción física en curso: el modo debe bloquear el toque y mostrar [description]. */
    data class Acting(val goal: String, val description: String) : EngineState

    /** El modelo pidió más datos. [goal] es la petición original (contexto para la respuesta). */
    data class NeedsClarification(val goal: String, val question: String) : EngineState

    /** Acción sensible: el motor está suspendido hasta recibir [EngineEvent.Confirm] con este [id]. */
    data class NeedsConfirmation(val id: String, val question: String) : EngineState

    /**
     * Tarea terminada. [summary] ya está listo para mostrarse (mismos textos que hoy da el overlay).
     * [action] es la última acción, por si un modo quiere personalizar la presentación.
     */
    data class Done(val summary: String, val success: Boolean, val action: AgentAction? = null) : EngineState

    /** Error con mensaje para la persona (conexión, pantalla ilegible, acción final no verificada…). */
    data class Failed(val reason: String) : EngineState

    /** La persona canceló (botón Cancelar, confirmación rechazada o evento Cancel). */
    data object Cancelled : EngineState
}
