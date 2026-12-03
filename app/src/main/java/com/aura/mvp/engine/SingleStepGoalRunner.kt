package com.aura.mvp.engine

import com.aura.mvp.engine.contracts.GoalListener
import com.aura.mvp.engine.contracts.GoalRunner
import com.aura.mvp.orchestration.SingleStepExecutor

/** Adaptador de [SingleStepExecutor] al contrato [GoalRunner]. */
class SingleStepGoalRunner(private val executor: SingleStepExecutor) : GoalRunner {
    override suspend fun run(goal: String, turbo: Boolean, listener: GoalListener) {
        executor.processGoal(
            goal = goal,
            onClarificationNeeded = listener::onClarification,
            onBeforeActionExecution = listener::onBeforeAction,
            onStepStatus = listener::onStatus,
            onComplete = listener::onComplete,
            onError = listener::onError,
            turbo = turbo,
            onConfirmation = listener::onConfirmation
        )
    }
}
