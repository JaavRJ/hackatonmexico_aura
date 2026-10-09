package com.aura.mvp.system.window

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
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
    private var micPulseAnimator: ValueAnimator? = null
    private var voiceInputManager: VoiceInputManager? = null
    private var pendingGoalConfirmationRunnable: Runnable? = null
    private var silenceAutoSendRunnable: Runnable? = null
    private val SILENCE_TIMEOUT_MS = 4500L // 4.5 segundos sin hablar tras la última palabra -> auto-envío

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
        if (bottomSheetView != null) return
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
    fun showResultBanner(text: String, autoDismissMs: Long = 4_000L, success: Boolean = true) {
        mainHandler.post {
            try {
                hideResultBannerInternal()
                val banner = buildResultBannerView(text, success)
                val params = buildBottomBannerLayoutParams()
                windowManager.addView(banner, params)
                resultBannerView = banner
                Timber.d("ConserjeOverlayService: banner de resultado mostrado")

                // Pronuncia el resultado en voz alta para adultos mayores
                voiceOutputManager.speak(text)

                // La duración del banner acompaña la longitud del texto hablado (mínimo 4 segundos)
                val dismissDuration = maxOf(autoDismissMs, text.length * 85L)
                mainHandler.postDelayed({ hideResultBanner() }, dismissDuration)
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: error al mostrar banner de resultado")
            }
        }
    }

    fun hideResultBanner() {
        mainHandler.post { hideResultBannerInternal() }
    }

    private fun hideResultBannerInternal() {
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
        mainHandler.post {
            voiceOutputManager.shutdown()
            hideFab()
            hideBottomSheet(restoreFab = false)
            hideResultBannerInternal()
            touchLock.unlockTouches()
            executionJob?.cancel()
            serviceScope.cancel()
        }
    }

    // ── Ejecución del Agente (Frame 3 -> 4 -> 5) ───────────────────────────────

    private fun startAgentExecution(goal: String) {
        val previousJob = executionJob
        previousJob?.cancel()

        executionJob = serviceScope.launch {
            previousJob?.join()
            try {
                singleStepExecutor.processGoal(
                    goal = goal,
                    onClarificationNeeded = { question ->
                        Timber.i("ConserjeOverlayService: aclaración requerida por el agente: '$question'")
                        touchLock.unlockTouches()
                        pendingClarificationContext = goal
                        if (bottomSheetView == null) {
                            showBottomSheet()
                        }
                        showClarificationInSheet(question)
                    },
                    onBeforeActionExecution = { action ->
                        Timber.i("ConserjeOverlayService: ejecutando acción ${action::class.simpleName}, cerrando BottomSheet y activando TouchLock")
                        hideBottomSheet(restoreFab = false)
                        hideFab()

                        // Frame 4: Activa el bloqueo táctil únicamente cuando hay una acción real en pantalla
                        touchLock.lockTouches(
                            statusMessage = "Trabajando en eso...",
                            onCancel = {
                                Timber.i("ConserjeOverlayService: usuario canceló la ejecución (× Cancelar)")
                                voiceOutputManager.stop()
                                executionJob?.cancel()
                                touchLock.unlockTouches()
                                showFab()
                                showBottomSheet()
                            }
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

                        val resultMsg = when {
                            action is AgentAction.DiagnoseAndLaunchApp -> {
                                if (success) "Abriendo la aplicación..." else "No encontré esa aplicación."
                            }
                            action is AgentAction.GoalReached && success -> action.summary
                            success -> "¡Listo! Tarea completada."
                            else -> "No pude completar esa acción. Intenta de nuevo."
                        }
                        showResultBanner(resultMsg, success = success)
                    },
                    onError = { reason ->
                        Timber.w("ConserjeOverlayService: error de ejecución: $reason")
                        touchLock.unlockTouches()
                        if (bottomSheetView != null) {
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
                showResultBanner("No pude completar la tarea. Intenta de nuevo.", success = false)
            } finally {
                touchLock.unlockTouches()
            }
        }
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
            tText.setTextColor(Color.rgb(36, 70, 123)) // Azul distintivo para la pregunta de AURA

            // Restaura el botón del micrófono a azul y en estado de escucha
            mBtn.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(36, 70, 123))
            }
            (mBtn.getChildAt(0) as? ImageView)?.apply {
                setImageResource(R.drawable.ic_mic)
                setColorFilter(Color.WHITE)
            }
            // Estado inicial: AURA está hablando por altavoz
            mLabel.text = "AURA está hablando..."
            mLabel.setTextColor(Color.rgb(36, 70, 123))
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
                        mLabel.text = "AURA está hablando..."
                    }
                },
                onDone = {
                    // Si el BottomSheet sigue visible y la pregunta sigue vigente, enciende la escucha
                    if (bottomSheetView != null && currentClarificationQuestion == question) {
                        mLabel.text = "Te estoy escuchando..."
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
            setBackgroundColor(Color.argb(150, 17, 27, 42))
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
                setColor(Color.WHITE)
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
                setColor(Color.rgb(208, 208, 208))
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
            setTextColor(Color.rgb(26, 26, 26))
            textSize = 22f
            paint.isFakeBoldText = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = TextView(context).apply {
            minHeight = dpToPx(64)
            gravity = Gravity.CENTER
            contentDescription = "Cerrar asistente"
            text = "× Cerrar"
            setTextColor(Color.rgb(57, 76, 100))
            textSize = 15f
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
                setColor(Color.rgb(235, 239, 245))
                cornerRadius = dpToPx(12).toFloat()
            }
            setPadding(dpToPx(14), dpToPx(12), dpToPx(14), dpToPx(12))
            visibility = View.VISIBLE
        }
        val transcriptionText = TextView(context).apply {
            text = "Te estoy escuchando..."
            setTextColor(Color.rgb(100, 100, 100))
            textSize = 18f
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
                setColor(Color.rgb(36, 87, 78)) // Verde oscuro #2E7D32
                cornerRadius = dpToPx(14).toFloat()
            }
            setPadding(dpToPx(16), dpToPx(14), dpToPx(16), dpToPx(14))
            visibility = View.GONE
        }
        val checkIcon = TextView(context).apply {
            text = "✓"
            setTextColor(Color.WHITE)
            textSize = 20f
            paint.isFakeBoldText = true
            setPadding(0, 0, dpToPx(10), 0)
        }
        val confirmationText = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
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
                setColor(Color.rgb(36, 70, 123)) // Azul #1565C0
            }
            val micIcon = ImageView(context).apply {
                setImageResource(R.drawable.ic_mic)
                setColorFilter(Color.WHITE)
                scaleType = ImageView.ScaleType.FIT_CENTER
                val pad = dpToPx(24)
                setPadding(pad, pad, pad, pad)
            }
            addView(micIcon, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        val micLabel = TextView(context).apply {
            text = "Te estoy escuchando..."
            setTextColor(Color.rgb(36, 70, 123))
            textSize = 15f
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
            minHeight = dpToPx(64)
            text = "Prefiero escribir"
            setTextColor(Color.rgb(36, 70, 123))
            textSize = 18f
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
            hint = "Escribe lo que necesitas aquí..."
            setHintTextColor(Color.rgb(57, 76, 100))
            setTextColor(Color.rgb(26, 26, 26))
            textSize = 18f
            minLines = 2
            maxLines = 4
            background = GradientDrawable().apply {
                setColor(Color.rgb(248, 248, 248))
                setStroke(dpToPx(1), Color.rgb(200, 200, 200))
                cornerRadius = dpToPx(12).toFloat()
            }
            setPadding(dpToPx(14), dpToPx(12), dpToPx(14), dpToPx(12))
        }
        val sendButton = Button(context).apply {
            text = "Enviar instrucción"
            setTextColor(Color.WHITE)
            textSize = 18f
            paint.isFakeBoldText = true
            background = GradientDrawable().apply {
                setColor(Color.rgb(36, 70, 123))
                cornerRadius = dpToPx(14).toFloat()
            }
        }
        val voiceModeLink = TextView(context).apply {
            minHeight = dpToPx(64)
            text = "Usar micrófono"
            setTextColor(Color.rgb(36, 70, 123))
            textSize = 15f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setPadding(dpToPx(12), dpToPx(12), dpToPx(12), dpToPx(8))
            isClickable = true
        }

        typingContainer.addView(inputEditText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val sendParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(64)).apply {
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
            confirmationText.text = "Entendido.\n$goalText..."
            confirmationCard.visibility = View.VISIBLE

            // Cambia el mic a estado Procesando (gris)
            micButton.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(158, 158, 158))
            }
            (micButton.getChildAt(0) as ImageView).apply {
                setImageResource(R.drawable.ic_hourglass)
                setColorFilter(Color.WHITE)
            }
            micLabel.text = "Procesando..."
            micLabel.setTextColor(Color.rgb(158, 158, 158))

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
                micLabel.text = "Te estoy escuchando..."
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
                currentText != "Te estoy escuchando..." &&
                currentText != "Micrófono no disponible. Usa [ Escribir ]." &&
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
                setColorFilter(Color.WHITE)
            }
            micButton.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(36, 70, 123))
            }
            micLabel.text = "Te estoy escuchando..."
            micLabel.setTextColor(Color.rgb(36, 70, 123))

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
            transcriptionText.text = "Micrófono no disponible. Usa [ Escribir ]."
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
                        transcriptionText.setTextColor(Color.rgb(26, 26, 26))

                        // Reiniciar el temporizador de 4.5 segundos de silencio continuo tras la última palabra
                        silenceAutoSendRunnable?.let { mainHandler.removeCallbacks(it) }
                        silenceAutoSendRunnable = Runnable {
                            val currentText = transcriptionText.text.toString().trim()
                            if (currentText.isNotBlank() &&
                                currentText != "Te estoy escuchando..." &&
                                currentText != "Micrófono no disponible. Usa [ Escribir ]." &&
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
            contentDescription = "Abrir asistente AURA"
            setOnClickListener { showBottomSheet() }
        }

        val circle = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(36, 70, 123)) // #1565C0
                setStroke(dpToPx(2), Color.argb(80, 255, 255, 255))
            }
        }

        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_mic)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val iconSize = dpToPx(34)
            layoutParams = LinearLayout.LayoutParams(iconSize, iconSize).apply {
                bottomMargin = dpToPx(2)
            }
        }

        val label = TextView(context).apply {
            text = "Conserje"
            setTextColor(Color.WHITE)
            textSize = 10f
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

    private fun buildResultBannerView(text: String, success: Boolean): View {
        return TextView(context).apply {
            this.text = if (success) "✓  $text" else text
            setTextColor(Color.WHITE)
            textSize = 18f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(if (success) Color.rgb(36, 87, 78) else Color.rgb(113, 42, 48))
                cornerRadius = dpToPx(14).toFloat()
            }
            setPadding(dpToPx(20), dpToPx(14), dpToPx(20), dpToPx(14))
            isClickable = true
            setOnClickListener {
                hideResultBanner()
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
