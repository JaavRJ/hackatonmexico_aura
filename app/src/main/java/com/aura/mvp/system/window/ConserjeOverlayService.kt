package com.aura.mvp.system.window

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowInsets
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import com.aura.mvp.system.settings.AssistantPreferences
import com.aura.mvp.presentation.AuraTexts
import com.aura.mvp.presentation.theme.AuraPalette
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlinx.coroutines.cancel
import androidx.core.content.ContextCompat
import com.aura.mvp.BuildConfig
import com.aura.mvp.R
import com.aura.mvp.engine.AuraContainer
import com.aura.mvp.modes.normal.NormalMode
import com.aura.mvp.modes.normal.NormalSurface
import com.aura.mvp.ui.overlay.ComposeOverlayHost
import com.aura.mvp.system.voice.VoiceInputManager
import com.aura.mvp.system.voice.VoiceOutputManager
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import com.aura.mvp.engine.contracts.EngineState
import com.aura.mvp.engine.contracts.LocalModelStatus
import com.aura.mvp.engine.contracts.ModelPreference
import com.aura.mvp.engine.local.LocalModels
import com.aura.mvp.engine.replies.ReplyCoordinator
import com.aura.mvp.engine.replies.replyCloudFirst
import com.aura.mvp.engine.replies.ReplyDialogs
import com.aura.mvp.engine.replies.VoiceResult
import com.aura.mvp.engine.contracts.OverlayHost
import android.speech.SpeechRecognizer
import com.aura.mvp.engine.replies.ReplyCoordinatorTexts
import com.aura.mvp.engine.contracts.ResultBanner
import com.aura.mvp.system.notifications.ChatNotifications
import com.aura.mvp.system.accessibility.AuraAccessibilityService
import com.aura.mvp.modes.simple.SimpleMode
import com.aura.mvp.modes.simple.SimplePresentation
import com.aura.mvp.modes.simple.SimpleSurface

/**
 * ¿Conviene cargar el modelo local al abrir la hoja? Solo si la petición probablemente lo necesitará
 * (sin internet o con «solo en el teléfono») y el modelo ya está en disco. Con internet y
 * `LOCAL_AND_CLOUD` no se consulta el estado (así no se crea el gestor del modelo).
 */
internal fun shouldPreloadLocalModel(
    online: Boolean,
    preference: ModelPreference,
    status: () -> LocalModelStatus,
): Boolean {
    if (online && preference != ModelPreference.LOCAL_ONLY) return false
    return status().let { it == LocalModelStatus.Downloaded || it == LocalModelStatus.Verifying }
}

/** ¿Hay una petición en curso que podría estar usando el modelo? Entonces no se libera. */
internal fun isEngineBusy(state: EngineState): Boolean =
    state is EngineState.Thinking || state is EngineState.Acting || state is EngineState.NeedsConfirmation

/**
 * Tiempo sin uso tras el cual se libera el modelo local (~1.7 GB). Recargarlo cuesta ~14 s, así que
 * no se suelta tras cada petición: solo si la persona deja de usar AURA un rato.
 */
internal const val REPLY_VOICE_NO_SPEECH_MS = 10_000L

internal const val MODEL_IDLE_RELEASE_MS = 5 * 60 * 1000L
private const val NO_CONFIRMATION = -1

/** El gestor está cargando: liberar entonces provocaría una doble carga. */
internal fun isModelLoading(status: LocalModelStatus?): Boolean = status == LocalModelStatus.Loading

/** Libera solo si el motor no trabaja y el gestor no está cargando. */
internal fun canReleaseModel(engine: EngineState, status: LocalModelStatus?): Boolean =
    !isEngineBusy(engine) && !isModelLoading(status)

/**
 * Temporizador de liberación por inactividad. [schedule] reinicia la cuenta; tras [delayMs] llama a
 * [release] si [canRelease]; si no (motor ocupado o modelo cargando) reprograma. [cancel] la detiene.
 */
internal class IdleReleaseTimer(
    private val scope: CoroutineScope,
    private val delayMs: Long,
    private val canRelease: () -> Boolean,
    private val release: () -> Unit,
) {
    private var job: kotlinx.coroutines.Job? = null

    fun schedule() {
        job?.cancel()
        job = scope.launch {
            while (true) {
                kotlinx.coroutines.delay(delayMs)
                if (canRelease()) { release(); break }
            }
        }
    }

    fun cancel() { job?.cancel(); job = null }
}

/** ¿Este nivel de `onTrimMemory` pide liberar el modelo? */
internal fun shouldReleaseOnTrim(level: Int, sheetVisible: Boolean): Boolean =
    when {
        level < ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> false
        // UI_HIDDEN (20) solo indica que la app salió de pantalla: con la hoja abierta no se libera.
        level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> !sheetVisible
        else -> true // RUNNING_LOW/CRITICAL y los niveles de fondo (BACKGROUND, MODERATE, COMPLETE)
    }

/**
 * Gestiona todos los overlays flotantes de AURA según el diseño de 5 Frames:
 *
 * Frame 1: FAB flotante "Conserje" arrastrable como burbuja de Messenger sobre cualquier app.
 * Frame 2: BottomSheet superpuesto (sin abrir MainActivity) con reconocimiento de voz y modo texto.
 * Frame 3: Confirmación verde "✓ Entendido... Procesando...".
 * Frame 4: Bloqueo táctil con borde cian y banner superior con botón funcional (× Cancelar) vía [TouchLockManager].
 * Frame 5: Snackbar inferior verde "✓ ¡Listo!" durante 4 segundos.
 */
class ConserjeOverlayService(private val context: Context) : NormalSurface {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    // Una excepción no capturada en una corrutina del overlay no debe tumbar el proceso (sin contenido de mensajes).
    private val serviceScope = CoroutineScope(
        Dispatchers.Main + SupervisorJob() +
            CoroutineExceptionHandler { _, e -> Timber.e("ConserjeOverlayService: excepción en corrutina (%s)", e::class.simpleName) }
    )

    private val preferences = AssistantPreferences(context)
    // Colores tomados del mismo esquema que usa el tema Compose de la app.
    private val palette get() = AuraPalette.scheme(context)
    private val surfaceColor get() = palette.surface
    private val inkColor get() = palette.onSurface
    private val mutedColor get() = palette.onSurfaceVariant
    private val accentText get() = palette.primary
    private val fieldColor get() = palette.surfaceVariant
    private val primaryColor get() = palette.primary
    private val onPrimaryColor get() = palette.onPrimary
    private var reviewView: View? = null
    private var destroyed = false
    private val touchLock = TouchLockManager(context)
    private val voiceOutputManager by lazy { VoiceOutputManager(context) }
    private val composeHost = ComposeOverlayHost(context)

