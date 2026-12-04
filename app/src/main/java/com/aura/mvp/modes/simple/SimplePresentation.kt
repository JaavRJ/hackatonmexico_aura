package com.aura.mvp.modes.simple

import com.aura.mvp.engine.contracts.ModelPreference
import com.aura.mvp.engine.contracts.SimpleDatum
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleScreen
import com.aura.mvp.engine.contracts.SimpleScreenState
import com.aura.mvp.engine.contracts.SimplifyLevel

/** Qué ventana necesita cada estado (T-44). */
enum class SimpleWindowKind {
    /** Tapa la app: preparando, tarjetas, guiado y «no se pudo». */
    FULL_SCREEN,
    /** Grado Ligero: barra de 3 atajos abajo, la app sigue visible y usable. */
    BOTTOM_BAR,
    /** AURA está tocando la app: no hay ventana (queda el bloqueo táctil). */
    NONE
}

/** Decisiones puras del modo Simple: qué se muestra, qué se dice y cuándo se pide confirmar. */
object SimplePresentation {

    /** Ligero y Guiado muestran las primeras 3; Tarjetas, todas (el validador ya dejó 3 a 5). */
    fun visibleOptions(screen: SimpleScreen, level: SimplifyLevel): List<SimpleOption> = when (level) {
        SimplifyLevel.LIGHT -> screen.options.take(SimpleScreen.LIGHT_OPTIONS)
        SimplifyLevel.GUIDED -> screen.options.take(GUIDED_OPTIONS)
        SimplifyLevel.CARDS -> screen.options
    }

    /**
     * Datos que se dibujan: solo en Tarjetas y su tope baja con el número de opciones (2 con 3 o menos, 1 con 4,
     * 0 con 5), para que opciones y botones fijos quepan siempre sin scroll. Ligero y Guiado no muestran datos.
     */
    fun visibleData(screen: SimpleScreen, level: SimplifyLevel): List<SimpleDatum> =
        if (level == SimplifyLevel.CARDS) screen.data.take(maxData(screen.options.size)) else emptyList()

    fun maxData(optionCount: Int): Int = when {
        optionCount <= 3 -> MAX_DATA
        optionCount == 4 -> 1
        else -> 0
    }

    /**
     * Alto estimado (dp) del cuerpo de Tarjetas: título, «¿Qué quieres hacer?», opciones y datos compactos, con
     * separación de 12 dp. Sin los botones fijos ni los márgenes. Usa las medidas mínimas (tarjeta de 72 dp).
     */
    fun cardsBodyHeightDp(optionCount: Int, dataCount: Int, titleLines: Int = 2): Int {
        val title = titleLines * TITLE_LINE_DP + GAP_DP
        val prompt = PROMPT_DP + GAP_DP
        val options = optionCount * OPTION_DP + maxOf(0, optionCount - 1) * GAP_DP + GAP_DP
        val data = dataCount * (DATUM_DP + GAP_DP)
        return title + prompt + options + data
    }

    /** Alto disponible para el cuerpo en un teléfono de 411×914 dp: 914 − márgenes (68) − botones fijos (166). */
    const val BODY_BUDGET_DP = 914 - 68 - 166

    /**
     * Columnas de la barra Ligera (3, 2 o 1): la mayor con la que la palabra más larga cabe sin partirse a la
     * letra mínima. Estimación: `letras × 0,6 × minSp × fontScale ≤ ancho de la columna − relleno`. Con letra
     * mayor que 1,3 siempre es 1.
     */
    fun lightColumns(options: List<SimpleOption>, widthDp: Float, fontScale: Float): Int {
        if (options.isEmpty() || fontScale > BIG_FONT_SCALE) return 1
        val longest = options.maxOf { o -> o.text.split(' ').maxOf { it.length } }
        val wordDp = longest * CHAR_EM * LIGHT_MIN_SP * fontScale
        for (c in minOf(3, options.size) downTo 2) {
            val column = (widthDp - BAR_PADDING_DP - COLUMN_GAP_DP * (c - 1)) / c
            if (wordDp <= column - CARD_PADDING_DP) return c
        }
        return 1
    }

