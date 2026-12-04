package com.aura.mvp.engine.simple

import com.aura.mvp.engine.contracts.ScreenSimplifier
import com.aura.mvp.engine.contracts.SimpleScreen
import com.aura.mvp.engine.contracts.SimpleScreenValidator
import com.aura.mvp.engine.contracts.SimpleValidation
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.system.accessibility.ScreenState
import timber.log.Timber

/** Por qué no salió una pantalla simple; [logName] es para el log. */
enum class SimpleFailure(val logName: String) {
    TIMEOUT("timeout"),
    NETWORK("red"),
    UNREADABLE("ilegible"),
    FEW_OPTIONS("pocas_opciones")
}

/** Un intento del modelo: la pantalla (sin validar) o el motivo de que no hay. */
data class SimplifyAttempt(val screen: SimpleScreen?, val failure: SimpleFailure?)

/** Simplificador que sabe decir por qué falló y aceptar un aviso extra para reintentar. */
interface DiagnosingSimplifier {
    suspend fun attempt(state: ScreenState, level: SimplifyLevel, feedback: String?): SimplifyAttempt
}

/** [validation] con pantalla = éxito (y [failure] null). Sin pantalla, [failure] dice por qué. */
data class SimpleProduction(val validation: SimpleValidation?, val failure: SimpleFailure?) {
    val screen: SimpleScreen? get() = validation?.screen
}

/**
 * Simplificar → validar. Si quedan menos de [SimpleScreen.MIN_OPTIONS] opciones válidas, reintenta UNA vez
 * diciéndole al modelo qué se descartó y por qué (nunca el contenido de la pantalla en el log). Se queda con
 * el mejor de los dos intentos; con [SimpleScreen.MIN_ACCEPTED_OPTIONS] o más lo acepta. Un tiempo agotado
 * o un fallo de red no se reintenta.
 */
class SimpleScreenProducer(
    private val simplifier: ScreenSimplifier,
    private val validator: SimpleScreenValidator
) {
    suspend fun produce(state: ScreenState, level: SimplifyLevel): SimpleProduction {
        val first = attempt(state, level, null)
        val firstScreen = first.screen
        if (firstScreen == null) return fail(first.failure ?: SimpleFailure.UNREADABLE, null)
        val firstValidation = validator.validate(firstScreen, state)
        if ((firstValidation.screen?.options?.size ?: 0) >= SimpleScreen.MIN_OPTIONS) return ok(firstValidation, 1)

        Timber.i("Simple: pocas opciones válidas (%d), se reintenta una vez", firstValidation.screen?.options?.size ?: 0)
        val second = attempt(state, level, feedbackFor(firstScreen, state))
        val secondValidation = second.screen?.let { validator.validate(it, state) }

        val best = listOfNotNull(firstValidation, secondValidation)
            .filter { it.screen != null }
            .maxByOrNull { it.screen!!.options.size }
        if (best != null) return ok(best, 2)
        return fail(SimpleFailure.FEW_OPTIONS, secondValidation ?: firstValidation)
    }

    private suspend fun attempt(state: ScreenState, level: SimplifyLevel, feedback: String?): SimplifyAttempt =
        (simplifier as? DiagnosingSimplifier)?.attempt(state, level, feedback)
            ?: SimplifyAttempt(simplifier.simplify(state, level), null)

    private fun ok(validation: SimpleValidation, attempts: Int): SimpleProduction {
        if (attempts > 1) Timber.i("Simple: se aceptó tras el reintento (opciones=%d)", validation.screen?.options?.size ?: 0)
        return SimpleProduction(validation, null)
    }

    private fun fail(failure: SimpleFailure, validation: SimpleValidation?): SimpleProduction {
        Timber.w("Simple: sin pantalla simple (motivo=%s)", failure.logName)
        return SimpleProduction(validation, failure)
    }

    /** Aviso para el reintento: qué opciones se descartaron y por qué. Solo habla de las opciones del propio modelo. */
    internal fun feedbackFor(screen: SimpleScreen, state: ScreenState): String {
        val byId = state.nodes.associateBy { it.nodeId }
        val usedNodes = mutableSetOf<String>()
        val usedTexts = mutableSetOf<String>()
        val problems = screen.options.mapNotNull { o ->
            val text = o.text.trim()
            val node = o.nodeId?.let { byId[it] }
            val reason = when {
                text.isEmpty() -> "no tenía texto"
                !o.hasTarget -> "no tenía nodo ni objetivo"
                o.nodeId != null && node == null -> "el nodo ${o.nodeId} no existe"
                node != null && !node.isClickable -> "el nodo ${node.nodeId} no es [tocable]"
                node != null && !node.isEnabled -> "el nodo ${node.nodeId} está deshabilitado"
                !usedTexts.add(DefaultSimpleScreenValidator.normalize(text)) -> "el texto estaba repetido"
                node != null && !usedNodes.add(node.nodeId) -> "el nodo ${node.nodeId} ya se usó en otra opción"
                else -> null
            }
            reason?.let { "\"$text\": $it" }
        }
        return buildString {
            append("AVISO: en tu respuesta anterior se descartaron opciones (")
            append(problems.joinToString("; ").ifEmpty { "demasiadas o inválidas" })
            append("). Responde de nuevo el JSON completo con al menos 3 opciones válidas, ")
            append("cada una con el nodo de un elemento [tocable] y habilitado de la lista, sin repetir nodos.")
        }
    }
}
