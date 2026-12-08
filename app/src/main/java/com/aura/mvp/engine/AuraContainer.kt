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
import com.aura.mvp.payments.charge.HttpChargeClient
import com.aura.mvp.payments.sell.SellItem
import com.aura.mvp.payments.ui.AuraPaymentsVoiceHandler
import com.aura.mvp.payments.ui.PaymentsAwareEngine
import com.aura.mvp.payments.ui.PaymentsRequests
import com.aura.mvp.payments.ui.ReplySenderSellMessenger
import com.aura.mvp.payments.ui.RequestsSellConfirmer
import com.aura.mvp.payments.voice.PaymentsVoiceRouter
import com.aura.mvp.presentation.MainActivity
import com.aura.mvp.engine.contracts.EngineEvent
import com.aura.mvp.engine.contracts.IncomingChat
import android.content.Intent
import android.net.Uri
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

    private val coreEngine: AuraEngine by lazy { DefaultAuraEngine(goalRunner, appScope) }

    /** Los pagos por voz (PAY-011) van por delante: si la frase era de pagos no llega al motor. */
    val engine: AuraEngine by lazy {
        PaymentsAwareEngine(coreEngine) { text -> PaymentsVoiceRouter(paymentsVoiceHandler).route(text) }
    }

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

    /** Pantallas de pagos pedidas por voz; MainActivity las dibuja. */
    val paymentsRequests = PaymentsRequests()

    private val recentChats = java.util.concurrent.ConcurrentHashMap<String, IncomingChat>()

    private val paymentsVoiceHandler: AuraPaymentsVoiceHandler by lazy {
        val backend = !PaymentsModule.usesFake()
        val messenger = ReplySenderSellMessenger(
            sender = replySender,
            findChat = { buyer -> ReplySenderSellMessenger.match(recentChats.values, buyer) },
            fallback = { _, text -> shareText(text) },
        )
        val sellItem = SellItem(
            PaymentsModule.api, HttpChargeClient(BuildConfig.PAY_BASE_URL), messenger, RequestsSellConfirmer(paymentsRequests),
        )
        AuraPaymentsVoiceHandler(
            usuario = PaymentsModule.usuario(appContext),
            api = PaymentsModule.api,
            requests = paymentsRequests,
            scope = appScope,
            speak = voiceOutput::speak,
            openApp = { openMainActivity() },
            startGoal = { goal -> coreEngine.send(EngineEvent.Goal(goal)) },
            openUrl = { url -> openUrlInBrowser(url) },
            sellRunner = { intent -> sellItem.run(PaymentsModule.usuario(appContext), intent) },
            backendAvailable = backend,
            baseUrl = BuildConfig.PAY_BASE_URL,
        )
    }

    private fun openMainActivity() {
        appContext.startActivity(
            Intent(appContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    private fun openUrlInBrowser(url: String) {
        runCatching {
            appContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Sin chat reciente del comprador: abre WhatsApp con el link listo; la persona elige el contacto y envía. */
    private fun shareText(text: String): Boolean = runCatching {
        val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
        val whatsApp = Intent(send).setPackage("com.whatsapp").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            appContext.startActivity(whatsApp)
        } catch (_: Exception) {
            appContext.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }.isSuccess

    private var chatsCollected = false
    private var paymentsStarted = false

    /**
     * Arranca la protección contra estafas (PAY-013) una vez, solo con backend real. Cada chat se inspecciona
     * por separado: un fallo de red no detiene la escucha.
     */
    fun startPayments() {
        if (!chatsCollected) {
            chatsCollected = true
            appScope.launch { ChatNotifications.chats.collect { if (!it.isGroup) recentChats[it.key] = it } }
        }
        if (paymentsStarted || PaymentsModule.usesFake()) return
        paymentsStarted = true
        val guard = ProtectionGuard(
            source = ChatNotifications,
            flow = VerifyFlow(HttpVerifyClient(BuildConfig.PAY_BASE_URL), voiceOutput::speak),
            usuario = { PaymentsModule.usuario(appContext) },
        )
        appScope.launch {
            ChatNotifications.chats.collect { chat ->
                try { guard.inspect(chat) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
            }
        }
    }
}
