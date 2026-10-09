package com.aura.mvp.system.window

import android.content.Context
import android.content.Intent
import android.graphics.Color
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
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayView: FrameLayout? = null
    private var statusTextView: TextView? = null
    private var cancelButton: TextView? = null
    private var onCancelCallback: (() -> Unit)? = null
    private var currentStatusMessage: String = "AURA trabajando... por favor espera"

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
        statusMessage: String = "AURA trabajando... por favor espera",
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
            if (!view.isAttachedToWindow) return@runOnMain
            val params = view.layoutParams as? WindowManager.LayoutParams ?: return@runOnMain
            if (enabled) {
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            } else {
                params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            }
            try {
                windowManager.updateViewLayout(view, params)
                Timber.d("TouchLockManager: setPassthrough($enabled)")
            } catch (e: Exception) {
                Timber.e(e, "TouchLockManager: failed to update passthrough flag")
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
        // Custom FrameLayout that routes touches:
        // - Touches on children (like the Cancel button) are handled normally
        // - Touches elsewhere on screen are consumed (locking the device)
        val root = object : FrameLayout(context) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (ev.action == MotionEvent.ACTION_DOWN) {
                    handleEmergencyTap(ev.rawX, ev.rawY)
                }
                val handledByChild = super.dispatchTouchEvent(ev)
                if (handledByChild) {
                    return true
                }
                return true // Consume touch: underlying views receive nothing
            }
        }.apply {
            // Visual feedback: 8dp cyan border around entire screen (Aura glow - Frame 4)
            val borderDrawable = GradientDrawable().apply {
                setColor(Color.argb(20, 0, 229, 255)) // Subtle transparent cyan tint
                setStroke(dpToPx(8), Color.rgb(0, 229, 255)) // 8dp vibrant cyan border
            }
            background = borderDrawable
        }

        // Frame 4 top banner container (single unified pill)
        val bannerContainer = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val bannerBackground = GradientDrawable().apply {
                setColor(Color.rgb(10, 25, 47)) // Deep Navy (Aura Dark Theme)
                setStroke(dpToPx(2), Color.rgb(0, 229, 255))
                cornerRadius = dpToPx(24).toFloat()
            }
            background = bannerBackground
            setPadding(dpToPx(16), dpToPx(8), dpToPx(16), dpToPx(8))
        }

        val iconView = TextView(context).apply {
            text = "⚙️ "
            textSize = 15f
            gravity = Gravity.CENTER
        }
        bannerContainer.addView(iconView)

        statusTextView = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            text = currentStatusMessage
            gravity = Gravity.CENTER_VERTICAL
        }
        bannerContainer.addView(statusTextView)

        cancelButton = TextView(context).apply {
            text = " (× Cancelar)"
            setTextColor(Color.rgb(128, 222, 234)) // Cyan accent
            textSize = 14f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpToPx(8), dpToPx(4), dpToPx(4), dpToPx(4))
            isClickable = true
            setOnClickListener {
                Timber.i("TouchLockManager: cancel button clicked")
                onCancelCallback?.invoke()
            }
        }
        bannerContainer.addView(cancelButton)

        val bannerParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = dpToPx(48) // Below status bar
        }
        root.addView(bannerContainer, bannerParams)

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
                unlockTouches()
            }
        }
    }

    private fun dpToPx(dp: Int): Int {
        val density = context.resources.displayMetrics.density
        return (dp * density).toInt()
    }
}
