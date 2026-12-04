package com.aura.mvp.engine.contracts

import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.ScrollDirection
import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// ── Fase 3: rutinas aprendidas («skills») ─────────────────────────────────────────────────────
// Una tarea que terminó con evidencia de éxito se guarda como secuencia de pasos con selectores
// robustos (no los n42 efímeros). La siguiente vez que se pide algo equivalente, AURA sigue la
// rutina y solo valida cada pantalla; si algo no coincide, cae al ciclo normal desde ese paso.
// Diseño en PLAN §7; tareas en PLAN §16.4.
//
// Almacenamiento decidido: JSON en filesDir con kotlinx-serialization (sin Room). Cada rutina es
// un objeto serializable; las semillas viven en assets/routines/*.json con el mismo formato.

/**
 * Cómo volver a encontrar un nodo en otra visita a la misma pantalla. Se intenta en este orden:
 * [resourceId] → [contentDescription] / [text] (ya con parámetros sustituidos) → [className] +
 * [relativePosition]. Un selector sin ninguno de los tres primeros solo se usa si la firma de
 * pantalla coincide. Los textos pueden llevar parámetros: `"{contacto}"`.
 */
@Serializable
data class NodeSelector(
    val resourceId: String? = null,
    val className: String? = null,
    val text: String? = null,
    val contentDescription: String? = null,
    /** true = basta con que el texto o la descripción CONTENGA [text] (p. ej. el primer resultado con «{contacto}»). */
    val textContains: Boolean = false,
    /** Centro del nodo como fracción de la pantalla (0..1), último recurso para desempatar. */
    val relativePosition: RelativePosition? = null
)

@Serializable
data class RelativePosition(val x: Float, val y: Float)

/**
 * Huella estructural de una pantalla: paquete + ids de recurso y clases de los nodos, sin textos
 * variables (saldo, hora, nombres). Dos visitas a «el chat de WhatsApp» dan el mismo [hash] aunque
 * cambie el contacto; la lista de chats y un chat dan hashes distintos.
 */
@Serializable
data class ScreenSignature(val packageName: String, val hash: String)

/** Un paso grabado. [expectedScreen] null = no se comprueba la pantalla antes de este paso. */
@Serializable
sealed interface RoutineStep {
    val expectedScreen: ScreenSignature?

    @Serializable @SerialName("abrir_app")
    data class OpenApp(val packageName: String, override val expectedScreen: ScreenSignature? = null) : RoutineStep

    /**
     * @param final último paso que cumple la tarea (enviar, llamar). Pasa por FinalActionPolicy.
     * @param sensitive pago, borrado o cierre de sesión. Pasa por ActionSandbox aunque haya turbo.
     */
    @Serializable @SerialName("tocar")
    data class Tap(
        val target: NodeSelector,
        override val expectedScreen: ScreenSignature? = null,
        val final: Boolean = false,
        val sensitive: Boolean = false
    ) : RoutineStep

    /** [value] es plantilla: `"{mensaje}"`. */
    @Serializable @SerialName("escribir")
    data class Type(
        val target: NodeSelector,
        val value: String,
        override val expectedScreen: ScreenSignature? = null
    ) : RoutineStep

    @Serializable @SerialName("desplazar")
    data class Scroll(
        val direction: ScrollDirection,
        val target: NodeSelector? = null,
        override val expectedScreen: ScreenSignature? = null
    ) : RoutineStep

    @Serializable @SerialName("atras")
    data class Back(override val expectedScreen: ScreenSignature? = null) : RoutineStep
}

/** Cómo saber que la rutina funcionó al final (además de CompletionEvidence). */
@Serializable
sealed interface RoutineVerification {
    /** Un nodo visible cuyo texto contiene [text] (plantilla), p. ej. el mensaje recién enviado. */
    @Serializable @SerialName("texto_visible")
    data class TextVisible(val text: String) : RoutineVerification

    @Serializable @SerialName("pantalla")
    data class ScreenIs(val signature: ScreenSignature) : RoutineVerification
}

/**
 * @param id estable y legible: `"whatsapp.enviar_mensaje"`.
 * @param intent intención canónica que la activa (la misma que devuelve [IntentParser]).
 * @param parameters nombres de los parámetros que usan las plantillas; coinciden con las claves
 *   de [ParsedIntent.params] («contacto», «mensaje», «consulta»).
 * @param seed true = escrita a mano (assets); no se borra al fallar, solo se desactiva.
 * @param enabled false tras [MAX_CONSECUTIVE_FAILURES] fallos seguidos.
 */
@Serializable
data class Routine(
    val id: String,
    val intent: IntentKind,
    val appPackage: String,
    val parameters: List<String>,
    val steps: List<RoutineStep>,
    val verification: RoutineVerification? = null,
    val successes: Int = 0,
    val failures: Int = 0,
    val consecutiveFailures: Int = 0,
    val enabled: Boolean = true,
    val seed: Boolean = false,
    /** Texto para la pantalla «Cosas que AURA ya sabe hacer»: «Mandar un WhatsApp». */
    val description: String = "",
    val version: Int = FORMAT_VERSION
) {
    companion object {
        const val FORMAT_VERSION = 1
        const val MAX_CONSECUTIVE_FAILURES = 2
    }
}

