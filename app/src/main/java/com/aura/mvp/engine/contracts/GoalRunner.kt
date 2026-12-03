package com.aura.mvp.engine.contracts

import com.aura.mvp.orchestration.agent.AgentAction

/**
 * Lo que el motor usa para ejecutar una petición. Hoy lo implementa un adaptador sobre
 * `SingleStepExecutor`; en pruebas, un ejecutor falso. Permite probar el motor sin teléfono.
 *
 * [run] es cancelable: al cancelar la corrutina no debe ejecutarse ninguna acción más.
 * Exactamente uno de onClarification / onComplete / onError se llama al terminar (salvo cancelación).
 */
interface GoalRunner {
    suspend fun run(goal: String, turbo: Boolean, listener: GoalListener)
}

interface GoalListener {
    fun onStatus(status: String)
    fun onBeforeAction(action: AgentAction)
    fun onClarification(question: String)
    fun onComplete(action: AgentAction, success: Boolean)
    fun onError(reason: String)

    /** Suspende hasta que la persona responda. true = aprobada. */
    suspend fun onConfirmation(question: String): Boolean
}
