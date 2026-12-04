package com.aura.mvp.engine.contracts

import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// ── Fase 4: modo Simple (interfaz generativa) ─────────────────────────────────────────────────
// AURA lee la pantalla de la app, un modelo decide qué es lo importante y AURA dibuja una pantalla
// propia con pocas tarjetas grandes. Al tocar una tarjeta, AURA hace los toques reales en la app.
// Diseño en PLAN §3; tareas en PLAN §16.5.
//
// El JSON del modelo usa las claves en español de PLAN §3 (@SerialName); en Kotlin van en inglés.

/** «Qué tan simple» (preferencia `simplifyLevel` en AssistantPreferences). */
enum class SimplifyLevel {
    /** Ligero: la app original con una barra de 3 atajos grandes encima. */
    LIGHT,
    /** Tarjetas (predeterminado): la pantalla generada tapa la app; datos clave + 3 a 5 tarjetas. */
    CARDS,
    /** Guiado: una pregunta a la vez, por voz, con 2 o 3 botones. */
    GUIDED
}

/** Dato que se muestra grande («Tu saldo» → «$4,820»). [value] debe aparecer textual en la pantalla. */
@Serializable
data class SimpleDatum(
    @SerialName("etiqueta") val label: String,
    @SerialName("valor") val value: String,
    @SerialName("nodo") val nodeId: String? = null
)

/**
 * Una tarjeta. Apunta a un nodo real ([nodeId], se toca directo) o a un objetivo de varios pasos
 * ([goal], se manda como [EngineEvent.Goal] o se resuelve con una rutina). Al menos uno de los dos.
 * [sensitive] = pide confirmación (pagos, envíos de dinero, borrados), además de lo que detecte ActionSandbox.
 */
@Serializable
data class SimpleOption(
    @SerialName("texto") val text: String,
    @SerialName("objetivo") val goal: String? = null,
    @SerialName("nodo") val nodeId: String? = null,
    @SerialName("sensible") val sensitive: Boolean = false
) {
    val hasTarget: Boolean get() = nodeId != null || !goal.isNullOrBlank()
}

/** Salida del modelo (herramienta `present_simple_screen`) ya parseada. */
@Serializable
data class SimpleScreen(
    @SerialName("titulo") val title: String,
    @SerialName("datos") val data: List<SimpleDatum> = emptyList(),
    @SerialName("opciones") val options: List<SimpleOption>,
    @SerialName("pregunta_guiada") val guidedQuestion: String? = null
) {
    companion object {
        /** Lo que se le pide al modelo; con menos se reintenta una vez. */
        const val MIN_OPTIONS = 3
        /** Lo mínimo que se acepta dibujar tras reintentar (el validador no deja pasar menos). */
        const val MIN_ACCEPTED_OPTIONS = 2
        const val MAX_OPTIONS = 5
        /** En grado Ligero solo se muestran las primeras. */
        const val LIGHT_OPTIONS = 3
        const val MAX_DATA = 3
    }
}

/** Para leer la salida del modelo: tolera claves de más y comillas flojas. Las cercas de markdown las quita el parser de T-41. */
val SimpleScreenJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

/** T-41. Convierte una pantalla en [SimpleScreen]. Nunca lanza salvo CancellationException. */
interface ScreenSimplifier {
    val isLocal: Boolean

    /** null si el modelo no está disponible o la salida es inválida tras UN reintento. Sin validar contra la pantalla. */
    suspend fun simplify(state: ScreenState, level: SimplifyLevel): SimpleScreen?
}

/**
 * Resultado de validar. [screen] null = quedaron menos de [SimpleScreen.MIN_ACCEPTED_OPTIONS] opciones válidas
 * (no se dibuja; se sigue en modo Normal; ver MIN_ACCEPTED_OPTIONS). Los contadores alimentan la métrica de PLAN §11.
 */
