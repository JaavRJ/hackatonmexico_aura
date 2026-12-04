package com.aura.mvp.modes.normal

/**
 * Las piezas de UI hechas con Views que el modo Normal sigue usando desde el servicio de overlay
 * (burbuja, hoja inferior, bloqueo táctil, revisión de petición, voz). Se irán migrando en las Fases 4 y 6.
 * Todas las llamadas son desde el hilo principal.
 */
interface NormalSurface {
    fun lockTouches(message: String, onCancel: () -> Unit)
    fun updateLockMessage(message: String)
    fun unlockTouches()

    fun showFab()
    fun hideFab()

    val isSheetVisible: Boolean
    fun hideBottomSheet(restoreFab: Boolean = true)

    /** Abre la hoja si hace falta, muestra la pregunta y reactiva el micrófono; la siguiente respuesta es una aclaración. */
    fun showClarification(question: String)

    /** Texto informativo en la hoja ya abierta (no cambia el contexto de aclaración). */
    fun showNoticeInSheet(text: String)

    /** Pantalla de revisión editable («Revisa tu petición», «¿Qué aplicación usamos?»). null = canceló. */
    suspend fun awaitReview(title: String, body: String, editable: String?): String?

    /** Habla [text] solo si la persona activó los resultados hablados. */
    fun speakIfEnabled(text: String)
    fun stopSpeaking()
}
