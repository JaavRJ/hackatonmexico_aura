package com.aura.mvp.engine.contracts

import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// ── Fase 4: modo Simple (interfaz generativa) ─────────────────────────────────────────────────
// AURA lee la pantalla de la app, un modelo decide qué es lo importante y AURA dibuja una pantalla
// propia con pocas tarjetas grandes (demo «AURA Simple»). Al tocar una tarjeta, AURA hace la tarea
// completa en la app con el motor y muestra la respuesta en grande y en voz alta.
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
 * Una tarjeta. [nodeId] es el botón real de la app con el que empieza (ancla: una opción sin un botón
 * real que la respalde no se dibuja). [goal] es la tarea completa que AURA manda al motor al tocarla
 * («ver cuánto dinero tengo»); sin objetivo se usa [text]. [icon] es una clave del catálogo fijo
 * (`SimpleIcons`). [sensitive] = pide confirmación antes de empezar (dinero, borrados, cerrar sesión).
 */
@Serializable
data class SimpleOption(
    @SerialName("texto") val text: String,
    @SerialName("objetivo") val goal: String? = null,
    @SerialName("nodo") val nodeId: String? = null,
    @SerialName("sensible") val sensitive: Boolean = false,
    @SerialName("icono") val icon: String? = null
) {
    /** Lo que se le pide al motor. */
    val task: String get() = goal?.takeIf { it.isNotBlank() } ?: text
}

/** Salida del modelo (herramienta `present_simple_screen`) ya parseada. */
@Serializable
data class SimpleScreen(
    /** Cómo se le dice a la app («Tu banco», «Tus mensajes»). */
    @SerialName("titulo") val title: String,
    @SerialName("datos") val data: List<SimpleDatum> = emptyList(),
    @SerialName("opciones") val options: List<SimpleOption>,
    @SerialName("pregunta_guiada") val guidedQuestion: String? = null,
    /** Lo que AURA dice al mostrar la pantalla («Estás en tu banco. ¿Qué quieres hacer?»). */
    @SerialName("saludo") val greeting: String? = null,
    /** Clave del catálogo fijo para el encabezado (banco, mensajes…). */
    @SerialName("icono") val icon: String? = null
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
 * - Opción sin [SimpleOption.nodeId], o con uno que no existe en [state] o no es clicable → fuera.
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

/** Respuesta de una tarea ya hecha, para mostrarla en grande («Tienes en tu cuenta» → «$4,820»). */
@Serializable
data class SimpleResult(
    /** Una o dos oraciones que AURA dice en voz alta. */
    @SerialName("frase") val phrase: String,
    /** Cada [SimpleDatum.value] debe aparecer textual en la pantalla, como en [SimpleScreen.data]. */
    @SerialName("datos") val data: List<SimpleDatum> = emptyList()
)

/**
 * Lee la respuesta a [goal] en la pantalla a la que llegó el motor. Valida contra [state]: datos que no
 * aparecen se quitan y una frase con cifras que no están en la pantalla se descarta. null si no hay
 * modelo, no está permitido o no salió nada válido. Nunca lanza salvo CancellationException.
 * [done] = lo que el motor dice que hizo (su resumen al terminar), para no responder «Ya abrí…» cuando la
 * tarea se completó (p. ej. tras preguntar la hora de una alarma).
 */
fun interface TaskResultReader {
    suspend fun read(goal: String, state: ScreenState, done: String?): SimpleResult?
}

/** Lo que dibuja el overlay del modo Simple. */
sealed interface SimpleScreenState {
    /** Leyendo y simplificando (o leyendo el resultado); encabezado con el nombre de la app y [message]. */
    data class Preparing(val appLabel: String, val message: String? = null) : SimpleScreenState

    /**
     * Tarjetas. [helpName] = nombre del familiar guardado (tarjeta roja «Pedir ayuda a mi familia»), null
     * si no hay. [confirming] = tarjeta sensible esperando «Sí, continuar» / «No, regresar».
     * [readOnly] = app protegida (banco, IMSS, SAT): AURA solo lee; tocar una tarjeta dice dónde tocar en
     * la app, nunca toca ni manda tareas al motor.
     */
    data class Showing(
        val screen: SimpleScreen,
        val level: SimplifyLevel,
        val helpName: String? = null,
        val confirming: SimpleOption? = null,
        val readOnly: Boolean = false
    ) : SimpleScreenState

    /** AURA está haciendo la tarea en la app; el overlay se oculta y el modo Normal dibuja el progreso. */
    data class Working(val description: String) : SimpleScreenState

    /** La respuesta en grande con «Regresar». [success] false = no se pudo y [result] explica por qué. */
    data class Result(
        val title: String,
        val icon: String?,
        val result: SimpleResult,
        val success: Boolean
    ) : SimpleScreenState

    /** No se pudo simplificar esta pantalla; [reason] es un texto para la persona. */
    data class Unavailable(val reason: String, val helpName: String? = null) : SimpleScreenState
}

interface SimpleScreenCallbacks {
    fun onOptionChosen(option: SimpleOption)

    /** Respuesta a la confirmación de una tarjeta sensible. */
    fun onConfirm(approved: Boolean)

    /** «Decirlo con mi voz»: la persona contesta hablando. */
    fun onVoice()

    /** «Regresar» desde el resultado: vuelve a las tarjetas. */
    fun onBack()

    /** Tarjeta roja: llamar al familiar guardado. */
    fun onHelp()

    /** «Ver la app normal»: sale del modo Simple en esta pantalla. */
    fun onExit()
}

/** T-44. Ventana a pantalla completa (Compose). La implementa ComposeOverlayHost. Hilo principal. */
interface SimpleScreenHost {
    fun showSimpleScreen(state: SimpleScreenState, callbacks: SimpleScreenCallbacks)
    fun hideSimpleScreen()
}
