package com.aura.mvp.system.window

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.aura.mvp.presentation.ConserjeActivity
import timber.log.Timber

/**
 * Gestiona todos los overlays del sistema para la UI de AURA:
 *
 * - FAB "Conserje" — botón flotante siempre visible sobre cualquier app.
 * - Banner de progreso superior — aparece durante la ejecución del agente (Frame 4).
 * - Snackbar de resultado inferior — aparece al completar la tarea (Frame 5).
 *
 * Todos los views se montan como TYPE_APPLICATION_OVERLAY vía [WindowManager].
 * Requiere el permiso SYSTEM_ALERT_WINDOW (ya declarado en el manifest).
 */
class ConserjeOverlayService(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    // ── Views activos ─────────────────────────────────────────────────────────

    private var fabView: View? = null
    private var progressBannerView: View? = null
    private var resultBannerView: View? = null
    private var dimBackgroundView: View? = null


    // ── FAB "Conserje" ────────────────────────────────────────────────────────

    /**
     * Muestra el FAB "Conserje" flotante arrastrable.
     * El FAB se puede mover por toda la pantalla como una burbuja de Messenger.
     * Un toque corto lanza [ConserjeActivity].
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

    // ── Banner de progreso (Frame 4) ──────────────────────────────────────────

    /**
     * Muestra el banner azul en la parte superior con el texto de progreso
     * y un botón "× Cancelar".
     *
     * @param text     Mensaje de progreso, ej. "Buscando tus fotos..."
     * @param onCancel Acción al tocar × Cancelar.
     */
    fun showProgressBanner(text: String, onCancel: () -> Unit) {
        mainHandler.post {
            try {
                hideProgressBannerInternal()
                val banner = buildProgressBannerView(text, onCancel)
                val params = buildTopBannerLayoutParams()
                windowManager.addView(banner, params)
                progressBannerView = banner
                Timber.d("ConserjeOverlayService: banner de progreso mostrado")
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: error al mostrar banner de progreso")
            }
        }
    }

    /** Oculta el banner de progreso. */
    fun hideProgressBanner() {
        mainHandler.post { hideProgressBannerInternal() }
    }

    private fun hideProgressBannerInternal() {
        try {
            progressBannerView?.let { if (it.isAttachedToWindow) windowManager.removeView(it) }
            progressBannerView = null
        } catch (e: Exception) {
            Timber.e(e, "ConserjeOverlayService: error al ocultar banner de progreso")
        }
    }

    // ── Snackbar de resultado (Frame 5) ──────────────────────────────────────

    /**
     * Muestra un Snackbar verde en la parte inferior con el mensaje de resultado.
     * Se oculta automáticamente tras [autoDismissMs] milisegundos.
     *
     * @param text          Mensaje de resultado, ej. "¡Listo! Aquí tienes las fotos..."
     * @param autoDismissMs Tiempo en ms antes de ocultarse (default 4 segundos).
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

    /** Oculta el Snackbar de resultado manualmente. */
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

    // ── Fondo semitransparente (Frames 2 y 3) ────────────────────────────────

    /** Muestra una capa oscura semitransparente sobre el contenido de fondo. */
    fun showDimBackground() {
        if (dimBackgroundView != null) return
        mainHandler.post {
            try {
                val dim = View(context).apply {
                    setBackgroundColor(Color.argb(160, 0, 0, 0)) // ~63% opacidad
                }
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT
                )
                windowManager.addView(dim, params)
                dimBackgroundView = dim
                Timber.d("ConserjeOverlayService: fondo oscuro mostrado")
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: error al mostrar fondo oscuro")
            }
        }
    }

    /** Oculta el fondo oscuro. */
    fun hideDimBackground() {
        mainHandler.post {
            try {
                dimBackgroundView?.let { if (it.isAttachedToWindow) windowManager.removeView(it) }
                dimBackgroundView = null
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: error al ocultar fondo oscuro")
            }
        }
    }

    // ── Limpieza total ────────────────────────────────────────────────────────

    /** Elimina todos los overlays activos. Llamar al destruir el servicio. */
    fun removeAll() {
        mainHandler.post {
            hideFab()
            hideProgressBannerInternal()
            hideResultBannerInternal()
            hideDimBackground()
        }
    }

    // ── Constructores de views ────────────────────────────────────────────────

    /**
     * Construye el FAB arrastrable.
     *
     * Comportamiento:
     * - Arrastra: el usuario mueve el FAB libremente por la pantalla.
     * - Toque corto (movimiento < 10px): lanza [ConserjeActivity].
     *
     * Pasa [params] para poder actualizarlos durante el drag vía [WindowManager.updateViewLayout].
     */
    private fun buildDraggableFabView(params: WindowManager.LayoutParams): View {
        val size = dpToPx(80)
        val touchSlop = dpToPx(10)

        val container = FrameLayout(context)

        // Círculo azul
        val circle = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(21, 101, 192)) // #1565C0
                setStroke(dpToPx(2), Color.argb(60, 255, 255, 255))
            }
        }

        val icon = TextView(context).apply {
            text = "🎙️"
            textSize = 26f
            gravity = Gravity.CENTER
        }

        val label = TextView(context).apply {
            text = "Conserje"
            setTextColor(Color.WHITE)
            textSize = 10f
            gravity = Gravity.CENTER
        }

        val inner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(icon, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        container.addView(circle, FrameLayout.LayoutParams(size, size))
        container.addView(inner, FrameLayout.LayoutParams(size, size + dpToPx(14)))

        // ── Touch drag + click ────────────────────────────────────────────────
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
                        params.x = initialX - dx  // END gravity: x crece hacia la izquierda
                        params.y = initialY - dy  // BOTTOM gravity: y crece hacia arriba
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
                        // Toque corto → lanza ConserjeActivity
                        try {
                            val intent = Intent(context, ConserjeActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            }
                            context.startActivity(intent)
                            Timber.i("ConserjeOverlayService: lanzando ConserjeActivity")
                        } catch (e: Exception) {
                            Timber.e(e, "ConserjeOverlayService: no se pudo lanzar ConserjeActivity")
                        }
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
            y = dpToPx(96) // por encima de la barra de navegación
        }
    }

    private fun buildProgressBannerView(text: String, onCancel: () -> Unit): View {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.rgb(25, 118, 210)) // #1976D2 azul
                cornerRadius = dpToPx(24).toFloat()
            }
            setPadding(dpToPx(16), dpToPx(10), dpToPx(12), dpToPx(10))
        }

        val progressText = TextView(context).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 15f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val cancelBtn = TextView(context).apply {
            this.text = "× Cancelar"
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(dpToPx(12), dpToPx(4), dpToPx(4), dpToPx(4))
            setOnClickListener { onCancel() }
        }

        container.addView(progressText)
        container.addView(cancelBtn)
        return container
    }

    private fun buildTopBannerLayoutParams(): WindowManager.LayoutParams {
        val screenWidth = context.resources.displayMetrics.widthPixels
        return WindowManager.LayoutParams(
            screenWidth - dpToPx(32),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dpToPx(48) // debajo de la barra de estado
        }
    }

    private fun buildResultBannerView(text: String): View {
        return TextView(context).apply {
            this.text = "✓  $text"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.rgb(46, 125, 50)) // #2E7D32 verde
                cornerRadius = dpToPx(12).toFloat()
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
            y = dpToPx(80) // por encima de la barra de navegación
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * context.resources.displayMetrics.density).toInt()
    }
}
