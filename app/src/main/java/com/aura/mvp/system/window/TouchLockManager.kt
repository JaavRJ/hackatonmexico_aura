package com.aura.mvp.system.window

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.aura.mvp.presentation.AuraTexts
import com.aura.mvp.presentation.theme.AuraPalette
import timber.log.Timber

/**
 * Manages the full-screen touch lock overlay during AURA's autonomous navigation.
 *
 * Responsibilities:
 * - Intercepts and consumes ALL user touch events so the user doesn't accidentally
 *   interfere with AURA's synthetic gestures.
 * - Displays a high-contrast visual aura (cyan border) signaling that AURA is operating (RNF-02).
 * - Displays a senior-friendly indicator explaining that touch is temporarily locked.
 * - Provides an emergency failsafe (5 rapid taps on top-right corner) to release lock immediately.
 */
class TouchLockManager(private val context: Context) {

    companion object {
        @Volatile
        var activeInstance: TouchLockManager? = null
            private set

        /**
         * Se llama (hilo principal) al empezar y al terminar un gesto sintético. El modo Simple lo usa para
         * volver intocable su ventana a pantalla completa mientras el gesto cruza hacia la app, sin quitarla
         * (así la app de abajo no se ve entre pasos).
         */
        @Volatile
        var passthroughListener: ((Boolean) -> Unit)? = null

        private val mainHandlerStatic = Handler(Looper.getMainLooper())

        /** Avisa al [passthroughListener] en el hilo principal (haya o no bloqueo activo). */
        fun notifyGesture(active: Boolean) {
            val l = passthroughListener ?: return
            if (Looper.myLooper() == Looper.getMainLooper()) runCatching { l(active) }
            else mainHandlerStatic.post { runCatching { l(active) } }
        }
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayView: FrameLayout? = null
    private var statusTextView: TextView? = null
    private var cancelButton: TextView? = null
    private var onCancelCallback: (() -> Unit)? = null
    private var syntheticGestureActive = false
    private var suspendedLayout: WindowManager.LayoutParams? = null
    private var currentStatusMessage: String = AuraTexts.WORKING

    @Volatile
    var isLocked: Boolean = false
        private set

    @Volatile
    private var isLockRequested: Boolean = false

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    // Emergency unlock detector: 5 rapid taps in top-right corner within 2 seconds
    private var emergencyTapCount = 0
    private var lastTapTime = 0L

    /**
     * Checks if the app has the required SYSTEM_ALERT_WINDOW permission.
     */
    fun hasOverlayPermission(): Boolean {
        return Settings.canDrawOverlays(context)
    }

    /**
     * Returns an Intent to open the Android settings page for overlay permission.
     */
    fun getOverlaySettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * Activates the touch lock overlay (Frame 4).
     *
     * - Intercepts all touches to the underlying screen.
     * - Displays the 8dp cyan border.
     * - Displays the unified Frame 4 top banner: [⚙️] <statusMessage> (× Cancelar)
     * - Allows tapping (× Cancelar) to abort.
     *
     * @param statusMessage Text shown in the banner.
     * @param onCancel Action invoked if the user taps (× Cancelar).
     * @return true if overlay successfully added.
     */
    fun lockTouches(
        statusMessage: String = AuraTexts.WORKING,
        onCancel: (() -> Unit)? = null
    ): Boolean {
        if (!hasOverlayPermission()) {
            Timber.w("TouchLockManager: cannot lock touches — SYSTEM_ALERT_WINDOW permission missing")
            return false
        }

        this.currentStatusMessage = statusMessage
        this.onCancelCallback = onCancel
        this.isLockRequested = true
        activeInstance?.takeIf { it !== this }?.unlockTouches()
        activeInstance = this

        runOnMain {
            // Si en el ínterin se solicitó desbloqueo, abortamos inmediatamente
            if (!isLockRequested) return@runOnMain

            try {
                if (overlayView == null) {
                    overlayView = createOverlayView()
                }

                updateStatusText(statusMessage)
                cancelButton?.visibility = if (onCancel != null) View.VISIBLE else View.GONE

                val view = overlayView ?: return@runOnMain
                if (!view.isAttachedToWindow) {
                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        gravity = Gravity.TOP or Gravity.START
                    }

                    windowManager.addView(view, params)
                    isLocked = true
                    Timber.i("TouchLockManager: screen LOCKED — Frame 4 overlay active")
                } else {
                    isLocked = true
                }
            } catch (e: Exception) {
                Timber.e(e, "TouchLockManager: failed to add overlay view")
                isLocked = false
                if (activeInstance === this) activeInstance = null
            }
        }

        return true
    }

