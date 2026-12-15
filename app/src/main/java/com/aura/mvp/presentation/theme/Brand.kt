package com.aura.mvp.presentation.theme

import androidx.compose.ui.graphics.Color

/**
 * Identidad de AURA Pay y AURA Negocios (misma familia, acento y forma distintos).
 * Espejo de server/app/static/aura/aura.css y web/DESIGN.md: si cambias uno, cambia el otro.
 * Contrastes (WCAG): ink/paper ≥ 15:1; Pay accent/blanco 8.4:1; Negocios accent/ink 10.6:1; ok/blanco 8.0:1; help/blanco 8.0:1.
 */
sealed class AuraBrand(
    val paper: Color, val ink: Color, val accent: Color, val onAccent: Color,
    val soft: Color, val cornerDp: Int,
) {
    /** Quien paga: pastilla redondeada, verde azulado. */
    data object Pay : AuraBrand(
        paper = Color(0xFFFBF8F1), ink = Color(0xFF1B1B1F), accent = Color(0xFF0B5563), onAccent = Color.White,
        soft = Color(0xFFD9EEF0), cornerDp = 28,
    )

    /** Quien cobra: forma más recta, mostaza con tinta oscura. */
    data object Negocios : AuraBrand(
        paper = Color(0xFFFFF9EC), ink = Color(0xFF1B1B1F), accent = Color(0xFFFFB703), onAccent = Color(0xFF1B1200),
        soft = Color(0xFFFFF1CC), cornerDp = 12,
    )

    companion object {
        val Ok = Color(0xFF0B5D2A)
        val Help = Color(0xFF9E0F24)
    }
}
