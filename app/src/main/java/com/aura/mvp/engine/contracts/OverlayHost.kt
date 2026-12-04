package com.aura.mvp.engine.contracts

import android.content.Context
import com.aura.mvp.presentation.AuraTexts

/** Variante visual del aviso de resultado. */
enum class BannerKind { SUCCESS, NEUTRAL, ERROR }

/** Aviso inferior de resultado. Los textos derivados viven aquí para poder probarlos sin Android. */
data class ResultBanner(
    val text: String,
    val kind: BannerKind,
    /** Línea que se añade a un aviso de error; null = ninguna (errores que no son de una petición). */
    val errorHint: String? = AuraTexts.TAP_TO_FIX
) {
    /** Lo que se dibuja: «✓  texto» en éxito, «texto + Toca para corregir…» en error. */
    val displayText: String
        get() = when (kind) {
            BannerKind.NEUTRAL -> text
            BannerKind.SUCCESS -> "✓  $text"
            BannerKind.ERROR -> errorHint?.let { "$text\n$it" } ?: text
        }

    /** Lo que lee TalkBack. */
    val contentDescription: String
        get() = if (kind == BannerKind.ERROR && errorHint != null) "$text. $errorHint" else text

    /** Tiempo en pantalla: acompaña la longitud del texto (mínimo 4 s, máximo 8 s). */
    val autoDismissMs: Long
        get() = maxOf(4_000L, text.length * 85L).coerceAtMost(8_000L)
}

/**
 * Superficie de overlay que el servicio presta a los modos para las piezas dibujadas con Compose
 * (Fase 1: confirmación de acción sensible y aviso de resultado). El resto de las vistas sigue en Views.
 * Todas las llamadas son desde el hilo principal.
 */
interface OverlayHost {
    val context: Context

    /** Muestra (reemplazando el anterior) el aviso de resultado; [onTap] se llama al tocarlo. */
    fun showBanner(banner: ResultBanner, onTap: () -> Unit)
    fun hideBanner()

    /** Muestra la confirmación de acción sensible; [onDecision] recibe true al Confirmar, false al Cancelar. */
    fun showConfirmation(question: String, onDecision: (Boolean) -> Unit)
    fun hideConfirmation()

    /** Igual que la anterior con etiquetas propias en los botones. Por omisión usa las de siempre. */
    fun showConfirmation(question: String, confirmLabel: String, cancelLabel: String, onDecision: (Boolean) -> Unit) =
        showConfirmation(question, onDecision)
}
