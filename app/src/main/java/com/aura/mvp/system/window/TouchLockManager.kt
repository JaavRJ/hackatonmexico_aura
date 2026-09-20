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

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayView: FrameLayout? = null
    private var statusTextView: TextView? = null

    @Volatile
    var isLocked: Boolean = false
        private set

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
     * Activates the touch lock overlay.
     * All touch events will be intercepted and consumed.
     *
     * @param statusMessage Optional custom text to show on the indicator
     * @return true if the overlay was successfully created and shown
     */
    fun lockTouches(statusMessage: String = "AURA trabajando... por favor espera"): Boolean {
        if (!hasOverlayPermission()) {
            Timber.w("TouchLockManager: cannot lock touches — SYSTEM_ALERT_WINDOW permission missing")
            return false
        }

        if (isLocked) {
            updateStatusText(statusMessage)
            return true
        }

        mainHandler.post {
            try {
                if (overlayView == null) {
                    overlayView = createOverlayView()
                }

                updateStatusText(statusMessage)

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

                windowManager.addView(overlayView, params)
                isLocked = true
                Timber.i("TouchLockManager: screen LOCKED — overlay active")
            } catch (e: Exception) {
                Timber.e(e, "TouchLockManager: failed to add overlay view")
                isLocked = false
            }
        }

        return true
    }

    /**
     * Deactivates the touch lock overlay, returning control to the user.
     */
    fun unlockTouches(): Boolean {
        if (!isLocked) return true

        mainHandler.post {
            try {
                overlayView?.let { view ->
                    if (view.isAttachedToWindow) {
                        windowManager.removeView(view)
                    }
                }
                overlayView = null
                isLocked = false
                emergencyTapCount = 0
                Timber.i("TouchLockManager: screen UNLOCKED — overlay removed")
            } catch (e: Exception) {
                Timber.e(e, "TouchLockManager: failed to remove overlay view")
            }
        }

        return true
    }

    /**
     * Updates the status message displayed on the active overlay.
     */
    fun updateStatusText(message: String) {
        mainHandler.post {
            statusTextView?.text = message
        }
    }

    private fun createOverlayView(): FrameLayout {
        val root = FrameLayout(context).apply {
            // Visual feedback: 8dp cyan border around entire screen (Aura glow)
            val borderDrawable = GradientDrawable().apply {
                setColor(Color.argb(30, 0, 229, 255)) // Subtle transparent cyan tint
                setStroke(dpToPx(8), Color.rgb(0, 229, 255)) // 8dp vibrant cyan border
            }
            background = borderDrawable
        }

        // Senior-friendly top indicator banner
        val bannerContainer = FrameLayout(context).apply {
            val bannerBackground = GradientDrawable().apply {
                setColor(Color.rgb(10, 25, 47)) // Deep Navy (Aura Dark Theme)
                setStroke(dpToPx(2), Color.rgb(0, 229, 255))
                cornerRadius = dpToPx(16).toFloat()
            }
            background = bannerBackground
            setPadding(dpToPx(16), dpToPx(8), dpToPx(16), dpToPx(8))
        }

        statusTextView = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            text = "AURA navegando... por favor espera"
            gravity = Gravity.CENTER
        }
        bannerContainer.addView(statusTextView)

        val bannerParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = dpToPx(48) // Below status bar
        }
        root.addView(bannerContainer, bannerParams)

        // Intercept ALL touches and handle emergency unlock
        root.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                handleEmergencyTap(event.rawX, event.rawY)
            }
            true // Consume event: touch cannot reach underlying views
        }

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
