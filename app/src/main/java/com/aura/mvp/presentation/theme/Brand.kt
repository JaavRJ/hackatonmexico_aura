package com.aura.mvp.presentation.theme

import androidx.compose.ui.graphics.Color

/**
 * Identidad de AURA Pay y AURA Negocios (misma familia, acento y forma distintos).
 * Espejo de server/app/static/aura/aura.css y web/DESIGN.md: si cambias uno, cambia el otro.
 * Dirección Halo (dic 2026). Contrastes (WCAG): ink/paper ≥ 15:1; Pay accent/blanco 10.3:1; Negocios onAccent/accent 9.5:1; ok/blanco 9.0:1; help/blanco 8.0:1.
 * Tipografía web: Fraunces (títulos y montos) + Atkinson Hyperlegible (texto); en Android aún usa la del sistema.
 */
sealed class AuraBrand(
    val paper: Color, val ink: Color, val accent: Color, val onAccent: Color,
    val soft: Color, val cornerDp: Int,
) {
    /** Quien paga: pastilla redondeada, verde azulado. */
    data object Pay : AuraBrand(
        paper = Color(0xFFF4EEE3), ink = Color(0xFF15171C), accent = Color(0xFF0A4752), onAccent = Color.White,
        soft = Color(0xFFDCE8E5), cornerDp = 28,
    )

    /** Quien cobra: forma más recta, mostaza con tinta oscura. */
    data object Negocios : AuraBrand(
        paper = Color(0xFFFBF1D9), ink = Color(0xFF1A1509), accent = Color(0xFFF2AE00), onAccent = Color(0xFF1A1300),
        soft = Color(0xFFFFE7A3), cornerDp = 14,
    )

    companion object {
        val Ok = Color(0xFF0A5527)
        val Help = Color(0xFF9E0F24)
    }
}

/**
 * Tipografía Halo: títulos y montos en Fraunces (variable, OFL) con cifras tabulares; texto en Atkinson Hyperlegible (OFL).
 * Archivos en res/font/ (de github.com/google/fonts, ofl/); licencias OFL en server/app/static/aura/fonts/OFL-*.txt (res/font no admite .txt).
 */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
object AuraType {
    val Titulo: androidx.compose.ui.text.font.FontFamily = androidx.compose.ui.text.font.FontFamily(
        androidx.compose.ui.text.font.Font(
            com.aura.mvp.R.font.fraunces, androidx.compose.ui.text.font.FontWeight.SemiBold,
            variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(
                androidx.compose.ui.text.font.FontVariation.weight(600),
            ),
        ),
    )
    val Texto: androidx.compose.ui.text.font.FontFamily = androidx.compose.ui.text.font.FontFamily(
        androidx.compose.ui.text.font.Font(com.aura.mvp.R.font.atkinson_regular, androidx.compose.ui.text.font.FontWeight.Normal),
        androidx.compose.ui.text.font.Font(com.aura.mvp.R.font.atkinson_bold, androidx.compose.ui.text.font.FontWeight.Bold),
    )

    /** Monto o título grande: serif, semibold, cifras de ancho fijo para que no salten. */
    fun monto(size: Int) = androidx.compose.ui.text.TextStyle(
        fontFamily = Titulo, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        fontSize = androidx.compose.ui.unit.TextUnit(size.toFloat(), androidx.compose.ui.unit.TextUnitType.Sp),
        fontFeatureSettings = "tnum",
    )

    fun texto(size: Int, bold: Boolean = false) = androidx.compose.ui.text.TextStyle(
        fontFamily = Texto,
        fontWeight = if (bold) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal,
        fontSize = androidx.compose.ui.unit.TextUnit(size.toFloat(), androidx.compose.ui.unit.TextUnitType.Sp),
    )
}