data class SimpleValidation(
    val screen: SimpleScreen?,
    val droppedOptions: Int,
    val droppedData: Int
)

/**
 * T-41. Pura. Reglas (PLAN §3, punto 2):
 * - Opción sin destino, o con [SimpleOption.nodeId] que no existe en [state] o no es clicable → fuera.
 * - Dato cuyo [SimpleDatum.value] no aparece textual en algún nodo de [state] → fuera (no se inventan saldos).
 * - Más de [SimpleScreen.MAX_OPTIONS] opciones o [SimpleScreen.MAX_DATA] datos → se recortan.
 * - Textos duplicados → se queda la primera.
 */
fun interface SimpleScreenValidator {
    fun validate(screen: SimpleScreen, state: ScreenState): SimpleValidation
}

/**
 * T-43. Clave = [ScreenSignature] de la Fase 3 (misma pantalla con otros datos → misma entrada).
 *
 * Recibe la pantalla porque los `nodo` («n12») cambian en cada lectura: [put] guarda con qué nodo
 * real se corresponde cada opción y cada dato, y [get] los vuelve a ubicar en [ScreenState] actual.
 */
interface SimpleScreenCache {
    /**
     * Pantalla guardada para [signature] adaptada a [state]: los `nodo` apuntan a los nodos de [state] y
     * los datos traen el texto que hay ahora (el saldo nuevo). null si no hay entrada, caducó o alguna
     * opción ya no se encuentra en [state]. Sin validar: se pasa por [SimpleScreenValidator] igual que la del modelo.
     */
    fun get(signature: ScreenSignature, state: ScreenState): SimpleScreen?

    /** [screen] ya validada contra [state] (la pantalla de la que salió). */
    fun put(signature: ScreenSignature, screen: SimpleScreen, state: ScreenState)

    /** Borra todo lo de una app (p. ej. tras actualizarse). */
    fun invalidate(packageName: String)
}

/** Lo que dibuja el overlay del modo Simple. */
sealed interface SimpleScreenState {
    /** Leyendo y simplificando; se muestra el nombre de la app y «Preparando tu pantalla…». */
    data class Preparing(
        val appLabel: String,
        /** Grado vigente: en Ligero «Preparando» es la barra de abajo, nunca pantalla completa. */
        val level: SimplifyLevel = SimplifyLevel.CARDS,
        /** Ligero con una barra ya a la vista: se mantiene (apagada) con un indicador mientras se prepara la nueva. */
        val previous: SimpleScreen? = null
    ) : SimpleScreenState

    data class Showing(val screen: SimpleScreen, val level: SimplifyLevel) : SimpleScreenState

    /** AURA está haciendo los toques en la app; el overlay se oculta y queda el bloqueo táctil. */
    data class Working(
        val description: String,
        /** true = pantalla completa aunque no hubiera ventana puesta (Tarjetas/Guiado al volver de una aclaración). */
        val cover: Boolean = false
    ) : SimpleScreenState

    /** No se pudo simplificar esta pantalla; [reason] es un texto para la persona. */
    data class Unavailable(val reason: String, val level: SimplifyLevel = SimplifyLevel.CARDS) : SimpleScreenState
}

interface SimpleScreenCallbacks {
    fun onOptionChosen(option: SimpleOption)

    /** Grado Guiado o botón de micrófono: la persona contesta hablando. */
    fun onVoice()

    /** «Ver la app como es»: sale del modo Simple en esta pantalla. */
    fun onExit()
}

/** T-44. Ventana a pantalla completa (Compose). La implementa ComposeOverlayHost. Hilo principal. */
interface SimpleScreenHost {
    fun showSimpleScreen(state: SimpleScreenState, callbacks: SimpleScreenCallbacks)
    fun hideSimpleScreen()

    /** Quita la ventana un rato (el modo sigue activo y la volverá a poner); por defecto igual que [hideSimpleScreen]. */
    fun suspendSimpleScreen() = hideSimpleScreen()
}
