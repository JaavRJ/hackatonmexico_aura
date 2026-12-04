package com.aura.mvp.modes.simple

import com.aura.mvp.engine.contracts.ModelPreference
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleScreen
import com.aura.mvp.engine.contracts.SimpleScreenState
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.simple.DefaultSimpleScreenValidator
import com.aura.mvp.system.accessibility.ScreenNode

/** Qué ventana necesita cada estado (T-44). */
enum class SimpleWindowKind {
    /** Tapa la app: preparando, tarjetas, guiado, resultado y «no se pudo». */
    FULL_SCREEN,
    /** Grado Ligero: barra de atajos abajo, la app sigue visible y usable. */
    BOTTOM_BAR,
    /** AURA está haciendo la tarea: no hay ventana (el modo Normal dibuja el progreso). */
    NONE
}

/** Decisiones puras del modo Simple: qué se muestra, qué se dice y qué se le pide al motor. */
object SimplePresentation {

    const val CARDS_OPTIONS = 4
    const val GUIDED_OPTIONS = 3
    const val LIGHT_SLOTS = 3

    /**
     * Las tarjetas a la vista. Tarjetas: hasta 4 (como el demo: 3 o 4 y la de ayuda). Guiado: 3.
     * Ligero: 3 lugares en la barra; si hay familiar guardado, uno es la tarjeta de ayuda.
     */
    fun visibleOptions(screen: SimpleScreen, level: SimplifyLevel, hasHelp: Boolean = false): List<SimpleOption> = when (level) {
        SimplifyLevel.LIGHT -> screen.options.take(if (hasHelp) LIGHT_SLOTS - 1 else LIGHT_SLOTS)
        SimplifyLevel.GUIDED -> screen.options.take(GUIDED_OPTIONS)
        SimplifyLevel.CARDS -> screen.options.take(CARDS_OPTIONS)
    }

    fun visibleOptions(state: SimpleScreenState.Showing): List<SimpleOption> =
        visibleOptions(state.screen, state.level, state.helpName != null)

    /** La pregunta del modelo o, si no dio una, «¿Quieres A, B o C?» con las tarjetas a la vista. */
    fun guidedQuestion(screen: SimpleScreen): String =
        screen.guidedQuestion ?: SimpleTexts.guidedFallback(visibleOptions(screen, SimplifyLevel.GUIDED).map { it.text })

    /** Lo que va en el globo de voz: la pregunta en Guiado; si no, el saludo del modelo. */
    fun greeting(screen: SimpleScreen, level: SimplifyLevel): String =
        if (level == SimplifyLevel.GUIDED) guidedQuestion(screen) else screen.greeting ?: SimpleTexts.WHAT_TO_DO

    fun windowKind(state: SimpleScreenState): SimpleWindowKind = when (state) {
        is SimpleScreenState.Working -> SimpleWindowKind.NONE
        is SimpleScreenState.Showing ->
            if (state.level == SimplifyLevel.LIGHT) SimpleWindowKind.BOTTOM_BAR else SimpleWindowKind.FULL_SCREEN
        is SimpleScreenState.Preparing, is SimpleScreenState.Result, is SimpleScreenState.Unavailable -> SimpleWindowKind.FULL_SCREEN
    }

    /** Lo que TalkBack anuncia al cambiar de estado. */
    fun announcement(state: SimpleScreenState): String = when (state) {
        is SimpleScreenState.Preparing -> "${state.appLabel}. ${state.message ?: SimpleTexts.PREPARING}"
        is SimpleScreenState.Showing -> state.confirming?.let { confirmationText(it) }
            ?: "${state.screen.title}. ${greeting(state.screen, state.level)}"
        is SimpleScreenState.Working -> state.description
        is SimpleScreenState.Result -> resultText(state)
        is SimpleScreenState.Unavailable -> state.reason
    }

    /**
     * Lo que AURA dice en voz alta al mostrar [state], o null. En Ligero la app sigue a la vista y no se
     * habla al mostrar los atajos. Si se dice siempre o solo con «resultados hablados» lo decide [speaksAlways].
     */
    fun spokenText(state: SimpleScreenState): String? = when (state) {
        is SimpleScreenState.Showing -> when {
            state.confirming != null -> confirmationText(state.confirming)
            state.level == SimplifyLevel.LIGHT -> null
            else -> greeting(state.screen, state.level)
        }
        is SimpleScreenState.Result -> resultText(state)
        else -> null
    }

    /** En Guiado la pregunta es por voz: se dice aunque la persona no haya activado los resultados hablados. */
    fun speaksAlways(level: SimplifyLevel): Boolean = level == SimplifyLevel.GUIDED

    /** Descripción para TalkBack de una tarjeta. */
    fun optionDescription(option: SimpleOption): String =
        if (option.sensitive) SimpleTexts.sensitiveDescription(option.text) else option.text

    fun confirmTitle(option: SimpleOption): String =
        if (movesMoney(option)) SimpleTexts.CONFIRM_MONEY_TITLE else SimpleTexts.CONFIRM_TITLE

    fun confirmationText(option: SimpleOption): String = "${confirmTitle(option)}. ${SimpleTexts.confirmBody(option.text)}"

    private fun resultText(state: SimpleScreenState.Result): String {
        val data = state.result.data.joinToString(" ") { "${it.label}: ${it.value}." }
        return listOf(data, state.result.phrase).filter { it.isNotBlank() }.joinToString(" ")
    }

    private val MONEY = Regex("\\b(dinero|pag\\w*|transfer\\w*|deposit\\w*|retir\\w*|compr\\w*|saldo|tarjeta|pesos|money|pay\\w*)\\b")

    internal fun movesMoney(option: SimpleOption): Boolean =
        MONEY.containsMatchIn(DefaultSimpleScreenValidator.normalize("${option.text} ${option.goal.orEmpty()}"))

    /**
     * La petición para el motor: la tarea de la tarjeta y, si se conoce, el botón por donde empieza
     * («ver el saldo de mi cuenta (empieza por «Mis productos»)»). El botón ayuda al agente a no dar vueltas.
     */
    fun engineGoal(option: SimpleOption, node: ScreenNode?): String {
        val task = option.task.trim()
        val label = (node?.text ?: node?.contentDescription)?.replace(Regex("\\s+"), " ")?.trim()?.take(60)
        return if (label.isNullOrEmpty() || label.equals(task, ignoreCase = true)) task else "$task (empieza por «$label»)"
    }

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
}
