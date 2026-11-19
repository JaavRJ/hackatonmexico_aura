package com.aura.mvp.presentation

/**
 * Textos compartidos de AURA (heurística de consistencia).
 *
 * Glosario:
 * - "petición": lo que la persona dice o escribe.
 * - "tarea": lo que AURA hace con esa petición.
 * - "AURA": el único nombre del asistente (no "el asistente").
 * - Puntos suspensivos con el carácter "…" para estados en curso.
 * - Botones de decisión: "Confirmar" o "Continuar" (verde) frente a "Cancelar" (rojo).
 */
object AuraTexts {
    const val LISTENING = "Te estoy escuchando…"
    const val SPEAKING = "AURA está hablando…"
    const val PROCESSING = "Procesando…"
    const val MIC_UNAVAILABLE = "Micrófono no disponible. Toca Prefiero escribir."
    const val PREPARING = "Preparando tu tarea…"
    const val WORKING = "Trabajando en eso…"

    const val CONFIRM = "Confirmar"
    const val CONTINUE = "Continuar"
    const val CANCEL = "Cancelar"
    const val CANCEL_TASK = "Cancelar tarea"

    const val TASK_DONE = "¡Listo! Tarea completada."
    const val TASK_CANCELLED = "Tarea cancelada"
    const val TASK_FAILED = "No pude completar la tarea. Intenta de nuevo."
    const val TAP_TO_FIX = "Toca para corregir tu petición."
}
