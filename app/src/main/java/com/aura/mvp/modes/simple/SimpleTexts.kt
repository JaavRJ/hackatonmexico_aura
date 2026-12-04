package com.aura.mvp.modes.simple

/** Textos del modo Simple (español de México, sin tecnicismos; tono del demo «AURA Simple»). */
object SimpleTexts {
    const val BADGE = "AURA"
    const val PREPARING = "Estoy leyendo la pantalla…"
    const val READING_RESULT = "Buscando la respuesta…"
    const val EXIT = "Ver la app normal"
    const val VOICE = "Decirlo con mi voz"
    const val BACK = "Regresar"
    const val SENSITIVE_NOTE = "te pido confirmar"
    const val WHAT_TO_DO = "¿Qué quieres hacer?"
    const val WHAT_ELSE = "¿Qué más quieres hacer?"
    const val LISTENING = "Te escucho. Di qué quieres hacer."
    const val NOT_UNDERSTOOD = "No te escuché bien. Toca «Decirlo con mi voz» para intentarlo otra vez."
    const val MIC_UNAVAILABLE = "No pude usar el micrófono. Elige una tarjeta tocándola."
    const val CONFIRM_YES = "Sí, continuar"
    const val CONFIRM_NO = "No, regresar"
    const val HELP = "Pedir ayuda a mi familia"
    const val DONE = "Listo."
    const val TASK_FAILED = "No pude terminarlo. Puedes intentarlo otra vez o ver la app normal."

    // Razones de «no se pudo» (SimpleScreenState.Unavailable).
    const val NO_SERVICE = "Activa «Ayuda en tus aplicaciones» desde el inicio de AURA."
    const val NO_SCREEN = "No pude leer esta pantalla. Abre una app y vuelve a intentarlo."
    const val LOCAL_ONLY = "Para hacer simples las pantallas, AURA necesita «Teléfono y nube». Puedes cambiarlo en la app de AURA."
    const val OFFLINE = "Sin internet no puedo hacer simple esta pantalla. Puedes usar la app normal."
    const val FAILED = "No pude hacer simple esta pantalla. Puedes usar la app normal o decirme qué quieres."

    // Apps protegidas (banco, IMSS, SAT): AURA solo lee la pantalla.
    const val READ_ONLY_NOTE = "Aquí solo te leo la pantalla; los botones los tocas tú."
    const val READ_ONLY_VOICE = "En esta app solo puedo leerte la pantalla. Elige una tarjeta y te digo dónde tocar."

    /** «En la app, toca «Movimientos», abajo a la izquierda.» */
    fun whereToTap(label: String?, place: String?): String = when {
        label != null && place != null -> "En la app, toca «$label», $place."
        label != null -> "En la app, toca «$label»."
        place != null -> "En la app, toca el botón que está $place."
        else -> "Búscalo en la app; yo no puedo tocar aquí."
    }

    fun working(option: String) = "Haciendo «$option»…"
    fun helpDescription(name: String) = "Llamar a $name"
    fun sensitiveDescription(option: String) = "$option. Te pido confirmar."

    // Confirmación de una tarjeta sensible (hoja inferior del demo).
    const val CONFIRM_MONEY_TITLE = "Esto mueve tu dinero"
    const val CONFIRM_TITLE = "Esto es importante"
    fun confirmBody(option: String) = "Vas a «$option». ¿Quieres continuar?"

    /** «¿Quieres A, B o C?» cuando el modelo no dio pregunta guiada. */
    fun guidedFallback(options: List<String>): String = when (options.size) {
        0 -> WHAT_TO_DO
        1 -> "¿Quieres ${options[0].lowercaseFirst()}?"
        else -> "¿Quieres " + options.dropLast(1).joinToString(", ") { it.lowercaseFirst() } +
            " o " + options.last().lowercaseFirst() + "?"
    }

    private fun String.lowercaseFirst(): String =
        if (length > 1 && this[1].isUpperCase()) this else replaceFirstChar { it.lowercase() }
}
