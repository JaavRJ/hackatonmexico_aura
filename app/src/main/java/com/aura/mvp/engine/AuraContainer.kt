package com.aura.mvp.engine

import com.aura.mvp.engine.contracts.AuraEngine
import com.aura.mvp.engine.contracts.ScreenStabilizer
import com.aura.mvp.engine.screen.AccessibilityScreenStabilizer
import com.aura.mvp.orchestration.SingleStepExecutor
import com.aura.mvp.orchestration.agent.LLMGateway
import com.aura.mvp.system.accessibility.AuraAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Inyección manual (sin Hilt): las instancias compartidas de la app, creadas al primer uso.
 * Los modos y el overlay obtienen el motor desde aquí.
 */
object AuraContainer {
    private val appScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main) }

    val screenStabilizer: ScreenStabilizer by lazy {
        AccessibilityScreenStabilizer(AuraAccessibilityService.screenChanges)
    }
    val llmGateway by lazy { LLMGateway() }
    private val executor by lazy { SingleStepExecutor(llmGateway, screenStabilizer) }
    private val goalRunner by lazy { SingleStepGoalRunner(executor) }

    val engine: AuraEngine by lazy { DefaultAuraEngine(goalRunner, appScope) }
}