    /**
     * Deactivates the touch lock overlay, returning control to the user.
     */
    fun unlockTouches(): Boolean {
        isLockRequested = false
        if (activeInstance === this) activeInstance = null

        runOnMain {
            try {
                overlayView?.let { view ->
                    if (view.isAttachedToWindow) {
                        windowManager.removeView(view)
                    }
                }
            } catch (e: Exception) {
                Timber.e(e, "TouchLockManager: failed to remove overlay view")
            } finally {
                overlayView = null
                statusTextView = null
                cancelButton = null
                onCancelCallback = null
                isLocked = false
                emergencyTapCount = 0
                syntheticGestureActive = false
                suspendedLayout = null
                Timber.i("TouchLockManager: screen UNLOCKED — Frame 4 overlay removed")
            }
        }

        return true
    }

    /**
     * Alterna la bandera FLAG_NOT_TOUCHABLE para permitir que los gestos físicos
     * simulados (dispatchTap / dispatchSwipe) pasen a la app que está debajo sin
     * ser consumidos por el FrameLayout del overlay.
     */
    fun setPassthrough(enabled: Boolean) {
        runOnMain {
            val view = overlayView ?: return@runOnMain
            syntheticGestureActive = enabled
            cancelButton?.isEnabled = !enabled
            try {
                if (enabled && view.isAttachedToWindow) {
                    // Remove the input window, rather than relying on an asynchronous flag update.
                    suspendedLayout = view.layoutParams as? WindowManager.LayoutParams
                    windowManager.removeViewImmediate(view)
                } else if (!enabled && isLockRequested && !view.isAttachedToWindow) {
                    val params = suspendedLayout ?: return@runOnMain
                    windowManager.addView(view, params)
                    suspendedLayout = null
                }
                Timber.d("TouchLockManager: synthetic gesture passthrough=$enabled")
            } catch (error: Exception) {
                Timber.e(error, "TouchLockManager: failed to change gesture passthrough")
                throw error // Do not inject while the blocking window may still be attached.
            }
        }
    }

    /**
     * Updates the status message displayed on the active overlay.
     */
    fun updateStatusText(message: String) {
        currentStatusMessage = message
        runOnMain {
            statusTextView?.text = message
        }
    }

    private fun createOverlayView(): FrameLayout {
        val root = object : FrameLayout(context) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (syntheticGestureActive) return true
                if (ev.action == MotionEvent.ACTION_DOWN) handleEmergencyTap(ev.rawX, ev.rawY)
                super.dispatchTouchEvent(ev)
                return true
            }
        }.apply {
            background = GradientDrawable().apply {
                val primary = AuraPalette.scheme(context).primary
                setColor(AuraPalette.withAlpha(primary, 12))
                setStroke(dpToPx(4), primary)
            }
            // Keep both controls outside status/navigation bars on every screen size.
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                        insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                }
                insets
            }
        }
        val card = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpToPx(14), dpToPx(8), dpToPx(8), dpToPx(8))
            background = GradientDrawable().apply {
                setColor(AuraPalette.withAlpha(AuraPalette.INFO, 205))
                cornerRadius = dpToPx(20).toFloat()
            }
        }
        statusTextView = TextView(context).apply {
            text = currentStatusMessage
            textSize = 18f
            setTextColor(AuraPalette.ON_SEMANTIC)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        card.addView(statusTextView, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        cancelButton = android.widget.Button(context).apply {
            text = AuraTexts.CANCEL
            contentDescription = AuraTexts.CANCEL_TASK
            textSize = 18f
            setMinHeight(dpToPx(64))
            setAllCaps(false)
            setTextColor(AuraPalette.ON_SEMANTIC)
            backgroundTintList = android.content.res.ColorStateList.valueOf(AuraPalette.CANCEL)
            setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
            setOnClickListener { if (!syntheticGestureActive) onCancelCallback?.invoke() }
        }
        card.addView(cancelButton, android.widget.LinearLayout.LayoutParams(-2, -2).apply {
            leftMargin = dpToPx(10)
        })
        root.addView(card, FrameLayout.LayoutParams(-1, -2).apply {
            gravity = Gravity.TOP
            leftMargin = dpToPx(12)
            rightMargin = dpToPx(12)
            topMargin = dpToPx(80)
        })
        root.requestApplyInsets()
        return root
    }

    private fun handleEmergencyTap(x: Float, y: Float) {
        val screenWidth = context.resources.displayMetrics.widthPixels
        val isTopRightCorner = (x > screenWidth - dpToPx(120)) && (y < dpToPx(120))

        val now = System.currentTimeMillis()
        if (now - lastTapTime > 2000L) {
            emergencyTapCount = 0
        }
        lastTapTime = now

        if (isTopRightCorner) {
            emergencyTapCount++
            Timber.d("TouchLockManager: emergency tap $emergencyTapCount/5")
            if (emergencyTapCount >= 5) {
                Timber.w("TouchLockManager: EMERGENCY UNLOCK triggered by user")
                val cancel = onCancelCallback
                cancel?.invoke()
                unlockTouches()
            }
        }
    }

    private fun dpToPx(dp: Int): Int {
        val density = context.resources.displayMetrics.density
        return (dp * density).toInt()
    }
}
