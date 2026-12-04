package com.aura.mvp.engine.contracts

/**
 * Lo que los modos envían al motor.
 *
 * La revisión previa de la petición («Revisa tu petición») y la elección de app de mensajería
 * las resuelve el modo ANTES de mandar [Goal]: el motor recibe la petición ya final.
 */
sealed interface EngineEvent {
    /** Nueva petición. Cancela cualquier tarea en curso antes de arrancar. [turbo] = preferencia de la persona. */
    data class Goal(val text: String, val turbo: Boolean = false) : EngineEvent

    /** Respuesta a [EngineState.NeedsClarification]; el motor la combina con la petición original. */
    data class Answer(val text: String) : EngineEvent

    /** Respuesta a [EngineState.NeedsConfirmation]. Un [id] que no coincide con la confirmación pendiente se ignora. */
    data class Confirm(val id: String, val approved: Boolean) : EngineEvent

    /** Cancela la tarea en curso. Ninguna acción física se ejecuta después de procesarlo. */
    data object Cancel : EngineEvent
}