    /**
     * ¿Alguna línea termina en medio de una palabra? [lineEnds] son los índices donde termina cada línea
     * (sin la última). Lo usa el texto auto-ajustable para reducir la letra en vez de partir palabras.
     */
    fun splitsWord(text: String, lineEnds: List<Int>): Boolean = lineEnds.any { end ->
        end in 1 until text.length && !text[end - 1].isWhitespace() && !text[end].isWhitespace() && text[end - 1] != '-'
    }

    /** La pregunta del modelo o, si no dio una, «¿Quieres A, B o C?» con las tarjetas a la vista. */
    fun guidedQuestion(screen: SimpleScreen): String =
        screen.guidedQuestion ?: SimpleTexts.guidedFallback(visibleOptions(screen, SimplifyLevel.GUIDED).map { it.text })

    fun windowKind(state: SimpleScreenState): SimpleWindowKind = when (state) {
        is SimpleScreenState.Working -> if (state.cover) SimpleWindowKind.FULL_SCREEN else SimpleWindowKind.NONE
        is SimpleScreenState.Showing -> forLevel(state.level)
        // En Ligero la espera es la barra de abajo: la app de arriba sigue visible y usable.
        is SimpleScreenState.Preparing -> forLevel(state.level)
        is SimpleScreenState.Unavailable -> forLevel(state.level)
    }

    private fun forLevel(level: SimplifyLevel) =
        if (level == SimplifyLevel.LIGHT) SimpleWindowKind.BOTTOM_BAR else SimpleWindowKind.FULL_SCREEN

    /** Lo que TalkBack anuncia al cambiar de estado. */
    fun announcement(state: SimpleScreenState): String = when (state) {
        is SimpleScreenState.Preparing -> "${state.appLabel}. ${SimpleTexts.PREPARING}"
        is SimpleScreenState.Showing ->
            if (state.level == SimplifyLevel.GUIDED) guidedQuestion(state.screen)
            else SimpleTexts.showing(state.screen.title, visibleOptions(state.screen, state.level).size)
        is SimpleScreenState.Working -> state.description
        is SimpleScreenState.Unavailable -> state.reason
    }

    /** Lo que AURA dice en voz alta al mostrar (solo en Guiado; en los otros grados lee TalkBack si está activo). */
    fun spokenPrompt(state: SimpleScreenState): String? =
        (state as? SimpleScreenState.Showing)?.takeIf { it.level == SimplifyLevel.GUIDED }?.let { guidedQuestion(it.screen) }

    /** Descripción para TalkBack de una tarjeta. */
    fun optionDescription(option: SimpleOption): String =
        if (option.sensitive) SimpleTexts.sensitiveDescription(option.text) else option.text

    /**
     * Por qué no se puede simplificar ahora, o null si sí. Orden: sin servicio, app de banco, «Solo en el
     * teléfono» (la pantalla no puede salir del teléfono) y sin internet (simplificar va a la nube, PLAN §0).
     */
    fun blockedReason(serviceConnected: Boolean, suspended: Boolean, preference: ModelPreference, online: Boolean): String? = when {
        !serviceConnected -> SimpleTexts.NO_SERVICE
        suspended -> SimpleTexts.SUSPENDED
        preference == ModelPreference.LOCAL_ONLY -> SimpleTexts.LOCAL_ONLY
        !online -> SimpleTexts.OFFLINE
        else -> null
    }

    /**
     * ¿Se pregunta antes de tocar? Siempre si la tarjeta es sensible o ActionSandbox pide confirmar (aunque
     * haya turbo); si no, en las acciones finales (enviar, llamar, guardar…) salvo con turbo, como en el modo Normal.
     */
    fun needsConfirmation(option: SimpleOption, sandboxAsksConfirmation: Boolean, isCommit: Boolean, turbo: Boolean): Boolean =
        option.sensitive || sandboxAsksConfirmation || (isCommit && !turbo)

    const val GUIDED_OPTIONS = 3
    const val MAX_DATA = 2
    const val BIG_FONT_SCALE = 1.3f
    const val CHAR_EM = 0.6f
    const val LIGHT_MIN_SP = 18f
    const val BAR_PADDING_DP = 24f
    const val COLUMN_GAP_DP = 8f
    const val CARD_PADDING_DP = 32f
    private const val TITLE_LINE_DP = 32
    private const val GAP_DP = 12
    private const val PROMPT_DP = 24
    private const val OPTION_DP = 72
    private const val DATUM_DP = 62
}
