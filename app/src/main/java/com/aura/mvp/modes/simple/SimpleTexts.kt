package com.aura.mvp.modes.simple

/** Textos del modo Simple (español de México, sin tecnicismos). Los usan el modo y la ventana. */
object SimpleTexts {
    const val PREPARING = "Preparando tu pantalla…"
    const val PREPARING_SHORT = "Preparando…"
    const val WORKING_NOTE = "AURA lo está haciendo por ti. No necesitas tocar nada."
    const val EXIT = "Ver la app como es"
    const val VOICE = "Decirlo con mi voz"
    const val SENSITIVE_NOTE = "Te pido confirmar"
    const val WHAT_TO_DO = "¿Qué quieres hacer?"
    const val LISTENING = "Te escucho. Di qué quieres hacer."
    const val NOT_UNDERSTOOD = "No te escuché bien. Toca «Decirlo con mi voz» para intentarlo otra vez."
    const val MIC_UNAVAILABLE = "No pude usar el micrófono. Elige una tarjeta tocándola."
    const val CONFIRM_LABEL = "Sí, continuar"

    // Razones de «no se pudo» (SimpleScreenState.Unavailable).
    const val NO_SERVICE = "Activa «Ayuda en tus aplicaciones» desde el inicio de AURA."
    const val SUSPENDED = "Por tu seguridad, AURA se pausa en las apps de banco. Usa la app como es."
    const val NO_SCREEN = "No pude leer esta pantalla. Abre una app y vuelve a intentarlo."
    const val LOCAL_ONLY = "Para hacer simples las pantallas, AURA necesita «Teléfono y nube». Puedes cambiarlo en la app de AURA."
    const val OFFLINE = "Sin internet no puedo hacer simple esta pantalla. Puedes usar la app como es."
    const val FAILED = "No pude hacer simple esta pantalla. Puedes usar la app como es o decirme qué quieres."

    fun working(option: String) = "Abriendo «$option»…"
    fun confirm(option: String) = "¿Quieres «$option»? Es una acción importante."
    fun tapFailed(option: String) = "No pude abrir «$option». Te muestro la pantalla otra vez."
    fun showing(title: String, count: Int) = "$title. Hay $count opciones."
    fun sensitiveDescription(option: String) = "$option. $SENSITIVE_NOTE."

    /** «¿Quieres A, B o C?» cuando el modelo no dio pregunta guiada. */
    fun guidedFallback(options: List<String>): String = when (options.size) {
        0 -> WHAT_TO_DO
        1 -> "¿Quieres ${options[0].lowercaseFirst()}?"
        else -> "¿Quieres " + options.dropLast(1).joinToString(", ") { it.lowercaseFirst() } +
            " o " + options.last().lowercaseFirst() + "?"
    }

    private fun String.lowercaseFirst(): String =
        if (length > 1 && this[1].isUpperCase()) this else replaceFirstChar { it.lowercase() }

    const val NO_EFFECT = "Eso no funcionó. ¿Me lo dices con tu voz?"
}
