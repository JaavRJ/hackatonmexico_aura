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
 *  3. Ejecuta la acción en pantalla.
 *  4. Reporta el resultado — termina (sin loop autónomo).
 *
 * El loop autónomo completo se implementará en la Etapa 2 de orquestación.
 */
class SingleStepExecutor(private val llmGateway: LLMGateway) {

    /**
     * Ejecuta un solo paso del agente para el [goal] dado.
     *
     * @param goal       Instrucción en lenguaje natural del usuario.
     * @param onComplete Llamado con la acción decidida y si se ejecutó con éxito.
     * @param onError    Llamado con un mensaje de error legible si algo falla.
     */
    suspend fun executeOneStep(
        goal: String,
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

        // ── Paso 3: Ejecución ─────────────────────────────────────────────────
        val success = service.executeAction(action, screenState)
        Timber.i("SingleStepExecutor: ejecución ${if (success) "exitosa" else "fallida"}")

        onComplete(action, success)
    }
}
