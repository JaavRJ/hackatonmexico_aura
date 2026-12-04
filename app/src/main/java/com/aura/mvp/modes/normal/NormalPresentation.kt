package com.aura.mvp.modes.normal

import com.aura.mvp.engine.contracts.BannerKind
import com.aura.mvp.engine.contracts.EngineState
import com.aura.mvp.engine.contracts.ResultBanner
import com.aura.mvp.presentation.AuraTexts

/** Qué debe ver la persona para un [EngineState] en el modo Normal. Pura: se prueba sin Android. */
sealed interface NormalPresentation {
    /** Sin cambios (Idle). */
    data object Nothing : NormalPresentation

    /** Hay una tarea en curso: bloquear el toque y mostrar [message] en la barra de estado. */
    data class Busy(val goal: String, val message: String, val acting: Boolean) : NormalPresentation

    data class Confirmation(val id: String, val question: String) : NormalPresentation

    /** La pregunta de aclaración va en la hoja inferior, con el micrófono reactivado. */
    data class Clarification(val question: String) : NormalPresentation

    /** Estado terminal con aviso. [success] true solo para una tarea completada con éxito. */
    data class Result(val banner: ResultBanner, val success: Boolean) : NormalPresentation
}

fun presentationFor(state: EngineState): NormalPresentation = when (state) {
    EngineState.Idle -> NormalPresentation.Nothing
    is EngineState.Thinking -> NormalPresentation.Busy(state.goal, state.status, acting = false)
    is EngineState.Acting -> NormalPresentation.Busy(state.goal, state.description, acting = true)
    is EngineState.NeedsConfirmation -> NormalPresentation.Confirmation(state.id, state.question)
    is EngineState.NeedsClarification -> NormalPresentation.Clarification(state.question)
    is EngineState.Done -> NormalPresentation.Result(
        ResultBanner(state.summary, if (state.success) BannerKind.SUCCESS else BannerKind.ERROR),
        success = state.success
    )
    is EngineState.Failed -> NormalPresentation.Result(ResultBanner(state.reason, BannerKind.ERROR), success = false)
    EngineState.Cancelled -> NormalPresentation.Result(ResultBanner(AuraTexts.TASK_CANCELLED, BannerKind.NEUTRAL), success = false)
}

/** Estados que se quedan hasta el siguiente Goal/Answer. */
fun EngineState.isTerminal(): Boolean = when (this) {
    is EngineState.Done, is EngineState.Failed, EngineState.Cancelled, is EngineState.NeedsClarification -> true
    else -> false
}
