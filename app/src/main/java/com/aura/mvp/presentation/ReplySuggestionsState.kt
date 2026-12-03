package com.aura.mvp.presentation

/** Textos de la sección «Respuestas sugeridas». Palabras simples, sin tecnicismos. */
object ReplySuggestionsTexts {
    const val TITLE = "Respuestas a tus mensajes"
    const val SWITCH_LABEL = "Sugerirme respuestas cuando me escriban"
    const val PERMISSION_GRANTED = "Permiso dado"
    const val PERMISSION_MISSING = "Falta un permiso"
    const val EXPLANATION_MISSING =
        "Para ver que te escribieron, AURA necesita leer tus avisos. Toca «Dar permiso»; se abrirá «Acceso a notificaciones». Ahí activa el interruptor de AURA."
    const val GIVE_PERMISSION = "Dar permiso"
    const val REMOVE_PERMISSION = "Quitar permiso"
    const val REMOVE_HELP = "Si quieres quitarlo, toca «Quitar permiso» y, en «Acceso a notificaciones», apaga el interruptor de AURA."
    const val SWITCH_OFF_NOTE = "Ahora AURA no te propone respuestas."
    const val SWITCH_ON_NO_PERMISSION_NOTE = "Está activado, pero no funcionará hasta que des el permiso."
    const val SWITCH_ON_READY_NOTE = "Cuando te escriban, AURA te propondrá respuestas."
    const val PRIVACY_TITLE = "Tu privacidad"
    const val PRIVACY_READ =
        "AURA lee solo los avisos de mensajes de WhatsApp, Telegram y Mensajes para proponerte respuestas. No los guarda."
    const val PRIVACY_WHERE =
        "Con «Teléfono y nube» y con internet, el mensaje se manda por internet para pensar las respuestas más rápido. " +
            "Sin internet, o con «Solo en el teléfono», se piensan dentro del teléfono con el ayudante. " +
            "Con «Solo en el teléfono» nunca sale del teléfono."
    const val PRIVACY_SEND = "AURA no envía nada hasta que tú eliges una respuesta."
    const val APPS = "Funciona con WhatsApp, Telegram y Mensajes. Los grupos todavía no."
}

/** Qué mostrar según el permiso de notificaciones y el interruptor. */
data class ReplySuggestionsUi(
    val statusLabel: String,
    /** Explicación del permiso; solo cuando falta. */
    val explanation: String?,
    /** Nota breve bajo el interruptor. */
    val switchNote: String,
    val permissionButton: String,
    /** El botón principal (grande y lleno) solo se resalta cuando falta el permiso. */
    val permissionButtonIsPrimary: Boolean,
    /** Ayuda para quitar el permiso; solo cuando ya está dado. */
    val removeHelp: String?
)

object ReplySuggestionsLogic {
    fun ui(hasAccess: Boolean, enabled: Boolean): ReplySuggestionsUi = ReplySuggestionsUi(
        statusLabel = if (hasAccess) ReplySuggestionsTexts.PERMISSION_GRANTED else ReplySuggestionsTexts.PERMISSION_MISSING,
        explanation = if (hasAccess) null else ReplySuggestionsTexts.EXPLANATION_MISSING,
        switchNote = when {
            !enabled -> ReplySuggestionsTexts.SWITCH_OFF_NOTE
            !hasAccess -> ReplySuggestionsTexts.SWITCH_ON_NO_PERMISSION_NOTE
            else -> ReplySuggestionsTexts.SWITCH_ON_READY_NOTE
        },
        permissionButton = if (hasAccess) ReplySuggestionsTexts.REMOVE_PERMISSION else ReplySuggestionsTexts.GIVE_PERMISSION,
        permissionButtonIsPrimary = !hasAccess,
        removeHelp = if (hasAccess) ReplySuggestionsTexts.REMOVE_HELP else null
    )
}
