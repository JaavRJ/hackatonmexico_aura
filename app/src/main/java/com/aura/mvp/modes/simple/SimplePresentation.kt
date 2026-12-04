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
     * Datos que se dibujan: solo en Tarjetas y como máximo [MAX_DATA], para que las opciones y los botones
     * fijos quepan siempre sin scroll. Ligero y Guiado no muestran datos.
     */
    fun visibleData(screen: SimpleScreen, level: SimplifyLevel): List<SimpleDatum> =
        if (level == SimplifyLevel.CARDS) screen.data.take(MAX_DATA) else emptyList()

    /**
     * Columnas de la barra Ligera: 3 si las palabras son cortas; 2 si alguna es larga («Notificaciones»,
     * «Comentarios»), porque con 3 no cabe sin partirla; 1 con letra muy grande.
     */
    fun lightColumns(options: List<SimpleOption>, fontScale: Float): Int {
        if (fontScale > BIG_FONT_SCALE) return 1
        val longest = options.maxOfOrNull { o -> o.text.split(' ').maxOfOrNull { it.length } ?: 0 } ?: 0
        return if (options.size >= 3 && longest <= MAX_WORD_FOR_3_COLUMNS) 3 else 2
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
        is SimpleScreenState.Working -> SimpleWindowKind.NONE
        is SimpleScreenState.Showing ->
            if (state.level == SimplifyLevel.LIGHT) SimpleWindowKind.BOTTOM_BAR else SimpleWindowKind.FULL_SCREEN
        is SimpleScreenState.Preparing, is SimpleScreenState.Unavailable -> SimpleWindowKind.FULL_SCREEN
    }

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
    const val MAX_WORD_FOR_3_COLUMNS = 10
}
