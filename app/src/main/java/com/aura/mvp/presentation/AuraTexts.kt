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

    // ── Política de la Fase 2: sin internet o solo en el teléfono ──
    const val THINKING_OFFLINE = "Pensando sin internet…"
    const val THINKING_LOCAL_ONLY = "Pensando en tu teléfono…"

    private const val SIMPLE_THINGS = "cosas sencillas, como abrir aplicaciones o la linterna"
    private const val ENABLE_OFFLINE_HINT = "Para que entienda más, activa «Usar AURA sin internet» en la app de AURA."

    /** Sin el modo sin internet listo; [offline] false significa que sí hay internet pero la persona eligió Solo en el teléfono. */
    fun offlineSimpleOnly(offline: Boolean): String =
        if (offline) "Sin internet solo puedo hacer $SIMPLE_THINGS. $ENABLE_OFFLINE_HINT"
        else "En modo Solo en el teléfono, por ahora solo puedo hacer $SIMPLE_THINGS. Para que entienda más, abre la app de AURA y descarga el ayudante del teléfono."

    fun offlineCannotSendMessage(offline: Boolean, contact: String?): String {
        val who = contact?.trim()?.takeIf { it.isNotEmpty() }?.let { " a $it" } ?: ""
        return if (offline) "Entendí que quieres mandar un mensaje$who, pero sin internet todavía no puedo enviarlo."
        else "Entendí que quieres mandar un mensaje$who, pero en modo Solo en el teléfono todavía no puedo enviarlo."
    }

    fun offlineCannotSearch(offline: Boolean): String =
        if (offline) "Para buscar necesito internet."
        else "En modo Solo en el teléfono no puedo buscar. Para eso necesito internet."

    fun offlineNotUnderstood(offline: Boolean): String =
        if (offline) "No te entendí bien. Sin internet solo puedo abrir aplicaciones. ¿Me lo dices de otra forma?"
        else "No te entendí bien. En modo Solo en el teléfono solo puedo abrir aplicaciones. ¿Me lo dices de otra forma?"
}
