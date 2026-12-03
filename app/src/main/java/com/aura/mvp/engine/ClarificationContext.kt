package com.aura.mvp.engine

/** Regla pura para combinar la petición original con la aclaración (misma que hoy usa el overlay). */
object ClarificationContext {
    fun combine(originalGoal: String?, answer: String): String =
        if (!originalGoal.isNullOrBlank()) "$originalGoal. El usuario aclara: $answer" else answer
}
