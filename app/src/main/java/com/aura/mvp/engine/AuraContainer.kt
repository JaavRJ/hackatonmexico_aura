package com.aura.mvp.engine

import android.content.Context
import com.aura.mvp.engine.contracts.AuraEngine
import com.aura.mvp.engine.contracts.GoalRoutePolicy
import com.aura.mvp.engine.contracts.IntentParser
import com.aura.mvp.engine.contracts.LocalModelManager
import com.aura.mvp.engine.contracts.NetworkMonitor
import com.aura.mvp.engine.contracts.ScreenSigner
import com.aura.mvp.engine.contracts.ScreenSimplifier
import com.aura.mvp.engine.contracts.ScreenStabilizer
import com.aura.mvp.engine.contracts.ModelPreference
import com.aura.mvp.engine.contracts.SimpleScreenCache
import com.aura.mvp.engine.contracts.SimpleScreenValidator
import com.aura.mvp.engine.routines.StructuralScreenSigner
import com.aura.mvp.engine.simple.CloudScreenSimplifier
import com.aura.mvp.engine.simple.CloudTaskResultReader
import com.aura.mvp.engine.contracts.TaskResultReader
import com.aura.mvp.engine.simple.DefaultSimpleScreenValidator
import com.aura.mvp.engine.simple.LruSimpleScreenCache
import com.aura.mvp.engine.local.AndroidNetworkMonitor
import com.aura.mvp.engine.local.DefaultGoalRoutePolicy
import com.aura.mvp.engine.local.GemmaIntentParser
import com.aura.mvp.engine.local.LiteRtLocalLlm
import com.aura.mvp.engine.local.LocalModels
import com.aura.mvp.engine.contracts.ReplySender
import com.aura.mvp.engine.contracts.ReplySuggester
import com.aura.mvp.engine.replies.CloudReplySuggester
import com.aura.mvp.engine.replies.GemmaReplySuggester
import com.aura.mvp.engine.replies.RoutingReplySuggester
import com.aura.mvp.engine.screen.AccessibilityScreenStabilizer
import com.aura.mvp.system.notifications.RemoteInputReplySender
import com.aura.mvp.orchestration.LocalIntentResolver
import com.aura.mvp.orchestration.SingleStepExecutor
import com.aura.mvp.orchestration.agent.LLMGateway
import com.aura.mvp.system.accessibility.AuraAccessibilityService
import com.aura.mvp.system.settings.AssistantPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.aura.mvp.BuildConfig
import com.aura.mvp.payments.PaymentsModule
import com.aura.mvp.payments.guard.HttpVerifyClient
import com.aura.mvp.payments.guard.ProtectionGuard
import com.aura.mvp.payments.guard.VerifyFlow
import com.aura.mvp.system.notifications.ChatNotifications
import com.aura.mvp.system.voice.VoiceOutputManager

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

    // ── Fase 5: respuestas sugeridas ──────────────────────────────────────────────────────────

    /** Gemma local si el ayudante está descargado; si no, la nube solo con «Teléfono y nube» e internet. */
    val replySuggester: ReplySuggester by lazy {
        RoutingReplySuggester(
            local = GemmaReplySuggester(localModelManager),
            cloud = CloudReplySuggester(),
            preference = { assistantPreferences.modelPreference },
            modelStatus = { localModelManager.status.value },
            network = networkMonitor
        )
    }

    val replySender: ReplySender by lazy { RemoteInputReplySender(appContext) }

    // ── Fase 4: modo Simple ───────────────────────────────────────────────────────────────────

    /** Simplificar va a la nube (PLAN §0, decisión 2): nunca con «Solo en el teléfono» ni sin internet. */
    val screenSimplifier: ScreenSimplifier by lazy {
        CloudScreenSimplifier(allowed = {
            assistantPreferences.modelPreference == ModelPreference.LOCAL_AND_CLOUD && networkMonitor.isOnline()
        })
    }

    /** La pantalla de resultado lee la respuesta con el mismo modelo en la nube y las mismas condiciones. */
    val taskResultReader: TaskResultReader by lazy {
        CloudTaskResultReader(allowed = {
            assistantPreferences.modelPreference == ModelPreference.LOCAL_AND_CLOUD && networkMonitor.isOnline()
        })
    }

    val simpleScreenValidator: SimpleScreenValidator by lazy { DefaultSimpleScreenValidator() }

    val screenSigner: ScreenSigner by lazy { StructuralScreenSigner() }

    /** Caduca cuando la app se actualiza (versión + fecha de instalación). */
    val simpleScreenCache: SimpleScreenCache by lazy {
        val pm = appContext.packageManager
        LruSimpleScreenCache(appVersion = { pkg ->
            pm.getPackageInfo(pkg, 0).let { "${it.longVersionCode}:${it.lastUpdateTime}" }
        })
    }

    // ── Pagos (PAY-010/013) ───────────────────────────────────────────────────────────────────

    /** Voz compartida de AURA para los avisos de pagos. */
    val voiceOutput: VoiceOutputManager by lazy { VoiceOutputManager(appContext) }

    private var paymentsStarted = false

    /**
     * Arranca la protección contra estafas (PAY-013) una vez, solo con backend real. Cada chat se inspecciona
     * por separado: un fallo de red no detiene la escucha.
     */
    fun startPayments() {
        if (paymentsStarted || PaymentsModule.usesFake()) return
        paymentsStarted = true
        val guard = ProtectionGuard(
            source = ChatNotifications,
            flow = VerifyFlow(HttpVerifyClient(BuildConfig.PAY_BASE_URL), voiceOutput::speak),
            usuario = { PaymentsModule.USUARIO },
        )
        appScope.launch {
            ChatNotifications.chats.collect { chat ->
                try { guard.inspect(chat) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
            }
        }
    }
}
