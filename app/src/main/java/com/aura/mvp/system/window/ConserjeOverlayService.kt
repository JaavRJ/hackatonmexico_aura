package com.aura.mvp.system.window

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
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
import com.aura.mvp.orchestration.FinalActionPolicy
import com.aura.mvp.presentation.AuraTexts
import com.aura.mvp.presentation.theme.AuraPalette
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlinx.coroutines.cancel
import androidx.core.content.ContextCompat
import com.aura.mvp.BuildConfig
import com.aura.mvp.R
import com.aura.mvp.orchestration.SingleStepExecutor
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.LLMGateway
import com.aura.mvp.system.voice.VoiceInputManager
import com.aura.mvp.system.voice.VoiceOutputManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Gestiona todos los overlays flotantes de AURA según el diseño de 5 Frames:
 *
 * Frame 1: FAB flotante "Conserje" arrastrable como burbuja de Messenger sobre cualquier app.
 * Frame 2: BottomSheet superpuesto (sin abrir MainActivity) con reconocimiento de voz y modo texto.
 * Frame 3: Confirmación verde "✓ Entendido... Procesando...".
 * Frame 4: Bloqueo táctil con borde cian y banner superior con botón funcional (× Cancelar) vía [TouchLockManager].
 * Frame 5: Snackbar inferior verde "✓ ¡Listo!" durante 4 segundos.
 */
