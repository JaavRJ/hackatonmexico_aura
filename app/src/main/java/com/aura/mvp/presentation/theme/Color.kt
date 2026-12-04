package com.aura.mvp.presentation.theme

import android.content.Context
import android.content.res.Configuration

/**
 * Única fuente de color de AURA (heurística de consistencia).
 *
 * La usan tanto el tema Compose ([AuraTheme]) como las ventanas flotantes construidas con Views
 * (burbuja, panel de petición, barra de progreso, confirmaciones y avisos). Los valores son ARGB
 * para poder usarlos sin Compose.
 *
 * Reglas de uso:
 * - [Scheme.primary]: acción principal (Hablar con AURA, micrófono, Enviar petición, burbuja).
 * - [CONFIRM] verde / [CANCEL] rojo: SOLO en decisiones Confirmar/Continuar frente a Cancelar.
 * - [SUCCESS] / [ERROR] / [INFO]: fondo de avisos de resultado y barra de progreso.
 */
object AuraPalette {

    class Scheme(
        val primary: Int, val onPrimary: Int,
        val primaryContainer: Int, val onPrimaryContainer: Int,
        val secondary: Int, val onSecondary: Int,
        val secondaryContainer: Int, val onSecondaryContainer: Int,
        val background: Int, val onBackground: Int,
        val surface: Int, val onSurface: Int,
        val surfaceVariant: Int, val onSurfaceVariant: Int,
        val outline: Int,
    )

    val Light = Scheme(
        primary = 0xFF24467B.toInt(), onPrimary = 0xFFFFFFFF.toInt(),
        primaryContainer = 0xFFE5EDFA.toInt(), onPrimaryContainer = 0xFF152F55.toInt(),
        secondary = 0xFF24574E.toInt(), onSecondary = 0xFFFFFFFF.toInt(),
        secondaryContainer = 0xFFDDEFE9.toInt(), onSecondaryContainer = 0xFF163D35.toInt(),
        background = 0xFFF7F9FC.toInt(), onBackground = 0xFF17283F.toInt(),
        surface = 0xFFFFFFFF.toInt(), onSurface = 0xFF17283F.toInt(),
        surfaceVariant = 0xFFEBEFF5.toInt(), onSurfaceVariant = 0xFF394C64.toInt(),
        outline = 0xFF68788E.toInt(),
    )

    val Dark = Scheme(
        primary = 0xFFB8D3FF.toInt(), onPrimary = 0xFF15325D.toInt(),
        primaryContainer = 0xFF233C60.toInt(), onPrimaryContainer = 0xFFE4EDFF.toInt(),
        secondary = 0xFFADE1CF.toInt(), onSecondary = 0xFF133B31.toInt(),
        secondaryContainer = 0xFF254940.toInt(), onSecondaryContainer = 0xFFD8F5E9.toInt(),
        background = 0xFF111B2A.toInt(), onBackground = 0xFFEAF0FA.toInt(),
        surface = 0xFF192638.toInt(), onSurface = 0xFFEAF0FA.toInt(),
        surfaceVariant = 0xFF27354A.toInt(), onSurfaceVariant = 0xFFCFDAE9.toInt(),
        outline = 0xFF94A4BB.toInt(),
    )

    // Colores semánticos, iguales en modo claro y oscuro. Todos llevan texto blanco (contraste ≥ 4.5:1).
    const val ON_SEMANTIC = 0xFFFFFFFF.toInt()
    const val CONFIRM = 0xFF1B703D.toInt()
    const val CANCEL = 0xFFAD232F.toInt()
    const val SUCCESS = 0xFF24574E.toInt()
    const val ERROR = 0xFF712A30.toInt()
    const val INFO = 0xFF11233C.toInt()
    const val PROCESSING = 0xFF6B7280.toInt()

    /** Fondo que oscurece la app detrás de un panel. */
    const val SCRIM = 0x96111B2A.toInt()

    fun isNight(context: Context): Boolean =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    fun scheme(context: Context): Scheme = if (isNight(context)) Dark else Light

    /** Mismo color con otra opacidad (0-255). */
    fun withAlpha(color: Int, alpha: Int): Int = (alpha.coerceIn(0, 255) shl 24) or (color and 0x00FFFFFF)
}
