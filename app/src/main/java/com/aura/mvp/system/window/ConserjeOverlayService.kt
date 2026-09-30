package com.aura.mvp.system.window

import android.content.Context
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
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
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

    // ── Callbacks ─────────────────────────────────────────────────────────────

    /** Llamado cuando el usuario toca el FAB "Conserje". */
    var onFabClick: (() -> Unit)? = null

    // ── FAB "Conserje" ────────────────────────────────────────────────────────

    /**
     * Muestra el FAB "Conserje" flotante en la esquina inferior derecha.
     * Si ya está visible, no hace nada.
     */
    fun showFab() {
        if (fabView != null) return
        mainHandler.post {
            try {
                val fab = buildFabView()
                val params = buildFabLayoutParams()
                windowManager.addView(fab, params)
                fabView = fab
                Timber.d("ConserjeOverlayService: FAB mostrado")
            } catch (e: Exception) {
                Timber.e(e, "ConserjeOverlayService: error al mostrar FAB")
            }
        }
    }

    /**
     * Oculta el FAB "Conserje". Se llama durante la ejecución del agente
     * para no confundir al usuario mientras AURA trabaja.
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

    private fun buildFabView(): View {
        val size = dpToPx(72)

        val container = FrameLayout(context)

        // Círculo azul de fondo
        val circle = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(21, 101, 192)) // #1565C0 azul AURA
            }
        }

        // Ícono de micrófono (texto temporal — se reemplaza con vector drawable en pulido final)
        val icon = TextView(context).apply {
            text = "🎙️"
            textSize = 28f
            gravity = Gravity.CENTER
        }

        // Etiqueta "Conserje"
        val label = TextView(context).apply {
            text = "Conserje"
            setTextColor(Color.WHITE)
            textSize = 11f
            gravity = Gravity.CENTER
        }

        val inner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(icon, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        container.addView(circle, FrameLayout.LayoutParams(size, size))
        container.addView(inner, FrameLayout.LayoutParams(size, size))

        container.setOnClickListener { onFabClick?.invoke() }

        return container
    }

    private fun buildFabLayoutParams(): WindowManager.LayoutParams {
        val size = dpToPx(72)
        return WindowManager.LayoutParams(
            size,
            size + dpToPx(16), // espacio para la etiqueta
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            x = dpToPx(16)
            y = dpToPx(80) // por encima de la barra de navegación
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
