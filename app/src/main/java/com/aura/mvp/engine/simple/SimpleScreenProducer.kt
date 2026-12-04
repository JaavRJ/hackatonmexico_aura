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
    NOT_ALLOWED("no_permitido"),
    UNREADABLE("ilegible"),
    FEW_OPTIONS("pocas_opciones")
}

/** Un intento del modelo: la pantalla (sin validar) o el motivo de que no hay. */
data class SimplifyAttempt(val screen: SimpleScreen?, val failure: SimpleFailure?)

/** Simplificador que sabe decir por qué falló y aceptar un aviso extra para reintentar. */
interface DiagnosingSimplifier {
    /** [timeoutMs]: tiempo máximo para este intento (null = el propio del simplificador). */
    suspend fun attempt(state: ScreenState, level: SimplifyLevel, feedback: String?, timeoutMs: Long? = null): SimplifyAttempt
}

/** [validation] con pantalla = éxito (y [failure] null). Sin pantalla, [failure] dice por qué. */
data class SimpleProduction(val validation: SimpleValidation?, val failure: SimpleFailure?) {
    val screen: SimpleScreen? get() = validation?.screen
}

/**
 * Simplificar → validar con un presupuesto total de [budgetMs] (reloj [clock] en nanosegundos). Si quedan
 * menos de [SimpleScreen.MIN_OPTIONS] opciones válidas, reintenta UNA vez (con el tiempo restante y solo si
 * quedan [minRetryMs] o más) diciéndole al modelo qué se descartó y por qué. No reintenta si la pantalla no
 * tiene 3 tocables habilitados (no puede mejorar). Se queda con el mejor intento; desde
 * [SimpleScreen.MIN_ACCEPTED_OPTIONS] opciones lo acepta. Un tiempo agotado o un fallo de red no se reintentan.
 * Nunca registra el contenido de la pantalla.
 */
class SimpleScreenProducer(
    private val simplifier: ScreenSimplifier,
    private val validator: SimpleScreenValidator,
    private val clock: () -> Long = System::nanoTime,
    private val budgetMs: Long = BUDGET_MS,
    private val minRetryMs: Long = MIN_RETRY_MS
) {
    suspend fun produce(state: ScreenState, level: SimplifyLevel): SimpleProduction {
        val started = clock()
        val first = attempt(state, level, null, budgetMs)
        val firstScreen = first.screen ?: return fail(first.failure ?: SimpleFailure.UNREADABLE, null)
        val firstValidation = validator.validate(firstScreen, state)
        if ((firstValidation.screen?.options?.size ?: 0) >= SimpleScreen.MIN_OPTIONS) return ok(firstValidation, 1)

        val remaining = budgetMs - (clock() - started) / 1_000_000
        val tappable = state.nodes.count { it.isClickable && it.isEnabled }
        if (tappable < SimpleScreen.MIN_OPTIONS || remaining < minRetryMs) {
            Timber.i("Simple: sin reintento (tocables=%d, quedan %d ms)", tappable, remaining)
            return if (firstValidation.screen != null) ok(firstValidation, 1) else fail(SimpleFailure.FEW_OPTIONS, firstValidation)
        }

        Timber.i("Simple: pocas opciones válidas (%d), se reintenta una vez", firstValidation.screen?.options?.size ?: 0)
        val second = attempt(state, level, feedbackFor(firstScreen, state), remaining)
        val secondValidation = second.screen?.let { validator.validate(it, state) }

        val best = listOfNotNull(firstValidation, secondValidation)
            .filter { it.screen != null }
            .maxByOrNull { it.screen!!.options.size }
        if (best != null) return ok(best, 2)
        return fail(SimpleFailure.FEW_OPTIONS, secondValidation ?: firstValidation)
    }

    private suspend fun attempt(state: ScreenState, level: SimplifyLevel, feedback: String?, timeoutMs: Long): SimplifyAttempt =
        (simplifier as? DiagnosingSimplifier)?.attempt(state, level, feedback, timeoutMs)
            ?: SimplifyAttempt(simplifier.simplify(state, level), null)

    private fun ok(validation: SimpleValidation, attempts: Int): SimpleProduction {
        if (attempts > 1) Timber.i("Simple: se aceptó tras el reintento (opciones=%d)", validation.screen?.options?.size ?: 0)
        return SimpleProduction(validation, null)
    }

    private fun fail(failure: SimpleFailure, validation: SimpleValidation?): SimpleProduction {
        Timber.w("Simple: sin pantalla simple (motivo=%s)", failure.logName)
        return SimpleProduction(validation, failure)
    }

    /**
     * Aviso para el reintento: qué opciones se descartaron y por qué. Lo que se reenvía del propio modelo va
     * saneado (40 caracteres, sin saltos ni comillas) y un nodo inexistente no repite su id.
     */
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
                o.nodeId != null && node == null -> "su nodo no existe en la lista"
                node != null && !node.isClickable -> "el nodo ${node.nodeId} no es [tocable]"
                node != null && !node.isEnabled -> "el nodo ${node.nodeId} está deshabilitado"
                !usedTexts.add(DefaultSimpleScreenValidator.normalize(text)) -> "el texto estaba repetido"
                node != null && !usedNodes.add(node.nodeId) -> "el nodo ${node.nodeId} ya se usó en otra opción"
                else -> null
            }
            reason?.let { "\"${sanitize(text)}\": $it" }
        }
        return buildString {
            append("AVISO: en tu respuesta anterior se descartaron opciones (")
            append(problems.joinToString("; ").ifEmpty { "demasiadas o inválidas" })
            append("). Responde de nuevo el JSON completo con al menos 3 opciones válidas, ")
            append("cada una con el nodo de un elemento [tocable] y habilitado de la lista, sin repetir nodos.")
        }
    }

    private fun sanitize(text: String): String =
        text.replace(Regex("[\\r\\n\"“”'`]+"), " ").replace(Regex("\\s+"), " ").trim().take(40)

    private companion object {
        const val BUDGET_MS = 20_000L
        const val MIN_RETRY_MS = 8_000L
    }
}