    // Modo Normal: envía eventos al motor compartido y dibuja según su estado (Views desde aquí, Compose en el host).
    private val normalMode = NormalMode(
        surface = this,
        scope = serviceScope,
        turbo = { preferences.turbo },
        messagingApp = { preferences.messagingApp },
        // Con el modo Simple abierto, el resultado lo dibuja su pantalla (no el aviso ni la burbuja).
        resultsShownElsewhere = { simpleModeInstance?.isActive == true },
    )

    // onTrimMemory: este objeto no es un Service, así que se registra como callback de la aplicación.
    private val trimCallbacks = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) = this@ConserjeOverlayService.onTrimMemory(level)
        override fun onConfigurationChanged(newConfig: Configuration) = Unit
        @Deprecated("Sin uso")
        override fun onLowMemory() = Unit
    }

    private val idleReleaseTimer = IdleReleaseTimer(
        scope = serviceScope,
        delayMs = MODEL_IDLE_RELEASE_MS,
        canRelease = { canReleaseModelNow() },
        release = { LocalModels.peek()?.release() },
    )

    // Fase 5: tarjeta de respuestas sugeridas. Vive mientras exista el overlay (start en init, stop en removeAll).
    private val replyDialogs = object : ReplyDialogs {
        override fun confirmSend(question: String, onDecision: (Boolean) -> Unit) {
            val mine = ++confirmationToken
            replyConfirmationToken = mine
            composeHost.showConfirmation(question, ReplyCoordinatorTexts.SEND, AuraTexts.CANCEL) {
                if (replyConfirmationToken == mine) replyConfirmationToken = NO_CONFIRMATION
                onDecision(it)
            }
        }

        // Solo se oculta si la confirmación de respuestas sigue siendo la última mostrada:
        // la del motor (u otra posterior) reemplaza la ventana y no debe quitarse.
        override fun hideConfirmation() {
            if (replyConfirmationToken == confirmationToken) composeHost.hideConfirmation()
            replyConfirmationToken = NO_CONFIRMATION
        }

        override fun showResult(banner: ResultBanner) {
            // El autocierre del banner del modo Normal no debe ocultar este aviso.
            normalMode.cancelBannerTimer()
            showAutoClosingBanner(banner) { composeHost.hideBanner() }
            speakIfEnabled(banner.text)
        }

        override suspend fun listen(): VoiceResult = listenOnce()
    }
    /** Cuenta cada confirmación mostrada (de respuestas o del motor); [replyConfirmationToken] es la de respuestas vigente. */
    private var confirmationToken = 0
    private var replyConfirmationToken = NO_CONFIRMATION
    private var replyBannerHide: Runnable? = null

    private fun cancelReplyBannerHide() {
        replyBannerHide?.let { mainHandler.removeCallbacks(it) }
        replyBannerHide = null
    }

    private fun showAutoClosingBanner(banner: ResultBanner, onTap: () -> Unit) {
        cancelReplyBannerHide()
        composeHost.showBanner(banner, onTap)
        replyBannerHide = Runnable { composeHost.hideBanner() }.also {
            mainHandler.postDelayed(it, banner.autoDismissMs)
        }
    }

    /** Cualquier otro banner (modo Normal) cancela el autocierre pendiente del banner de respuestas. */
    private val guardedHost: OverlayHost = object : OverlayHost by composeHost {
        override fun showBanner(banner: ResultBanner, onTap: () -> Unit) {
            cancelReplyBannerHide()
            composeHost.showBanner(banner, onTap)
        }

        override fun showConfirmation(question: String, onDecision: (Boolean) -> Unit) {
            confirmationToken++
            composeHost.showConfirmation(question, onDecision)
        }

        override fun showConfirmation(question: String, confirmLabel: String, cancelLabel: String, onDecision: (Boolean) -> Unit) {
            confirmationToken++
            composeHost.showConfirmation(question, confirmLabel, cancelLabel, onDecision)
        }
    }

    private val replyCoordinator by lazy {
        ReplyCoordinator(
            source = ChatNotifications,
            suggester = AuraContainer.replySuggester,
            sender = AuraContainer.replySender,
            card = composeHost,
            dialogs = replyDialogs,
            scope = serviceScope,
            enabled = { preferences.suggestReplies },
            suspended = { AuraAccessibilityService.isSuspended || isSheetVisible },
            foregroundPackage = { AuraAccessibilityService.currentForegroundPackage() },
            engineBusy = { isEngineBusy(AuraContainer.engine.state.value) },
            turbo = { preferences.turbo },
            onChatAccepted = { preloadLocalModelForReplies() },
            onSuggestionFinished = { if (!destroyed) idleReleaseTimer.schedule() }
        )
    }

    // Fase 4: modo Simple. Se crea al primer uso (botón «Ver esta pantalla más simple» de la hoja).
    private var simpleModeInstance: SimpleMode? = null

    private val simpleSurface = object : SimpleSurface {
        override fun speak(text: String) = voiceOutputManager.speak(text)
        override fun speakIfEnabled(text: String) = this@ConserjeOverlayService.speakIfEnabled(text)
        override fun stopSpeaking() = voiceOutputManager.stop()
        override suspend fun listen(): VoiceResult = listenOnce()
        override fun onSimpleExited() { if (!destroyed) showFab() }
        override fun helpName(): String? = preferences.familyContact?.first
        override fun callHelp() = callFamily()
    }

    /** Tarjeta roja del modo Simple: llama directo si hay permiso de llamadas; si no, abre el marcador con el número. */
    private fun callFamily() {
        val phone = preferences.familyContact?.second ?: return
        val uri = Uri.fromParts("tel", phone, null)
        val canCall = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val dial = Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(if (canCall) Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else dial)
        } catch (e: Exception) {
            Timber.w("ConserjeOverlayService: no se pudo llamar (%s)", e::class.simpleName)
            if (canCall) try { context.startActivity(dial) } catch (e2: Exception) {
                Timber.w("ConserjeOverlayService: no se pudo abrir el marcador (%s)", e2::class.simpleName)
            }
        }
    }

    private fun simpleMode(): SimpleMode = simpleModeInstance ?: SimpleMode(
        surface = simpleSurface,
        screenHost = composeHost,
        scope = serviceScope,
        readScreen = { AuraAccessibilityService.instance?.captureScreenState() },
        stabilizer = AuraContainer.screenStabilizer,
        simplifier = AuraContainer.screenSimplifier,
        validator = AuraContainer.simpleScreenValidator,
        cache = AuraContainer.simpleScreenCache,
        signer = AuraContainer.screenSigner,
        resultReader = AuraContainer.taskResultReader,
        level = { preferences.simplifyLevel },
        turbo = { preferences.turbo },
        messagingApp = { preferences.messagingApp },
        blockedReason = {
            SimplePresentation.blockedReason(
                serviceConnected = AuraAccessibilityService.instance != null,
                preference = preferences.modelPreference,
                online = AuraContainer.networkMonitor.isOnline()
            )
        },
        appLabel = ::appLabelOf,
        // Banco, IMSS, SAT: AURA está pausada y el modo Simple solo lee (nunca toca).
        readOnly = { AuraAccessibilityService.isSuspended }
    ).also {
        it.attach(AuraContainer.engine, guardedHost)
        simpleModeInstance = it
    }

    private fun appLabelOf(packageName: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    } catch (e: Exception) {
        packageName
    }

    /** Entra al modo Simple con la pantalla de la app de abajo. */
    fun startSimpleMode() {
        if (destroyed) return
        runOnMain {
            try {
                replyCoordinator.abort()
                hideBottomSheet(restoreFab = false)
                hideFab()
                simpleMode().start()
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: no se pudo abrir el modo Simple")
                showFab()
            }
        }
    }

    init {
        context.applicationContext.registerComponentCallbacks(trimCallbacks)
        try {
            replyCoordinator.start()
        } catch (e: Exception) {
            Timber.e(e, "ConserjeOverlayService: no se pudo iniciar las respuestas sugeridas")
        }
        // Construir el motor crea el gateway del modelo y compañía: un fallo ahí no debe tumbar el servicio.
        try {
            normalMode.attach(AuraContainer.engine, guardedHost)
            // El modelo se libera tras MODEL_IDLE_RELEASE_MS sin uso (no tras cada petición).
            serviceScope.launch {
                AuraContainer.engine.state.collect { state ->
                    // Petición en curso o hoja abierta: se usa; si no, arranca la cuenta de inactividad.
                    // Antes de que el motor muestre su propia confirmación se cierra la de respuestas.
                    if (isEngineBusy(state)) replyCoordinator.abort()
                    if (isEngineBusy(state) || isSheetVisible) idleReleaseTimer.cancel()
                    else idleReleaseTimer.schedule()
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "ConserjeOverlayService: no se pudo conectar el modo Normal")
        }
    }

    // ── Views activos ─────────────────────────────────────────────────────────

    private var fabView: View? = null
    private var bottomSheetView: View? = null
    private var micPulseAnimator: ValueAnimator? = null
    private var voiceInputManager: VoiceInputManager? = null
    private var pendingGoalConfirmationRunnable: Runnable? = null
    private var silenceAutoSendRunnable: Runnable? = null
    private val SILENCE_TIMEOUT_MS get() = preferences.silenceSeconds * 1000L
    // // 4.5 segundos sin hablar tras la última palabra -> auto-envío

    // Views internas del BottomSheet (para interactuar y mostrar aclaraciones sin cerrarlo)
    private var sheetTranscriptionBox: View? = null
    private var sheetTranscriptionText: TextView? = null
    private var sheetConfirmationCard: View? = null
    private var sheetMicButton: FrameLayout? = null
    private var sheetMicLabel: TextView? = null
    private var sheetWriteModeLink: View? = null
    private var sheetTransitionCallback: ((String) -> Unit)? = null
    private var currentClarificationQuestion: String? = null
    /** true mientras la hoja espera la respuesta a una aclaración del motor. */
    private var clarificationPending = false


    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    // ── Frame 1: FAB "Conserje" ───────────────────────────────────────────────

    /**
     * Muestra el FAB "Conserje" flotante arrastrable.
     */
    override fun showFab() {
        runOnMain {
            if (destroyed) return@runOnMain
            try {
                // Si ya existe, comprobamos que siga siendo válido en el WindowManager.
                // (isAttachedToWindow no sirve aquí: es falso justo después de addView.)
                val existing = fabView
                if (existing != null) {
                    val stillValid = try {
                        windowManager.updateViewLayout(existing, existing.layoutParams)
                        true
                    } catch (e: Exception) {
                        false
                    }
                    if (stillValid) return@runOnMain
                    Timber.w("ConserjeOverlayService: FAB obsoleto detectado, recreándolo")
                    fabView = null
                }

                val params = buildFabLayoutParams()
                val fab = buildDraggableFabView(params)
                windowManager.addView(fab, params)
                fabView = fab
                Timber.d("ConserjeOverlayService: FAB mostrado")
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: error al mostrar FAB")
                fabView = null
            }
        }
    }

    /**
     * Oculta el FAB "Conserje".
     */
    override fun hideFab() {
        runOnMain {
            try {
                fabView?.let {
                    try {
                        windowManager.removeView(it)
                    } catch (e: Exception) {
                        Timber.w("ConserjeOverlayService: FAB ya no estaba en el WindowManager (${e.message})")
                    }
                }
                fabView = null
                Timber.d("ConserjeOverlayService: FAB oculto")
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: error al ocultar FAB")
            }
        }
    }

    // ── Frame 2 & 3: BottomSheet Overlay ──────────────────────────────────────

    /**
     * Muestra el BottomSheet de Conserje directamente como WindowManager overlay.
     * NUNCA abre MainActivity ni cambia la app actual en pantalla.
     */
    fun showBottomSheet() {
        if (destroyed || bottomSheetView != null || reviewView != null || touchLock.isLocked) return
        runOnMain {
            replyCoordinator.abort()
            try {
                val sheet = buildBottomSheetOverlayView()
                val params = buildBottomSheetLayoutParams(focusable = false)
                windowManager.addView(sheet, params)
                bottomSheetView = sheet
                Timber.i("ConserjeOverlayService: BottomSheet overlay desplegado")
                idleReleaseTimer.cancel()
                preloadLocalModelIfNeeded()
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: error al mostrar BottomSheet overlay")
            }
        }
    }

    /**
     * Cierra y destruye el BottomSheet overlay.
     */
    override fun hideBottomSheet(restoreFab: Boolean) {
        runOnMain {
            try {
                silenceAutoSendRunnable?.let { mainHandler.removeCallbacks(it) }
                silenceAutoSendRunnable = null
                pendingGoalConfirmationRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingGoalConfirmationRunnable = null
                voiceOutputManager.stop()
                voiceInputManager?.stopListening()
                voiceInputManager = null
                micPulseAnimator?.cancel()
                micPulseAnimator = null

                bottomSheetView?.let {
                    try {
                        windowManager.removeView(it)
                    } catch (e: Exception) {
                        Timber.w("ConserjeOverlayService: sheet ya no estaba en el WindowManager (${e.message})")
                    }
                }
                bottomSheetView = null

                sheetTranscriptionBox = null
                sheetTranscriptionText = null
                sheetConfirmationCard = null
                sheetMicButton = null
                sheetMicLabel = null
                sheetWriteModeLink = null
                sheetTransitionCallback = null
                currentClarificationQuestion = null
                clarificationPending = false

                Timber.d("ConserjeOverlayService: BottomSheet overlay cerrado")
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: error al cerrar BottomSheet overlay")
            }
            // Invariante: si no hay sheet ni bloqueo táctil, la bolita siempre debe estar visible
            if (restoreFab) showFab()
        }
    }

    // ── Modelo local: precarga y liberación ───────────────────────────────────

    /**
     * Se llama al abrir la hoja: es el momento en que la persona empieza a pedir algo y la voz o el
     * texto tardan segundos, tiempo que se aprovecha para cargar el modelo (~14 s). No bloquea main.
     */
    private fun preloadLocalModelIfNeeded() {
        try {
            val container = AuraContainer
            val online = container.networkMonitor.isOnline()
            val preference = preferences.modelPreference
            if (!shouldPreloadLocalModel(online, preference) { container.localModelManager.status.value }) return
            serviceScope.launch(Dispatchers.Default) {
                try {
                    container.localModelManager.ensureLoaded()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "ConserjeOverlayService: no se pudo precargar el modelo local")
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "ConserjeOverlayService: error al decidir la precarga del modelo local")
        }
    }

    /** Fase 5: al llegar un chat con el ayudante descargado se carga ya (la carga tarda ~14 s). */
    private fun preloadLocalModelForReplies() {
        try {
            val manager = AuraContainer.localModelManager
            val status = manager.status.value
            if (status != LocalModelStatus.Downloaded && status != LocalModelStatus.Verifying) return
            // Ruta nube primero (internet + LOCAL_AND_CLOUD + modelo sin cargar): no se gasta memoria ni batería.
            if (replyCloudFirst(preferences.modelPreference, AuraContainer.networkMonitor.isOnline(), status)) return
            serviceScope.launch(Dispatchers.Default) {
                try {
                    manager.ensureLoaded()
                    mainHandler.post { if (!destroyed) idleReleaseTimer.schedule() }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w("ConserjeOverlayService: no se pudo precargar el modelo para respuestas (%s)", e::class.simpleName)
                }
            }
        } catch (e: Exception) {
            Timber.w("ConserjeOverlayService: error al decidir la precarga para respuestas (%s)", e::class.simpleName)
        }
    }

    /**
     * Escucha una frase con la entrada de voz existente. Termina al pasar el silencio configurado tras
     * la última palabra, o sin texto tras [REPLY_VOICE_NO_SPEECH_MS]. Cancelar la corrutina apaga el micrófono.
     */
    private suspend fun listenOnce(): VoiceResult = suspendCancellableCoroutine { cont ->
        val voice = VoiceInputManager(context)
        if (!voice.isAvailable()) {
            cont.resume(VoiceResult.MicUnavailable)
            return@suspendCancellableCoroutine
        }
        var latest = ""
        var done = false
        lateinit var finishRunnable: Runnable
        fun finish(result: VoiceResult) {
            if (done) return
            done = true
            mainHandler.removeCallbacks(finishRunnable)
            voice.stopListening()
            if (cont.isActive) cont.resume(result)
        }
        finishRunnable = Runnable {
            finish(if (latest.isBlank()) VoiceResult.NotUnderstood else VoiceResult.Heard(latest))
        }
        mainHandler.postDelayed(finishRunnable, REPLY_VOICE_NO_SPEECH_MS)
        voice.startListening(
            onTextUpdated = { text ->
                mainHandler.post {
                    if (done) return@post
                    latest = text.trim()
                    mainHandler.removeCallbacks(finishRunnable)
                    mainHandler.postDelayed(finishRunnable, SILENCE_TIMEOUT_MS)
                }
            },
            onError = { code ->
                Timber.w("ConserjeOverlayService: error de voz código $code (respuestas)")
                // Micrófono ocupado o sin permiso/audio: no es lo mismo que «no se entendió».
                val unavailable = code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ||
                    code == SpeechRecognizer.ERROR_AUDIO
                mainHandler.post {
                    finish(
                        when {
                            latest.isNotBlank() -> VoiceResult.Heard(latest)
                            unavailable -> VoiceResult.MicUnavailable
                            else -> VoiceResult.NotUnderstood
                        }
                    )
                }
            }
        )
        cont.invokeOnCancellation {
            mainHandler.post {
                done = true
                mainHandler.removeCallbacks(finishRunnable)
                voice.stopListening()
            }
        }
    }

    /**
     * Libera el modelo si no hay una petición en curso. `peek()`: si nunca se creó el gestor
     * (con internet y LOCAL_AND_CLOUD) no hay nada que liberar y no se crea.
     */
    private fun canReleaseModelNow(): Boolean =
        canReleaseModel(AuraContainer.engine.state.value, LocalModels.peek()?.status?.value) &&
            !replyCoordinator.isActive

    private fun releaseLocalModelIfIdle() {
        try {
            if (!canReleaseModelNow()) return
            LocalModels.peek()?.release()
        } catch (e: Exception) {
            Timber.w(e, "ConserjeOverlayService: error al liberar el modelo local")
        }
    }

    /** Presión de memoria del sistema: libera el modelo (~1.7 GB) si nadie lo está usando. */
    fun onTrimMemory(level: Int) {
        if (shouldReleaseOnTrim(level, isSheetVisible)) runOnMain { releaseLocalModelIfIdle() }
    }

    // ── Modo Normal: eventos hacia el motor ──────────────────────────────────

    // El aviso de resultado (Frame 5) y la confirmación de acción sensible los dibuja Compose
    // desde [composeHost]; la lógica de cuándo mostrarlos vive en [NormalMode].

    fun submitGoal(goal: String) {
        replyCoordinator.abort()
        normalMode.submit(goal)
    }

    /** Cierre de la hoja inferior: cancela cualquier preparación o tarea pendiente. */
    private fun closeSheetAndCancel() {
        normalMode.cancelFromSheet()
        // Si era la aclaración de una tarjeta del modo Simple, el motor ya no seguirá: vuelve a las tarjetas.
        simpleModeInstance?.onClarificationClosed()
        hideBottomSheet()
    }

    // ── Limpieza total ────────────────────────────────────────────────────────

    fun removeAll() {
        destroyed = true
        mainHandler.post {
            try { replyCoordinator.stop() } catch (e: Exception) { Timber.w("ConserjeOverlayService: error al detener las respuestas (%s)", e::class.simpleName) }
            cancelReplyBannerHide()
            try {
                simpleModeInstance?.detach()
                simpleModeInstance = null
                composeHost.hideSimpleScreen()
                normalMode.detach()
                composeHost.hideBanner()
                composeHost.hideConfirmation()
                voiceOutputManager.shutdown()
                hideFab()
                hideBottomSheet(restoreFab = false)
                touchLock.unlockTouches()
                removeReview()
            } finally {
                // Pase lo que pase arriba: se cierra el temporizador, el callback y el modelo.
                idleReleaseTimer.cancel()
                try { context.applicationContext.unregisterComponentCallbacks(trimCallbacks) } catch (e: Exception) { Timber.w(e, "ConserjeOverlayService: error al quitar el callback de memoria") }
                // Se destruye el overlay: el modelo se suelta siempre (el motor ya se cancela al desconectar).
                try { LocalModels.peek()?.release() } catch (e: Exception) { Timber.w(e, "ConserjeOverlayService: error al liberar el modelo") }
                serviceScope.cancel()
            }
        }
    }

    // ── NormalSurface: lo que NormalMode usa de las Views ─────────────────────

    override fun lockTouches(message: String, onCancel: () -> Unit) {
        touchLock.lockTouches(statusMessage = message, onCancel = onCancel)
    }

    override fun updateLockMessage(message: String) = touchLock.updateStatusText(message)

    override fun unlockTouches() { touchLock.unlockTouches() }

    override val isSheetVisible: Boolean get() = bottomSheetView != null

    override fun showClarification(question: String) {
        clarificationPending = true
        if (bottomSheetView == null) showBottomSheet()
        showClarificationInSheet(question)
    }

    override fun showNoticeInSheet(text: String) = showClarificationInSheet(text)

    override fun speakIfEnabled(text: String) {
        if (preferences.spokenResults) voiceOutputManager.speak(text)
    }

    override fun stopSpeaking() = voiceOutputManager.stop()

    private fun removeReview() {
        if (reviewView != null) voiceOutputManager.stop()
        reviewView?.let { view -> runCatching { windowManager.removeView(view) } }
        reviewView = null
    }

    /** Editing a failed request and choosing an app remain separate from final confirmation. */
    override suspend fun awaitReview(title: String, body: String, editable: String?): String? =
        suspendCancellableCoroutine { continuation ->
            removeReview()
            val root = FrameLayout(context).apply {
                setBackgroundColor(AuraPalette.SCRIM)
                isClickable = true
            }
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dpToPx(20), dpToPx(16), dpToPx(20), dpToPx(24))
                background = GradientDrawable().apply {
                    setColor(surfaceColor)
                    cornerRadius = dpToPx(24).toFloat()
                }
                isClickable = true
            }
            fun label(textValue: String, size: Float) = TextView(context).apply {
                text = textValue
                textSize = size
                setTextColor(inkColor)
                setPadding(0, dpToPx(8), 0, dpToPx(12))
            }
            card.addView(label(title, 24f).apply { isAccessibilityHeading = true })
            card.addView(label(body, 20f))
            val input = editable?.let {
                EditText(context).apply {
                    setText(it)
                    textSize = 20f
                    minLines = 2
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    setTextColor(inkColor)
                    contentDescription = title
                    card.addView(this, LinearLayout.LayoutParams(-1, -2))
                }
            }
            fun finish(value: String?) {
                if (!continuation.isActive) return
                voiceOutputManager.stop()
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                    ?.hideSoftInputFromWindow(root.windowToken, 0)
                removeReview()
                continuation.resume(value)
            }
            fun action(textValue: String, primary: Boolean, click: () -> Unit) {
                card.addView(Button(context).apply {
                    text = textValue
                    textSize = 20f
                    setAllCaps(false)
                    setMinHeight(dpToPx(68))
                    // Misma regla que la confirmación final: avanzar en verde, cancelar en rojo.
                    setTextColor(AuraPalette.ON_SEMANTIC)
                    backgroundTintList = android.content.res.ColorStateList.valueOf(
                        if (primary) AuraPalette.CONFIRM else AuraPalette.CANCEL)
                    setOnClickListener { click() }
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpToPx(8) })
            }
            action(if (editable == null) AuraTexts.CONFIRM else AuraTexts.CONTINUE, true) {
                val value = input?.text?.toString()?.trim()
                if (input != null && value.isNullOrBlank()) input.error = "Escribe tu petición"
                else finish(value ?: "confirmado")
            }
            action(AuraTexts.CANCEL, false) { finish(null) }
            val scroll = ScrollView(context).apply { addView(card) }
            root.addView(scroll, FrameLayout.LayoutParams(-1, -2).apply { gravity = Gravity.BOTTOM })
            root.setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                        insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                }
                insets
            }
            // A non-editable review must not steal focus from the app being reviewed.
            try {
                windowManager.addView(root, buildBottomSheetLayoutParams(focusable = editable != null))
                reviewView = root
                root.requestApplyInsets()
                root.announceForAccessibility(title)
                if (preferences.spokenResults) voiceOutputManager.speak("$title. $body" + (editable?.let { ". $it" } ?: ""))
            } catch (error: Exception) {
                continuation.resume(null)
            }
            continuation.invokeOnCancellation { mainHandler.post { if (reviewView === root) removeReview() } }
        }

    /**
     * Muestra la pregunta de aclaración de AURA directamente en el BottomSheet,
     * reactiva el micrófono y permite al usuario responder de inmediato sin salir del sheet.
     */
    private fun showClarificationInSheet(question: String) {
        val tBox = sheetTranscriptionBox
        val tText = sheetTranscriptionText
        val cCard = sheetConfirmationCard
        val mBtn = sheetMicButton
        val mLabel = sheetMicLabel
        val wLink = sheetWriteModeLink
        val onGoalReady = sheetTransitionCallback

        if (bottomSheetView != null && tBox != null && tText != null && mBtn != null && mLabel != null && onGoalReady != null) {
            currentClarificationQuestion = question

            // Oculta la tarjeta verde de confirmación
            cCard?.visibility = View.GONE

            // Muestra la caja de transcripción con la pregunta del asistente
            tBox.visibility = View.VISIBLE
            tText.text = question
            tText.setTextColor(accentText) // Azul distintivo para la pregunta de AURA

            // Restaura el botón del micrófono a azul y en estado de escucha
            mBtn.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(primaryColor)
            }
            (mBtn.getChildAt(0) as? ImageView)?.apply {
                setImageResource(R.drawable.ic_mic)
                setColorFilter(onPrimaryColor)
            }
            // Estado inicial: AURA está hablando por altavoz
            mLabel.text = AuraTexts.SPEAKING
            mLabel.setTextColor(accentText)
            wLink?.visibility = View.VISIBLE

            // Reinicia animación de pulso
            micPulseAnimator?.cancel()
            micPulseAnimator = ValueAnimator.ofFloat(1.0f, 1.08f).apply {
                duration = 800
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { anim ->
                    val scale = anim.animatedValue as Float
                    mBtn.scaleX = scale
                    mBtn.scaleY = scale
                }
                start()
            }

            // DETIENE escucha previa para evitar que el micrófono capture la bocina (anti-eco)
            voiceInputManager?.stopListening()

            // Reproduce la pregunta en voz alta. Al terminar (onDone), enciende el micrófono
            voiceOutputManager.speak(
                text = question,
                onStart = {
                    if (bottomSheetView != null && currentClarificationQuestion == question) {
                        mLabel.text = AuraTexts.SPEAKING
                    }
                },
                onDone = {
                    // Si el BottomSheet sigue visible y la pregunta sigue vigente, enciende la escucha
                    if (bottomSheetView != null && currentClarificationQuestion == question) {
                        mLabel.text = AuraTexts.LISTENING
                        startListeningInternal(tText, onGoalReady)
                    }
                }
            )
        } else {
            // Si por alguna razón el BottomSheet ya no estaba visible, muestra banner y habla
            showFab()
            normalMode.showErrorBanner(question)
        }
    }

    // ── Construcción de la Vista del BottomSheet ───────────────────────────────

    private fun buildBottomSheetOverlayView(): View {
        val root = FrameLayout(context).apply {
            // Fondo semitransparente oscuro
            setBackgroundColor(AuraPalette.SCRIM)
            isClickable = true
            setOnClickListener {
                closeSheetAndCancel()
            }
        }

        // Tarjeta blanca inferior con esquinas superiores redondeadas
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                setColor(surfaceColor)
                cornerRadii = floatArrayOf(
                    dpToPx(24).toFloat(), dpToPx(24).toFloat(), // Top left
                    dpToPx(24).toFloat(), dpToPx(24).toFloat(), // Top right
                    0f, 0f, 0f, 0f                              // Bottom
                )
            }
            setPadding(dpToPx(20), dpToPx(16), dpToPx(20), dpToPx(32))
            isClickable = true // Evita que toques en la tarjeta cierren el fondo
        }

        // 1. Manija superior (handle)
        val handle = View(context).apply {
            background = GradientDrawable().apply {
                setColor(palette.outline)
                cornerRadius = dpToPx(3).toFloat()
            }
        }
        val handleParams = LinearLayout.LayoutParams(dpToPx(36), dpToPx(5)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dpToPx(12)
        }
        card.addView(handle, handleParams)

        // 2. Header: "¿En qué te ayudo hoy?" + "× Cerrar"
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleText = TextView(context).apply {
            text = "¿En qué te ayudo hoy?"
            setTextColor(inkColor)
            textSize = 22f
            paint.isFakeBoldText = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = TextView(context).apply {
            setMinHeight(dpToPx(64))
            gravity = Gravity.CENTER
            contentDescription = "Cerrar AURA"
            text = "× Cerrar"
            setTextColor(mutedColor)
            textSize = 20f
            setPadding(dpToPx(8), dpToPx(4), dpToPx(4), dpToPx(4))
            isClickable = true
            setOnClickListener {
                closeSheetAndCancel()
            }
        }
        headerRow.addView(titleText)
        headerRow.addView(closeBtn)
        card.addView(headerRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // 3. Contenedor de Transcripción (Frame 2)
        val transcriptionBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(fieldColor)
                cornerRadius = dpToPx(12).toFloat()
            }
            setPadding(dpToPx(14), dpToPx(12), dpToPx(14), dpToPx(12))
            visibility = View.VISIBLE
        }
        val transcriptionText = TextView(context).apply {
            text = AuraTexts.LISTENING
            setTextColor(mutedColor)
            textSize = 20f
        }
        transcriptionBox.addView(transcriptionText)

        val transcriptionParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dpToPx(16)
            bottomMargin = dpToPx(16)
        }
        card.addView(transcriptionBox, transcriptionParams)

        // 4. Contenedor de Confirmación (Frame 3 - inicialmente oculto)
        val confirmationCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(AuraPalette.SUCCESS)
                cornerRadius = dpToPx(14).toFloat()
            }
            setPadding(dpToPx(16), dpToPx(14), dpToPx(16), dpToPx(14))
            visibility = View.GONE
        }
        val checkIcon = TextView(context).apply {
            text = "✓"
            setTextColor(AuraPalette.ON_SEMANTIC)
            textSize = 20f
            paint.isFakeBoldText = true
            setPadding(0, 0, dpToPx(10), 0)
        }
        val confirmationText = TextView(context).apply {
            setTextColor(AuraPalette.ON_SEMANTIC)
            textSize = 20f
            paint.isFakeBoldText = true
        }
        confirmationCard.addView(checkIcon)
        confirmationCard.addView(confirmationText)

        val confirmParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dpToPx(16)
            bottomMargin = dpToPx(16)
        }
        card.addView(confirmationCard, confirmParams)

        // 5. Botón circular del micrófono (90dp) con animación de pulso
        val micContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.VISIBLE
        }
        val micButton = FrameLayout(context).apply {
            contentDescription = "Enviar lo que dije"
            val size = dpToPx(90)
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(primaryColor)
            }
            val micIcon = ImageView(context).apply {
                setImageResource(R.drawable.ic_mic)
                setColorFilter(onPrimaryColor)
                scaleType = ImageView.ScaleType.FIT_CENTER
                val pad = dpToPx(24)
                setPadding(pad, pad, pad, pad)
            }
            addView(micIcon, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        val micLabel = TextView(context).apply {
            text = AuraTexts.LISTENING
            setTextColor(accentText)
            textSize = 20f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setPadding(0, dpToPx(10), 0, 0)
        }
        micContainer.addView(micButton)
        micContainer.addView(micLabel)
        card.addView(micContainer)

        // Animación de pulso
        micPulseAnimator = ValueAnimator.ofFloat(1.0f, 1.08f).apply {
            duration = 800
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { anim ->
                val scale = anim.animatedValue as Float
                micButton.scaleX = scale
                micButton.scaleY = scale
            }
            start()
        }

        // 6. Botón de enlace "[ Escribir ]"
        val writeModeLink = TextView(context).apply {
            setMinHeight(dpToPx(64))
            text = "Prefiero escribir"
            setTextColor(accentText)
            textSize = 20f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setPadding(dpToPx(12), dpToPx(16), dpToPx(12), dpToPx(8))
            isClickable = true
        }
        card.addView(writeModeLink)

        // 7. Contenedor de Modo Escritura (inicialmente oculto)
        val typingContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
        }
        val inputEditText = EditText(context).apply {
            hint = "Escribe tu petición aquí…"
            setHintTextColor(mutedColor)
            setTextColor(inkColor)
            textSize = 20f
            minLines = 2
            maxLines = 4
            background = GradientDrawable().apply {
                setColor(fieldColor)
                setStroke(dpToPx(1), palette.outline)
                cornerRadius = dpToPx(12).toFloat()
            }
            setPadding(dpToPx(14), dpToPx(12), dpToPx(14), dpToPx(12))
        }
        val sendButton = Button(context).apply {
            text = "Enviar petición"
            setMinHeight(dpToPx(68))
            setTextColor(onPrimaryColor)
            textSize = 20f
            paint.isFakeBoldText = true
            background = GradientDrawable().apply {
                setColor(primaryColor)
                cornerRadius = dpToPx(14).toFloat()
            }
        }
        val voiceModeLink = TextView(context).apply {
            setMinHeight(dpToPx(64))
            text = "Usar micrófono"
            setTextColor(accentText)
            textSize = 20f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setPadding(dpToPx(12), dpToPx(12), dpToPx(12), dpToPx(8))
            isClickable = true
        }

        typingContainer.addView(inputEditText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val sendParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dpToPx(12)
        }
        typingContainer.addView(sendButton, sendParams)
        typingContainer.addView(voiceModeLink)
        card.addView(typingContainer)

        // 8. Fase 4: ver la app de abajo con tarjetas grandes (modo Simple).
        val simpleLink = TextView(context).apply {
            setMinHeight(dpToPx(64))
            text = "Ver esta pantalla más simple"
            setTextColor(accentText)
            textSize = 20f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setPadding(dpToPx(12), dpToPx(12), dpToPx(12), dpToPx(8))
            isClickable = true
            setOnClickListener { startSimpleMode() }
        }
        card.addView(simpleLink)

        // ── Lógica de interacción y transición entre frames ──────────────────

        fun transitionToConfirmation(goalText: String) {
            if (confirmationCard.visibility == View.VISIBLE || goalText.isBlank()) return
            silenceAutoSendRunnable?.let { mainHandler.removeCallbacks(it) }
            silenceAutoSendRunnable = null
            voiceInputManager?.stopListening()
            micPulseAnimator?.cancel()

            // Oculta componentes de entrada
            transcriptionBox.visibility = View.GONE
            typingContainer.visibility = View.GONE
            writeModeLink.visibility = View.GONE

            // Muestra confirmación (Frame 3)
            confirmationText.text = "Entendido.\n$goalText…"
            confirmationCard.visibility = View.VISIBLE

            // Cambia el mic a estado Procesando (gris)
            micButton.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(AuraPalette.PROCESSING)
            }
            (micButton.getChildAt(0) as ImageView).apply {
                setImageResource(R.drawable.ic_hourglass)
                setColorFilter(AuraPalette.ON_SEMANTIC)
            }
            micLabel.text = AuraTexts.PROCESSING
            micLabel.setTextColor(mutedColor)

            // Si la hoja estaba esperando una aclaración, la respuesta viaja como Answer (el motor la combina).
            val isAnswer = clarificationPending
            clarificationPending = false

            // Después de 600ms de mostrar la confirmación, arranca el agente manteniendo el BottomSheet visible
            pendingGoalConfirmationRunnable?.let { mainHandler.removeCallbacks(it) }
            val startTask = Runnable {
                pendingGoalConfirmationRunnable = null
                if (bottomSheetView != null) {
                    if (isAnswer) normalMode.answer(goalText) else normalMode.submit(goalText)
                }
            }
            pendingGoalConfirmationRunnable = startTask
            mainHandler.postDelayed(startTask, 600L)
        }

        // Tap en el micrófono mientras escucha (enviar de inmediato sin esperar el silencio o interrumpir a AURA)
        micButton.setOnClickListener {
            if (voiceOutputManager.isSpeaking) {
                // Interrupción inmediata: usuario quiere hablar sin esperar a que AURA termine
                voiceOutputManager.stop()
                micLabel.text = AuraTexts.LISTENING
                startListeningInternal(transcriptionText, ::transitionToConfirmation)
                return@setOnClickListener
            }

            silenceAutoSendRunnable?.let {
                mainHandler.removeCallbacks(it)
                silenceAutoSendRunnable = null
            }
            pendingGoalConfirmationRunnable?.let {
                mainHandler.removeCallbacks(it)
                pendingGoalConfirmationRunnable = null
            }
            val currentText = transcriptionText.text.toString().trim()
            if (currentText.isNotBlank() &&
                currentText != AuraTexts.LISTENING &&
                currentText != AuraTexts.MIC_UNAVAILABLE &&
                currentText != currentClarificationQuestion) {
                voiceInputManager?.stopListening()
                transitionToConfirmation(currentText)
            }
        }

        // Cambiar a modo escritura
        writeModeLink.setOnClickListener {
            voiceOutputManager.stop()
            silenceAutoSendRunnable?.let {
                mainHandler.removeCallbacks(it)
                silenceAutoSendRunnable = null
            }
            pendingGoalConfirmationRunnable?.let {
                mainHandler.removeCallbacks(it)
                pendingGoalConfirmationRunnable = null
            }
            voiceInputManager?.stopListening()
            micPulseAnimator?.cancel()

            transcriptionBox.visibility = View.GONE
            micContainer.visibility = View.GONE
            writeModeLink.visibility = View.GONE
            typingContainer.visibility = View.VISIBLE

            // Actualiza LayoutParams para permitir foco del teclado
            updateBottomSheetFocusable(true)
            inputEditText.requestFocus()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(inputEditText, InputMethodManager.SHOW_IMPLICIT)
        }

        // Cambiar a modo micrófono
        voiceModeLink.setOnClickListener {
            voiceOutputManager.stop()
            updateBottomSheetFocusable(false)
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(inputEditText.windowToken, 0)

            typingContainer.visibility = View.GONE
            transcriptionBox.visibility = View.VISIBLE
            micContainer.visibility = View.VISIBLE
            writeModeLink.visibility = View.VISIBLE

            (micButton.getChildAt(0) as ImageView).apply {
                setImageResource(R.drawable.ic_mic)
                setColorFilter(onPrimaryColor)
            }
            micButton.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(primaryColor)
            }
            micLabel.text = AuraTexts.LISTENING
            micLabel.setTextColor(accentText)

            micPulseAnimator?.start()

            startListeningInternal(transcriptionText, ::transitionToConfirmation)
        }

        // Botón Enviar en modo escritura
        sendButton.setOnClickListener {
            voiceOutputManager.stop()
            val text = inputEditText.text.toString().trim()
            if (text.isNotBlank()) {
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.hideSoftInputFromWindow(inputEditText.windowToken, 0)
                transitionToConfirmation(text)
            }
        }

        // Posiciona la tarjeta en la parte inferior
        val cardParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM
        }
        val scrollContainer = ScrollView(context).apply {
            isFillViewport = false
            clipToPadding = false
            addView(card)
        }
        root.addView(scrollContainer, cardParams)

        // Las ventanas TYPE_APPLICATION_OVERLAY no se redimensionan con adjustResize:
        // subimos la tarjeta manualmente con el alto del teclado para que el campo no quede tapado.
        root.setOnApplyWindowInsetsListener { v, insets ->
            val imeBottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.ime()).bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom
            }
            v.setPadding(0, 0, 0, imeBottom)
            insets
        }
        root.requestApplyInsets()

        // Registra las referencias para actualizaciones dinámicas de aclaraciones
        sheetTranscriptionBox = transcriptionBox
        sheetTranscriptionText = transcriptionText
        sheetConfirmationCard = confirmationCard
        sheetMicButton = micButton
        sheetMicLabel = micLabel
        sheetWriteModeLink = writeModeLink
        sheetTransitionCallback = ::transitionToConfirmation

        // Inicia escucha de voz si hay permiso
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startListeningInternal(transcriptionText, ::transitionToConfirmation)
        } else {
            // Si no tiene permiso de audio, entra directo a modo texto
            writeModeLink.performClick()
        }

        return root
    }

    private fun startListeningInternal(
        transcriptionText: TextView,
        onGoalReady: (String) -> Unit
    ) {
        // Evita reconocedores zombi: detiene el manager anterior y cancela cualquier auto-envío pendiente
        voiceInputManager?.stopListening()
        silenceAutoSendRunnable?.let { mainHandler.removeCallbacks(it) }
        silenceAutoSendRunnable = null

        val voiceManager = VoiceInputManager(context)
        this.voiceInputManager = voiceManager

        if (!voiceManager.isAvailable()) {
            transcriptionText.text = AuraTexts.MIC_UNAVAILABLE
            sheetWriteModeLink?.performClick()
            return
        }

        voiceManager.startListening(
            onTextUpdated = { fullText ->
                mainHandler.post {
                    // Ignora texto de un manager que ya fue reemplazado o detenido
                    if (voiceInputManager !== voiceManager) return@post
                    val trimmed = fullText.trim()
                    if (trimmed.isNotBlank()) {
                        currentClarificationQuestion = null // El usuario ya comenzó a hablar
                        transcriptionText.text = trimmed
                        transcriptionText.setTextColor(inkColor)

                        // Reiniciar el temporizador de 4.5 segundos de silencio continuo tras la última palabra
                        silenceAutoSendRunnable?.let { mainHandler.removeCallbacks(it) }
                        silenceAutoSendRunnable = Runnable {
                            val currentText = transcriptionText.text.toString().trim()
                            if (currentText.isNotBlank() &&
                                currentText != AuraTexts.LISTENING &&
                                currentText != AuraTexts.MIC_UNAVAILABLE &&
                                currentText != currentClarificationQuestion) {
                                Timber.i("ConserjeOverlayService: 4.5s de silencio detectados tras '$currentText', auto-enviando...")
                                voiceInputManager?.stopListening()
                                onGoalReady(currentText)
                            }
                        }
                        mainHandler.postDelayed(silenceAutoSendRunnable!!, SILENCE_TIMEOUT_MS)
                    }
                }
            },
            onError = { code ->
                Timber.w("ConserjeOverlayService: error de voz código $code")
                sheetWriteModeLink?.performClick()
            }
        )
    }

    private fun updateBottomSheetFocusable(focusable: Boolean) {
        val sheet = bottomSheetView ?: return
        try {
            val params = buildBottomSheetLayoutParams(focusable = focusable)
            windowManager.updateViewLayout(sheet, params)
        } catch (e: Exception) {
            Timber.e(e, "ConserjeOverlayService: error al actualizar focus del BottomSheet")
        }
    }

    private fun buildBottomSheetLayoutParams(focusable: Boolean): WindowManager.LayoutParams {
        val flags = if (focusable) {
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }

        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
    }

    // ── Construcción de la Vista del FAB (Draggable) ───────────────────────────

    private fun buildDraggableFabView(params: WindowManager.LayoutParams): View {
        val size = dpToPx(80)
        val touchSlop = dpToPx(10)

        val container = object : FrameLayout(context) {
            override fun performClick(): Boolean = super.performClick()
        }.apply {
            contentDescription = "Abrir AURA"
            setOnClickListener { showBottomSheet() }
        }

        val circle = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(primaryColor)
                setStroke(dpToPx(2), AuraPalette.withAlpha(onPrimaryColor, 80))
            }
        }

        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_mic)
            setColorFilter(onPrimaryColor)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val iconSize = dpToPx(34)
            layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply {
                bottomMargin = dpToPx(2)
            }
        }

        val label = TextView(context).apply {
            text = "AURA"
            setTextColor(onPrimaryColor)
            textSize = 20f
            gravity = Gravity.CENTER
            paint.isFakeBoldText = true
        }

        val inner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(icon, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        container.addView(circle, FrameLayout.LayoutParams(size, size))
        container.addView(inner, FrameLayout.LayoutParams(size, size + dpToPx(14)))

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false

        container.setOnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()

                    if (!isDragging && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                        isDragging = true
                    }

                    if (isDragging) {
                        params.x = initialX - dx
                        params.y = initialY - dy
                        try {
                            if (container.isAttachedToWindow) {
                                windowManager.updateViewLayout(container, params)
                            }
                        } catch (e: Exception) {
                            Timber.w("ConserjeOverlayService: drag update falló — ${e.message}")
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        // Toque corto: abre el BottomSheet overlay (NUNCA MainActivity)
                        view.performClick()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    isDragging = false
                    true
                }
                else -> false
            }
        }

        return container
    }

    private fun buildFabLayoutParams(): WindowManager.LayoutParams {
        val size = dpToPx(80)
        return WindowManager.LayoutParams(
            size,
            size + dpToPx(16),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            x = dpToPx(16)
            y = dpToPx(96)
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * context.resources.displayMetrics.density).toInt()
    }
}