/** Sustituye `{nombre}` por su valor. Los parámetros que no estén en [args] se dejan tal cual. */
fun String.fillTemplate(args: Map<String, String>): String =
    PARAM.replace(this) { m -> args[m.groupValues[1]] ?: m.value }

/** Parámetros de la rutina que faltan en [args] (vacíos cuentan como faltantes). */
fun Routine.missingParameters(args: Map<String, String>): List<String> =
    parameters.filter { args[it].isNullOrBlank() }

private val PARAM = Regex("""\{([a-z_]+)\}""")

/**
 * Formato único de los archivos de rutinas (filesDir y los .json de assets/routines). El tipo de cada paso
 * va en la clave `"tipo"` («abrir_app», «tocar», «escribir», «desplazar», «atras»).
 */
val RoutineJson: Json = Json {
    ignoreUnknownKeys = true
    classDiscriminator = "tipo"
    prettyPrint = true
}

// ── Puertos (cada uno es una tarea de §16.4) ──────────────────────────────────────────────────

/** T-31. Pura y determinista: mismo [ScreenState] → misma firma. */
fun interface ScreenSigner {
    fun signatureOf(state: ScreenState): ScreenSignature
}

/** T-31. */
interface NodeSelectorResolver {
    /** Selector más robusto posible para [node] dentro de [state] (para grabar). */
    fun selectorFor(node: ScreenNode, state: ScreenState): NodeSelector

    /**
     * Nodo que corresponde a [selector] en [state], con los parámetros ya sustituidos; null si no hay
     * uno solo que coincida (ambigüedad = null, nunca se adivina).
     */
    fun resolve(selector: NodeSelector, state: ScreenState, args: Map<String, String> = emptyMap()): ScreenNode?
}

/** T-34. Todas las funciones son seguras desde cualquier hilo; nunca lanzan salvo CancellationException. */
interface RoutineStore {
    suspend fun all(): List<Routine>

    /** Rutina activa para esa intención y app, o null. */
    suspend fun find(intent: IntentKind, appPackage: String): Routine?

    /** Inserta o reemplaza por [Routine.id]. Escritura atómica. */
    suspend fun save(routine: Routine)

    suspend fun delete(id: String)

    /** Actualiza contadores y desactiva tras [Routine.MAX_CONSECUTIVE_FAILURES]; devuelve la rutina nueva. */
    suspend fun recordResult(id: String, success: Boolean): Routine?
}

/**
 * T-32. Se alimenta desde SingleStepExecutor mientras corre el ciclo normal. Una grabación por petición.
 * No graba en apps suspendidas (bancarias) ni pasos sobre campos de contraseña: en esos casos
 * [finish] devuelve null.
 */
interface RoutineRecorder {
    fun start(goal: String, intent: ParsedIntent?)

    /** Después de cada acción ejecutada. [after] null si no se pudo leer la pantalla. */
    fun onStepExecuted(before: ScreenState, action: AgentAction, after: ScreenState?)

    /**
     * Cierra la grabación. Solo con [success] = true (CompletionEvidence) devuelve una rutina, con los
     * valores concretos de la intención ya convertidos en parámetros («Laura» → «{contacto}»).
     */
    fun finish(success: Boolean): Routine?

    fun cancel()
}

/** Resultado de reproducir una rutina. */
sealed interface RoutineRunResult {
    data object Completed : RoutineRunResult

    /**
     * La pantalla no coincidió en [stepIndex]: el ciclo normal sigue desde ahí con [remainingGoal].
     * Si el ciclo termina bien, la rutina se vuelve a grabar desde ese paso.
     */
    data class FellBack(val stepIndex: Int, val remainingGoal: String) : RoutineRunResult

    /** La persona rechazó una confirmación o pidió cancelar. No cuenta como fallo de la rutina. */
    data object Cancelled : RoutineRunResult

    data class Failed(val reason: String) : RoutineRunResult
}

/** T-33. */
interface RoutineRunner {
    /**
     * Ejecuta [routine] con [args] sin llamar al modelo. Antes de cada paso espera pantalla estable,
     * compara [RoutineStep.expectedScreen] y resuelve el selector; si algo no coincide → [RoutineRunResult.FellBack].
     * Los pasos `final` o `sensitive` llaman a [confirm] (que aplica FinalActionPolicy / turbo) antes de tocar.
     * Nunca lanza salvo CancellationException.
     */
    suspend fun run(
        routine: Routine,
        args: Map<String, String>,
        goal: String,
        confirm: suspend (question: String) -> Boolean,
        onStatus: (String) -> Unit = {}
    ): RoutineRunResult
}

/** T-35. Rutina elegida para una petición, con sus parámetros ya completos. */
data class RoutineMatch(val routine: Routine, val args: Map<String, String>)

/** T-35. La consulta GoalRoutePolicy después de las reglas fijas y antes de la nube. */
fun interface RoutineMatcher {
    /** null si no hay rutina activa o faltan parámetros. */
    suspend fun match(intent: ParsedIntent, appPackage: String): RoutineMatch?
}