class ConserjeOverlayService(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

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
    private var lastFailedGoal: String? = null
    private val touchLock = TouchLockManager(context)
    private val voiceOutputManager by lazy { VoiceOutputManager(context) }
    private val singleStepExecutor by lazy {
        SingleStepExecutor(LLMGateway())
    }

    private var executionJob: Job? = null

    // ── Views activos ─────────────────────────────────────────────────────────

    private var fabView: View? = null
    private var bottomSheetView: View? = null
    private var resultBannerView: View? = null
    private var bannerDismiss: Runnable? = null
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
    private var pendingClarificationContext: String? = null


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
    fun showFab() {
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
    fun hideFab() {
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
            try {
                val sheet = buildBottomSheetOverlayView()
                val params = buildBottomSheetLayoutParams(focusable = false)
                windowManager.addView(sheet, params)
                bottomSheetView = sheet
                Timber.i("ConserjeOverlayService: BottomSheet overlay desplegado")
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: error al mostrar BottomSheet overlay")
            }
        }
    }

    /**
     * Cierra y destruye el BottomSheet overlay.
     */
    fun hideBottomSheet(restoreFab: Boolean = true) {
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
                pendingClarificationContext = null

                Timber.d("ConserjeOverlayService: BottomSheet overlay cerrado")
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: error al cerrar BottomSheet overlay")
            }
            // Invariante: si no hay sheet ni bloqueo táctil, la bolita siempre debe estar visible
            if (restoreFab) showFab()
        }
    }

    // ── Frame 5: Snackbar de resultado ────────────────────────────────────────

    /**
     * Muestra un Snackbar verde en la parte inferior con el mensaje de resultado.
     * Se oculta automáticamente tras [autoDismissMs] milisegundos.
     */
    fun showResultBanner(text: String, autoDismissMs: Long = 4_000L, success: Boolean = true, neutral: Boolean = false) {
        mainHandler.post {
            if (destroyed) return@post
            try {
                hideResultBannerInternal()
                val banner = buildResultBannerView(text, success, neutral)
                val params = buildBottomBannerLayoutParams()
                windowManager.addView(banner, params)
                resultBannerView = banner
                Timber.d("ConserjeOverlayService: banner de resultado mostrado")

                // Pronuncia el resultado en voz alta para adultos mayores
                if (preferences.spokenResults) voiceOutputManager.speak(text)

                // La duración del banner acompaña la longitud del texto hablado (mínimo 4 segundos)
                val dismissDuration = maxOf(autoDismissMs, text.length * 85L)
                bannerDismiss = Runnable { hideResultBanner() }
                mainHandler.postDelayed(bannerDismiss!!, dismissDuration.coerceAtMost(8_000L))
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: error al mostrar banner de resultado")
            }
        }
    }

    fun hideResultBanner() {
        mainHandler.post { hideResultBannerInternal() }
    }

    private fun hideResultBannerInternal() {
        bannerDismiss?.let { mainHandler.removeCallbacks(it) }
        bannerDismiss = null
        try {
            voiceOutputManager.stop()
            resultBannerView?.let { if (it.isAttachedToWindow) windowManager.removeView(it) }
            resultBannerView = null
        } catch (e: Exception) {
            Timber.e(e, "ConserjeOverlayService: error al ocultar banner de resultado")
        }
    }

    // ── Limpieza total ────────────────────────────────────────────────────────

    fun removeAll() {
        destroyed = true
        mainHandler.post {
            voiceOutputManager.shutdown()
            hideFab()
            hideBottomSheet(restoreFab = false)
            hideResultBannerInternal()
            touchLock.unlockTouches()
            executionJob?.cancel()
            removeReview()
            serviceScope.cancel()
        }
    }

    // ── Ejecución del Agente (Frame 3 -> 4 -> 5) ───────────────────────────────

    private fun cancelTask() {
        voiceOutputManager.stop()
        executionJob?.cancel()
        touchLock.unlockTouches()
        showFab()
        showResultBanner(AuraTexts.TASK_CANCELLED, neutral = true)
    }

    fun submitGoal(goal: String) { startAgentExecution(goal) }

    private fun startAgentExecution(goal: String, forceReview: Boolean = false) {
        val previousJob = executionJob
        previousJob?.cancel()

        executionJob = serviceScope.launch {
            previousJob?.join()
            try {
                val turbo = preferences.turbo
                var effectiveGoal = goal
                hideResultBannerInternal()
                hideBottomSheet(restoreFab = false)
                hideFab()
                if (forceReview) {
                    effectiveGoal = awaitReview("Revisa tu petición", "Puedes corregirla antes de continuar.", effectiveGoal)
                        ?: run { showFab(); return@launch }
                }
                if (FinalActionPolicy.needsMessagingChoice(effectiveGoal) && preferences.messagingApp == "Preguntar siempre") {
                    val app = awaitReview("¿Qué aplicación usamos?", "Escribe el nombre de la aplicación para este mensaje.", "WhatsApp")
                    if (app == null) { showFab(); return@launch }
                    effectiveGoal = FinalActionPolicy.messagingGoal(effectiveGoal, app)
                } else {
                    effectiveGoal = FinalActionPolicy.messagingGoal(effectiveGoal, preferences.messagingApp)
                }
                touchLock.lockTouches(AuraTexts.PREPARING, onCancel = ::cancelTask)
                lastFailedGoal = effectiveGoal
                singleStepExecutor.processGoal(
                    goal = effectiveGoal,
                    turbo = turbo,
                    onConfirmation = { summary ->
                        touchLock.unlockTouches()
                        hideBottomSheet(restoreFab = false)
                        awaitActionConfirmation(summary)
                    },
                    onClarificationNeeded = { question -> showTaskClarification(question, effectiveGoal) },
                    onBeforeActionExecution = { action ->
                        Timber.i("ConserjeOverlayService: ejecutando acción ${action::class.simpleName}, cerrando BottomSheet y activando TouchLock")
                        hideBottomSheet(restoreFab = false)
                        hideFab()

                        // Frame 4: Activa el bloqueo táctil únicamente cuando hay una acción real en pantalla
                        touchLock.lockTouches(
                            statusMessage = AuraTexts.WORKING,
                            onCancel = ::cancelTask
                        )
                    },
                    onStepStatus = { status ->
                        touchLock.updateStatusText(status)
                    },
                    onComplete = { action, success ->
                        Timber.i("ConserjeOverlayService: acción finalizada, liberando TouchLock")
                        touchLock.unlockTouches()
                        hideBottomSheet(restoreFab = false)
                        showFab()

                        if (success) lastFailedGoal = null
                        val resultMsg = when {
                            action is AgentAction.DiagnoseAndLaunchApp -> {
                                if (success) "Abriendo la aplicación…" else "No encontré esa aplicación."
                            }
                            action is AgentAction.GoalReached && success -> action.summary
                            success -> AuraTexts.TASK_DONE
                            else -> AuraTexts.TASK_FAILED
                        }
                        showResultBanner(resultMsg, success = success)
                    },
                    onError = { reason ->
                        Timber.w("ConserjeOverlayService: error de ejecución: $reason")
                        touchLock.unlockTouches()
                        if (reason.startsWith("Acción cancelada.")) {
                            showFab()
                            showResultBanner(AuraTexts.TASK_CANCELLED, neutral = true)
                        } else if (bottomSheetView != null) {
                            showClarificationInSheet("No pude entenderte bien: $reason")
                        } else {
                            showFab()
                            showResultBanner(reason, success = false)
                        }
                    }
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: fallo inesperado de ejecución")
                hideBottomSheet(restoreFab = false)
                showFab()
                showResultBanner(AuraTexts.TASK_FAILED, success = false)
            } finally {
                removeReview()
                touchLock.unlockTouches()
                if (bottomSheetView == null) showFab()
            }
        }
    }

    private fun showTaskClarification(question: String, goal: String) {
        touchLock.unlockTouches()
        pendingClarificationContext = goal
        if (bottomSheetView == null) showBottomSheet()
        showClarificationInSheet(question)
    }

    private fun removeReview() {
        if (reviewView != null) voiceOutputManager.stop()
        reviewView?.let { view -> runCatching { windowManager.removeView(view) } }
        reviewView = null
    }

    /** A compact real window at the top: no scrim or full-screen confirmation surface. */
    private suspend fun awaitActionConfirmation(question: String): Boolean = suspendCancellableCoroutine { continuation ->
        removeReview()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(16), dpToPx(14), dpToPx(16), dpToPx(14))
            background = GradientDrawable().apply {
                setColor(AuraPalette.withAlpha(surfaceColor, 205))
                setStroke(dpToPx(1), mutedColor)
                cornerRadius = dpToPx(20).toFloat()
            }
        }
        card.addView(TextView(context).apply {
            text = question
            textSize = 21f
            setTextColor(inkColor)
            isAccessibilityHeading = true
            setPadding(0, 0, 0, dpToPx(10))
        }, LinearLayout.LayoutParams(-1, -2))
        val buttons = LinearLayout(context).apply {
            orientation = if (context.resources.configuration.fontScale > 1.4f) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        }
        val panel = object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val limit = (context.resources.displayMetrics.heightPixels * 0.55f).toInt()
                val available = View.MeasureSpec.getSize(heightMeasureSpec)
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(
                    minOf(limit, available.takeIf { it > 0 } ?: limit), View.MeasureSpec.AT_MOST))
            }
        }.apply { addView(card) }
        fun finish(approved: Boolean) {
            if (!continuation.isActive) return
            removeReview()
            continuation.resume(approved)
        }
        fun button(label: String, color: Int, approve: Boolean) {
            val params = if (buttons.orientation == LinearLayout.HORIZONTAL)
                LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-1, -2)
            params.setMargins(dpToPx(3), dpToPx(3), dpToPx(3), dpToPx(3))
            buttons.addView(Button(context).apply {
                text = label
                textSize = 20f
                setAllCaps(false)
                setMinHeight(dpToPx(68))
                setTextColor(AuraPalette.ON_SEMANTIC)
                backgroundTintList = android.content.res.ColorStateList.valueOf(color)
                setOnClickListener { finish(approve) }
            }, params)
        }
        button(AuraTexts.CONFIRM, AuraPalette.CONFIRM, true)
        button(AuraTexts.CANCEL, AuraPalette.CANCEL, false)
        card.addView(buttons, LinearLayout.LayoutParams(-1, -2))
        try {
            windowManager.addView(panel, WindowManager.LayoutParams(
                context.resources.displayMetrics.widthPixels - dpToPx(24), -2,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dpToPx(80)
            })
            reviewView = panel
            panel.announceForAccessibility(question)
            if (preferences.spokenResults) voiceOutputManager.speak(question)
        } catch (error: Exception) {
            removeReview()
            if (continuation.isActive) continuation.resume(false)
        }
        continuation.invokeOnCancellation { mainHandler.post { if (reviewView === panel) removeReview() } }
    }

    /** Editing a failed request and choosing an app remain separate from final confirmation. */
    private suspend fun awaitReview(title: String, body: String, editable: String? = null): String? =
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
            showResultBanner(question, success = false)
        }
    }

    // ── Construcción de la Vista del BottomSheet ───────────────────────────────

    private fun buildBottomSheetOverlayView(): View {
        val root = FrameLayout(context).apply {
            // Fondo semitransparente oscuro
            setBackgroundColor(AuraPalette.SCRIM)
            isClickable = true
            setOnClickListener {
                executionJob?.cancel()
                hideBottomSheet()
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
                executionJob?.cancel()
                hideBottomSheet()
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

            // Si había un contexto de aclaración previo, construimos el objetivo enriquecido
            val effectiveGoal = if (!pendingClarificationContext.isNullOrBlank()) {
                "${pendingClarificationContext}. El usuario aclara: $goalText"
            } else {
                goalText
            }
            pendingClarificationContext = null

            // Después de 600ms de mostrar la confirmación, arranca el agente manteniendo el BottomSheet visible
            pendingGoalConfirmationRunnable?.let { mainHandler.removeCallbacks(it) }
            val startTask = Runnable {
                pendingGoalConfirmationRunnable = null
                if (bottomSheetView != null) startAgentExecution(effectiveGoal)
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

    // ── Frame 5: Construcción del Snackbar de resultado ───────────────────────

    private fun buildResultBannerView(text: String, success: Boolean, neutral: Boolean): View {
        return TextView(context).apply {
            this.text = if (neutral) text else if (success) "✓  $text" else "$text\n${AuraTexts.TAP_TO_FIX}"
            setMinHeight(dpToPx(68))
            setTextColor(AuraPalette.ON_SEMANTIC)
            textSize = 20f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(if (neutral) AuraPalette.INFO else if (success) AuraPalette.SUCCESS else AuraPalette.ERROR)
                cornerRadius = dpToPx(14).toFloat()
            }
            setPadding(dpToPx(20), dpToPx(14), dpToPx(20), dpToPx(14))
            isClickable = true
            contentDescription = if (success || neutral) text else "$text. ${AuraTexts.TAP_TO_FIX}"
            setOnClickListener {
                hideResultBanner()
                if (!success && !neutral) {
                    startAgentExecution(lastFailedGoal.orEmpty(), forceReview = true)
                }
            }
        }
    }

    private fun buildBottomBannerLayoutParams(): WindowManager.LayoutParams {
        val screenWidth = context.resources.displayMetrics.widthPixels
        return WindowManager.LayoutParams(
            screenWidth - dpToPx(32),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dpToPx(80)
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * context.resources.displayMetrics.density).toInt()
    }
}
