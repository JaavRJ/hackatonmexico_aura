package com.aura.mvp.orchestration

import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.LLMGateway
import com.aura.mvp.system.accessibility.AuraAccessibilityService
import com.aura.mvp.system.accessibility.ScreenState
import com.aura.mvp.system.accessibility.ScreenTreeSerializer
import timber.log.Timber

/**
 * Ejecuta un único paso del agente por instrucción del usuario.
 *
 * Flujo:
 *  1. Lee el árbol de accesibilidad de la pantalla actual.
 *  2. Consulta al LLM para decidir la próxima acción.
 *  3. Si es una aclaración, la entrega sin bloquear la pantalla ni ejecutar gestos.
 *  4. Si es una acción en pantalla, notifica antes para activar el bloqueo táctil (TouchLock).
 *  5. Ejecuta la acción y reporta el resultado.
 */
class SingleStepExecutor(private val llmGateway: LLMGateway) {

    /**
     * Procesa una instrucción del usuario diferenciando aclaraciones de acciones en pantalla.
     *
     * @param goal                   Instrucción del usuario.
     * @param onClarificationNeeded  Llamado si el LLM necesita más información (no bloquea pantalla).
     * @param onBeforeActionExecution Llamado justo antes de ejecutar una acción real (permite activar TouchLock).
     * @param onComplete             Llamado al finalizar la ejecución de la acción.
     * @param onError                Llamado ante errores de conexión o servicio.
     */
    suspend fun processGoal(
        goal: String,
        onClarificationNeeded: (message: String) -> Unit,
        onBeforeActionExecution: (action: AgentAction) -> Unit,
        onComplete: (action: AgentAction, success: Boolean) -> Unit,
        onError: (reason: String) -> Unit
    ) {
        val service = AuraAccessibilityService.instance
        if (service == null) {
            Timber.w("SingleStepExecutor: servicio de accesibilidad no disponible")
            onError("El Servicio de Accesibilidad de AURA no está activo.")
            return
        }

        if (AuraAccessibilityService.isSuspended) {
            Timber.w("SingleStepExecutor: AURA suspendida (app bancaria en primer plano)")
            onError("AURA está suspendida porque hay una app bancaria abierta.")
            return
        }

        // ── Paso 1: Percepción ────────────────────────────────────────────────
        val root = service.getScreenRoot()
        val screenState: ScreenState? = if (root != null) {
            val serializer = ScreenTreeSerializer()
            val state = serializer.serialize(root)
            Timber.d("SingleStepExecutor: árbol capturado — ${state.nodes.size} nodos, pkg=${state.activePackage}")
            state
        } else {
            Timber.w("SingleStepExecutor: árbol de accesibilidad vacío, se continúa sin contexto visual")
            null
        }

        // ── Paso 2: Decisión (LLM) ────────────────────────────────────────────
        val action = try {
            llmGateway.decideNextStep(
                goal = goal,
                screenState = screenState ?: ScreenState(fromAccessibilityTree = false)
            )
        } catch (e: Exception) {
            Timber.e(e, "SingleStepExecutor: error consultando el LLM")
            onError("No se pudo contactar al asistente. Verifica tu conexión a internet.")
            return
        }

        if (action == null) {
            Timber.w("SingleStepExecutor: el LLM no devolvió una acción válida")
            onError("El asistente no entendió la instrucción. Intenta decirla de otra forma.")
            return
        }

        Timber.i("SingleStepExecutor: acción decidida = ${action::class.simpleName}")

        // ── Paso 3: Aclaración vs Acción Física ────────────────────────────────
        if (action is AgentAction.RequestClarification) {
            // El agente no necesita interactuar con la pantalla; pide aclaración en el BottomSheet.
            onClarificationNeeded(action.message)
            return
        }

        if (action is AgentAction.GoalReached) {
            onComplete(action, true)
            return
        }

        // Si es una acción en pantalla (tap, scroll, launch, etc.), notificamos para bloquear
        onBeforeActionExecution(action)

        // Breve pausa para permitir que el overlay de TouchLock se dibuje
        kotlinx.coroutines.delay(100L)

        val success = service.executeAction(action, screenState)
        Timber.i("SingleStepExecutor: ejecución ${if (success) "exitosa" else "fallida"}")

        // Si fue lanzamiento de app, esperamos un momento para que el sistema abra la aplicación en primer plano antes de desbloquear
        if (action is AgentAction.DiagnoseAndLaunchApp) {
            kotlinx.coroutines.delay(800L)
        } else {
            kotlinx.coroutines.delay(250L)
        }

        onComplete(action, success)
    }

    /**
     * Compatibilidad hacia atrás para llamadas directas de un solo paso.
     */
    suspend fun executeOneStep(
        goal: String,
        onComplete: (action: AgentAction, success: Boolean) -> Unit,
        onError: (reason: String) -> Unit
    ) {
        processGoal(
            goal = goal,
            onClarificationNeeded = { msg ->
                onComplete(AgentAction.RequestClarification(msg), true)
            },
            onBeforeActionExecution = {},
            onComplete = onComplete,
            onError = onError
        )
    }
}
