package com.aura.mvp.engine

import android.content.Context
import com.aura.mvp.engine.contracts.AuraEngine
import com.aura.mvp.engine.contracts.GoalRoutePolicy
import com.aura.mvp.engine.contracts.IntentParser
import com.aura.mvp.engine.contracts.LocalModelManager
import com.aura.mvp.engine.contracts.NetworkMonitor
import com.aura.mvp.engine.contracts.ScreenStabilizer
import com.aura.mvp.engine.local.AndroidNetworkMonitor
import com.aura.mvp.engine.local.DefaultGoalRoutePolicy
import com.aura.mvp.engine.local.GemmaIntentParser
import com.aura.mvp.engine.local.LiteRtLocalLlm
import com.aura.mvp.engine.local.LocalModels
import com.aura.mvp.engine.screen.AccessibilityScreenStabilizer
import com.aura.mvp.orchestration.LocalIntentResolver
import com.aura.mvp.orchestration.SingleStepExecutor
import com.aura.mvp.orchestration.agent.LLMGateway
import com.aura.mvp.system.accessibility.AuraAccessibilityService
import com.aura.mvp.system.settings.AssistantPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Inyección manual (sin Hilt): las instancias compartidas de la app, creadas al primer uso.
 * Los modos y el overlay obtienen el motor desde aquí. [init] se llama en `AuraApplication.onCreate`.
 */
object AuraContainer {
    private lateinit var appContext: Context

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private val appScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main) }

    val screenStabilizer: ScreenStabilizer by lazy {
        AccessibilityScreenStabilizer(AuraAccessibilityService.screenChanges)
    }
    val llmGateway by lazy { LLMGateway() }
    private val executor by lazy { SingleStepExecutor(llmGateway, screenStabilizer, goalRoutePolicy) }
    private val goalRunner by lazy { SingleStepGoalRunner(executor) }

    val engine: AuraEngine by lazy { DefaultAuraEngine(goalRunner, appScope) }

    // ── Fase 2: modelo local ──────────────────────────────────────────────────────────────────

    val assistantPreferences: AssistantPreferences by lazy { AssistantPreferences(appContext) }

    /** Única instancia también para `ModelDownloadService` (vía `LocalModels`). */
    val localModelManager: LocalModelManager by lazy {
        val ctx = appContext
        LocalModels.manager(ctx) { LiteRtLocalLlm(ctx) }
    }

    val intentParser: IntentParser by lazy { GemmaIntentParser(localModelManager) }

    val networkMonitor: NetworkMonitor by lazy { AndroidNetworkMonitor(appContext) }

    val goalRoutePolicy: GoalRoutePolicy by lazy {
        DefaultGoalRoutePolicy(
            rules = LocalIntentResolver::resolve,
            network = networkMonitor,
            preference = { assistantPreferences.modelPreference },
            modelStatus = { localModelManager.status.value },
            parser = intentParser
        )
    }
}
