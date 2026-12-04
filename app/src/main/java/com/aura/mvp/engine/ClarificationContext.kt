package com.aura.mvp.engine

/** Regla pura para combinar la petición original con la aclaración (misma que hoy usa el overlay). */
object ClarificationContext {
    /**
     * Pista del modo Simple al final del objetivo: «(empieza por «Add alarm»)». Sirve solo al empezar; si sigue
     * en el objetivo tras una aclaración, el agente vuelve a tocar ese botón después de guardar (en el emulador
     * creaba una segunda alarma a la 1:00).
     */
    fun startHint(label: String) = " (empieza por «$label»)"
    private val START_HINT = Regex(""" \(empieza por «[^»]*»\)""")

    fun combine(originalGoal: String?, answer: String): String {
        val goal = originalGoal?.replace(START_HINT, "")?.trim()
        return if (!goal.isNullOrBlank()) "$goal. El usuario aclara: $answer" else answer
    }
}
