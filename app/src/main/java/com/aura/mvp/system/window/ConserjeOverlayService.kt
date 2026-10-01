package com.aura.mvp.system.window

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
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
import androidx.core.content.ContextCompat
import com.aura.mvp.BuildConfig
import com.aura.mvp.R
import com.aura.mvp.orchestration.SingleStepExecutor
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.LLMGateway
import com.aura.mvp.system.voice.VoiceInputManager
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
    private val singleStepExecutor by lazy {
        SingleStepExecutor(LLMGateway(BuildConfig.GROQ_API_KEY))
    }

    private var executionJob: Job? = null

    // ── Views activos ─────────────────────────────────────────────────────────

    private var fabView: View? = null
    private var bottomSheetView: View? = null
    private var resultBannerView: View? = null
    private var micPulseAnimator: ValueAnimator? = null
    private var voiceInputManager: VoiceInputManager? = null
    private var pendingGoalConfirmationRunnable: Runnable? = null

    // ── Frame 1: FAB "Conserje" ───────────────────────────────────────────────

    /**
     * Muestra el FAB "Conserje" flotante arrastrable.
     */
    fun showFab() {
        if (fabView != null) return
        mainHandler.post {
            try {
                val params = buildFabLayoutParams()
                val fab = buildDraggableFabView(params)
                windowManager.addView(fab, params)
                fabView = fab
                Timber.d("ConserjeOverlayService: FAB mostrado")
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: error al mostrar FAB")
            }
        }
    }

    /**
     * Oculta el FAB "Conserje".
     */
    fun hideFab() {
        mainHandler.post {
            try {
                fabView?.let { if (it.isAttachedToWindow) windowManager.removeView(it) }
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
        mainHandler.post {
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
    fun hideBottomSheet() {
        mainHandler.post {
            try {
                pendingGoalConfirmationRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingGoalConfirmationRunnable = null
                voiceInputManager?.stopListening()
                voiceInputManager = null
                micPulseAnimator?.cancel()
                micPulseAnimator = null

                bottomSheetView?.let {
                    if (it.isAttachedToWindow) windowManager.removeView(it)
                }
                bottomSheetView = null
                Timber.d("ConserjeOverlayService: BottomSheet overlay cerrado")
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: error al cerrar BottomSheet overlay")
            }
        }
    }

    // ── Frame 5: Snackbar de resultado ────────────────────────────────────────

    /**
     * Muestra un Snackbar verde en la parte inferior con el mensaje de resultado.
     * Se oculta automáticamente tras [autoDismissMs] milisegundos.
     */
    fun showResultBanner(text: String, autoDismissMs: Long = 4_000L) {
        mainHandler.post {
            try {
                hideResultBannerInternal()
                val banner = buildResultBannerView(text)
                val params = buildBottomBannerLayoutParams()
                windowManager.addView(banner, params)
                resultBannerView = banner
                Timber.d("ConserjeOverlayService: banner de resultado mostrado")
                mainHandler.postDelayed({ hideResultBanner() }, autoDismissMs)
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
            resultBannerView?.let { if (it.isAttachedToWindow) windowManager.removeView(it) }
            resultBannerView = null
        } catch (e: Exception) {
            Timber.e(e, "ConserjeOverlayService: error al ocultar banner de resultado")
        }
    }

    // ── Limpieza total ────────────────────────────────────────────────────────

    fun removeAll() {
        mainHandler.post {
            hideFab()
            hideBottomSheet()
            hideResultBannerInternal()
            touchLock.unlockTouches()
            executionJob?.cancel()
        }
    }

    // ── Ejecución del Agente (Frame 3 -> 4 -> 5) ───────────────────────────────

    private fun startAgentExecution(goal: String) {
        hideBottomSheet()
        hideFab()

        // Frame 4: Activa el bloqueo táctil con el banner superior unificado y botón Cancelar
        touchLock.lockTouches(
            statusMessage = "Trabajando en eso...",
            onCancel = {
                Timber.i("ConserjeOverlayService: usuario canceló la ejecución (× Cancelar)")
                executionJob?.cancel()
                touchLock.unlockTouches()
                showFab()
                showBottomSheet() // Vuelve a abrir el BottomSheet para nueva instrucción
            }
        )

        executionJob = serviceScope.launch {
            singleStepExecutor.executeOneStep(
                goal = goal,
                onComplete = { action, success ->
                    touchLock.unlockTouches()
                    showFab()

                    val resultMsg = when {
                        action is AgentAction.RequestClarification -> action.message
                        action is AgentAction.DiagnoseAndLaunchApp -> {
                            if (success) "Abriendo la aplicación..." else "No encontré esa aplicación."
                        }
                        success -> "¡Listo! Tarea completada."
                        else -> "No pude completar esa acción. Intenta de nuevo."
                    }
                    showResultBanner(resultMsg)
                },
                onError = { reason ->
                    touchLock.unlockTouches()
                    showFab()
                    showResultBanner("Error: $reason")
                }
            )
        }
    }

    // ── Construcción de la Vista del BottomSheet ───────────────────────────────

    private fun buildBottomSheetOverlayView(): View {
        val root = FrameLayout(context).apply {
            // Fondo semitransparente oscuro
            setBackgroundColor(Color.argb(130, 0, 0, 0))
            isClickable = true
            setOnClickListener {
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
            textSize = 19f
            paint.isFakeBoldText = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = TextView(context).apply {
            text = "× Cerrar"
            setTextColor(Color.rgb(136, 136, 136))
            textSize = 15f
            setPadding(dpToPx(8), dpToPx(4), dpToPx(4), dpToPx(4))
            isClickable = true
            setOnClickListener { hideBottomSheet() }
        }
        headerRow.addView(titleText)
        headerRow.addView(closeBtn)
        card.addView(headerRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // 3. Contenedor de Transcripción (Frame 2)
        val transcriptionBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.rgb(245, 245, 245))
                cornerRadius = dpToPx(12).toFloat()
            }
            setPadding(dpToPx(14), dpToPx(12), dpToPx(14), dpToPx(12))
            visibility = View.VISIBLE
        }
        val transcriptionText = TextView(context).apply {
            text = "Te estoy escuchando..."
            setTextColor(Color.rgb(100, 100, 100))
            textSize = 16f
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
                setColor(Color.rgb(46, 125, 50)) // Verde oscuro #2E7D32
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
            textSize = 16f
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
            val size = dpToPx(90)
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(21, 101, 192)) // Azul #1565C0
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
            setTextColor(Color.rgb(21, 101, 192))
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
            text = "[ Escribir ]"
            setTextColor(Color.rgb(21, 101, 192))
            textSize = 16f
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
            setHintTextColor(Color.rgb(170, 170, 170))
            setTextColor(Color.rgb(26, 26, 26))
            textSize = 16f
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
            textSize = 16f
            paint.isFakeBoldText = true
            background = GradientDrawable().apply {
                setColor(Color.rgb(21, 101, 192))
                cornerRadius = dpToPx(14).toFloat()
            }
        }
        val voiceModeLink = TextView(context).apply {
            text = "[ Usar micrófono ]"
            setTextColor(Color.rgb(21, 101, 192))
            textSize = 15f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setPadding(dpToPx(12), dpToPx(12), dpToPx(12), dpToPx(8))
            isClickable = true
        }

        typingContainer.addView(inputEditText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val sendParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(52)).apply {
            topMargin = dpToPx(12)
        }
        typingContainer.addView(sendButton, sendParams)
        typingContainer.addView(voiceModeLink)
        card.addView(typingContainer)

        // ── Lógica de interacción y transición entre frames ──────────────────

        fun transitionToConfirmation(goalText: String) {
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

            // Después de 800ms de mostrar la confirmación, arranca el agente
            mainHandler.postDelayed({
                startAgentExecution(goalText)
            }, 800L)
        }

        // Tap en el micrófono mientras escucha (enviar de inmediato sin esperar el silencio)
        micButton.setOnClickListener {
            pendingGoalConfirmationRunnable?.let {
                mainHandler.removeCallbacks(it)
                pendingGoalConfirmationRunnable = null
            }
            val currentText = transcriptionText.text.toString().trim()
            if (currentText.isNotBlank() && currentText != "Te estoy escuchando..." && currentText != "Micrófono no disponible. Usa [ Escribir ].") {
                transitionToConfirmation(currentText)
            }
        }

        // Cambiar a modo escritura
        writeModeLink.setOnClickListener {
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
                setColor(Color.rgb(21, 101, 192))
            }
            micLabel.text = "Te estoy escuchando..."
            micLabel.setTextColor(Color.rgb(21, 101, 192))

            micPulseAnimator?.start()

            startListeningInternal(transcriptionText, ::transitionToConfirmation)
        }

        // Botón Enviar en modo escritura
        sendButton.setOnClickListener {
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
        root.addView(card, cardParams)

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
        val voiceManager = VoiceInputManager(context)
        this.voiceInputManager = voiceManager

        if (!voiceManager.isAvailable()) {
            transcriptionText.text = "Micrófono no disponible. Usa [ Escribir ]."
            return
        }

        voiceManager.startListening(
            onPartial = { partial ->
                mainHandler.post {
                    pendingGoalConfirmationRunnable?.let {
                        mainHandler.removeCallbacks(it)
                        pendingGoalConfirmationRunnable = null
                    }
                    transcriptionText.text = partial
                    transcriptionText.setTextColor(Color.rgb(26, 26, 26))
                }
            },
            onFinal = { finalResult ->
                mainHandler.post {
                    transcriptionText.text = finalResult
                    transcriptionText.setTextColor(Color.rgb(26, 26, 26))

                    // Margen de gracia visual: permite ver la transcripción y da un respiro antes de ejecutar
                    pendingGoalConfirmationRunnable?.let { mainHandler.removeCallbacks(it) }
                    val runnable = Runnable {
                        pendingGoalConfirmationRunnable = null
                        onGoalReady(finalResult)
                    }
                    pendingGoalConfirmationRunnable = runnable
                    mainHandler.postDelayed(runnable, 1200L)
                }
            },
            onError = { code ->
                Timber.w("ConserjeOverlayService: error de voz código $code")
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

        val container = FrameLayout(context)

        val circle = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(21, 101, 192)) // #1565C0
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

        container.setOnTouchListener { _, event ->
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
                        showBottomSheet()
                    }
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

    private fun buildResultBannerView(text: String): View {
        return TextView(context).apply {
            this.text = "✓  $text"
            setTextColor(Color.WHITE)
            textSize = 16f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.rgb(46, 125, 50)) // #2E7D32 verde
                cornerRadius = dpToPx(14).toFloat()
            }
            setPadding(dpToPx(20), dpToPx(14), dpToPx(20), dpToPx(14))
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
