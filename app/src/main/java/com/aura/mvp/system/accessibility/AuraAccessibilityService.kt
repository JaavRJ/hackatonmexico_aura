package com.aura.mvp.system.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.ScrollDirection
import com.aura.mvp.system.window.TouchLockManager
import timber.log.Timber

/**
 * Core AccessibilityService for AURA.
 *
 * Responsibilities:
 * - Expose the accessibility tree of the current screen on demand
 * - Inject synthetic touches, text input, scroll and back gestures
 * - Report accessibility events for the Perception-Action loop
 * - Auto-suspend when sensitive apps (banking, payments) are detected
 *
 * This service is the foundation of AURA's ability to navigate
 * any app without prior integration.
 */
class AuraAccessibilityService : AccessibilityService() {

    companion object {
        private val _screenChanges = MutableSharedFlow<Long>(
            extraBufferCapacity = 64,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

        /**
         * Un tick (eventTime) por cada cambio de ventana/contenido/scroll de apps ajenas a AURA.
         * Alimenta a ScreenStabilizer. Se ignoran los eventos del propio paquete para que el overlay/banner
         * de AURA no impida que la pantalla se considere estable.
         */
        val screenChanges: SharedFlow<Long> = _screenChanges.asSharedFlow()

        /** Singleton reference so the orchestration layer can call into this service directly. */
        @Volatile
        var instance: AuraAccessibilityService? = null
            private set

        /**
         * Paquete de la última ventana de app en primer plano (sin AURA ni diálogos del sistema como
         * la barra de notificaciones). Lo usa el coordinador de respuestas para no mostrar la tarjeta
         * sobre la propia app de mensajería.
         */
        @Volatile
        var foregroundPackage: String? = null
            private set

        /**
         * Paquete de la app en primer plano, decidido ahora: la ventana de aplicación activa (sin
         * teclados ni AURA) y, si no hay, el último valor guardado.
         */
        fun currentForegroundPackage(): String? =
            runCatching { instance?.resolveForegroundPackage() }.getOrNull() ?: foregroundPackage

        /**
         * Whether AURA is currently in suspended mode due to a sensitive app being in the foreground.
         * While suspended, no gestures are dispatched and overlays are removed.
         */
        @Volatile
        var isSuspended: Boolean = false
            private set

        /**
         * Packages that trigger auto-suspend. These apps have anti-fraud detection that
         * flags accessibility services as potential banking trojans.
         *
         * AURA automatically removes its overlay and halts all agent activity the moment
         * any of these apps reach the foreground, restoring normal operation when the user leaves.
         */
        private val SENSITIVE_PACKAGES = setOf(
            // ── Bancos México ────────────────────────────────────────────
            "com.bancomer.mbanking",          // BBVA México
            "mx.bbva.bancomerdigital",        // BBVA Digital
            "mx.bbva.movil",                  // BBVA Móvil
            "com.nu.production",              // Nu / Nubank México
            "com.santander.app",              // Santander México
            "com.banamex.mobilebanking",      // Banamex / Citibanamex
            "com.citibank.mobile.mx",         // Citi México
            "com.hsbc.hsbcmexicoapp",         // HSBC México
            "mx.banorte.movil",               // Banorte Móvil
            "com.scotiabank.mobilebanking",   // Scotiabank México
            "mx.inbursa.banca",               // Inbursa
            "com.azteca.banco",               // Banco Azteca
            "mx.spin.app",                    // Spin by OXXO
            "com.unifin.unipay",              // Unifin
            // ── Fintech / Pagos México ────────────────────────────────────
            "com.clip.app",                   // Clip
            "com.mercadopago.wallet",         // Mercado Pago
            "mx.com.bitso.app",              // Bitso
            "com.kueski.android",             // Kueski
            "mx.conekta",                     // Conekta
            "com.kapital.mx",                 // Kapital
            // ── Bancos internacionales comunes en México ──────────────────
            "com.chase.sig.android",          // Chase
            "com.paypal.android.p2pmobile",   // PayPal
            // ── Gobierno / fiscal ─────────────────────────────────────────
            "mx.sat.app",                     // SAT Móvil
            "mx.gob.imss.imssdigital"         // IMSS Digital
        )

        /**
         * Specific system packages that appear as dialogs/overlays ON TOP of other apps
         * (biometric prompt, notification shade, lock screen) but are NOT navigable user apps.
         *
         * While AURA is suspended, events from THESE SPECIFIC packages are ignored so that a
         * fingerprint dialog over a banking app does not incorrectly trigger "left sensitive app".
         *
         * IMPORTANT: The home screen / Launcher is intentionally NOT here.
         * When the user navigates back to the home screen, the cooldown timer must start
         * so AURA reactivates after 8 seconds as normal.
         */
        private val SYSTEM_DIALOG_PACKAGES = setOf(
            "android",                       // Base system events (no real UI)
            "com.android.systemui",          // Status bar, biometric prompt, notification shade
            "com.android.keyguard",          // Lock screen overlay
            "com.android.server.telecom",    // Incoming call overlay
            "com.google.android.gms",        // Google Play Services (background)
            "com.google.android.gsf"         // Google Services Framework (background)
        )

        /**
         * Minimum time (ms) that must pass after detecting a sensitive package before
         * AURA considers itself safe to un-suspend. Prevents bouncing in/out of suspension
         * when the banking app briefly yields focus to a system dialog.
         */
        private const val SUSPENSION_COOLDOWN_MS = 8_000L
    }

    /** Timestamp of when the last suspension started. */
    private var suspendedSinceMs = 0L
    private val mainHandler = Handler(Looper.getMainLooper())
    private val resumeAfterCooldown = Runnable {
        val roots = getScreenRoots()
        try {
            val pkg = roots.firstOrNull()?.packageName?.toString()
            if (pkg != null && pkg !in SENSITIVE_PACKAGES && pkg !in SYSTEM_DIALOG_PACKAGES) {
                isSuspended = false
            }
        } finally { roots.forEach { it.recycle() } }
    }

    /** Manages the touch-lock overlay; lazily initialized when needed for suspend/resume. */
    private var touchLockManager: TouchLockManager? = null

    /** Al apagar o bloquear la pantalla se olvida la app en primer plano (puede ser la de antes). */
    private val screenReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
            foregroundPackage = null
        }
    }

    /** Paquetes de los teclados instalados: su ventana nunca cuenta como app en primer plano. */
    private fun imePackages(): Set<String> = try {
        val imm = getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        imm?.enabledInputMethodList?.map { it.packageName }?.toSet().orEmpty()
    } catch (e: Exception) {
        emptySet()
    }

    /** Ventana de aplicación activa (o con foco), sin AURA ni teclados. null si no se puede saber. */
    internal fun resolveForegroundPackage(): String? {
        val ime = imePackages()
        val apps = windows.filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
        val window = apps.firstOrNull { it.isActive } ?: apps.firstOrNull { it.isFocused } ?: return null
        val root = window.root ?: return null
        return try {
            root.packageName?.toString()?.takeIf { it != packageName && it !in ime }
        } finally {
            @Suppress("DEPRECATION") root.recycle()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        try {
            val filter = android.content.IntentFilter().apply {
                addAction(android.content.Intent.ACTION_SCREEN_OFF)
                addAction(android.content.Intent.ACTION_USER_PRESENT)
            }
            registerReceiver(screenReceiver, filter)
        } catch (e: Exception) {
            Timber.w("AuraAccessibilityService: no se pudo registrar el receptor de pantalla")
        }
        isSuspended = false
        touchLockManager = TouchLockManager(this)
        Timber.i("AuraAccessibilityService connected — agent is ready")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED ->
                if (event.packageName != packageName) _screenChanges.tryEmit(event.eventTime)
        }

        // Only react to foreground app changes
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val pkg = event.packageName?.toString() ?: return

        // Ignore events from AURA itself
        if (pkg == packageName) return

        val isSensitive = pkg in SENSITIVE_PACKAGES
        val isSystemDialog = pkg in SYSTEM_DIALOG_PACKAGES
        if (!isSystemDialog && pkg !in imePackages() && isApplicationWindow(event)) foregroundPackage = pkg

        when {
            // ── Case 1: a sensitive app came to the foreground ──────────────
            isSensitive -> {
                mainHandler.removeCallbacks(resumeAfterCooldown)
                if (!isSuspended) {
                    isSuspended = true
                    suspendedSinceMs = System.currentTimeMillis()
                    TouchLockManager.activeInstance?.unlockTouches()
                    Timber.w("AuraAccessibilityService: sensitive app detected ('$pkg') — auto-suspending AURA")
                    Timber.i("AuraAccessibilityService: overlay removed, gestures halted for '$pkg'")
                } else {
                    // Refresh the cooldown timer — still inside a banking context
                    suspendedSinceMs = System.currentTimeMillis()
                }
            }

            // ── Case 2: suspended and a system dialog appeared ──────────────
            // Example: biometric prompt, notification shade, keyguard over the bank app.
            // Ignore completely — do NOT change suspension state.
            // NOTE: The home screen / launcher is NOT a system dialog, so it falls to Case 3.
            isSuspended && isSystemDialog -> {
                Timber.d("AuraAccessibilityService: system dialog '$pkg' ignored during suspension")
            }

            // ── Case 3: suspended, real navigable app or home screen appeared ─
            isSuspended && !isSystemDialog -> {
                val elapsed = System.currentTimeMillis() - suspendedSinceMs
                if (elapsed >= SUSPENSION_COOLDOWN_MS) {
                    isSuspended = false
                    Timber.i("AuraAccessibilityService: left sensitive app context (after ${elapsed}ms), AURA is active again — app: '$pkg'")
                } else {
                    mainHandler.removeCallbacks(resumeAfterCooldown)
                    mainHandler.postDelayed(resumeAfterCooldown, SUSPENSION_COOLDOWN_MS - elapsed)
                    Timber.d("AuraAccessibilityService: cooldown not elapsed yet (${elapsed}ms / ${SUSPENSION_COOLDOWN_MS}ms) for '$pkg'")
                }
            }
        }
    }

    /** false solo si se sabe que el evento viene de una ventana que no es de aplicación. */
    private fun isApplicationWindow(event: AccessibilityEvent): Boolean {
        val source = event.source ?: return true
        return try {
            val type = source.window?.type
            type == null || type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION
        } finally {
            @Suppress("DEPRECATION") source.recycle()
        }
    }

    override fun onInterrupt() {
        Timber.w("AuraAccessibilityService interrupted")
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        isSuspended = false
        foregroundPackage = null
        try { unregisterReceiver(screenReceiver) } catch (e: Exception) { /* no estaba registrado */ }
        TouchLockManager.activeInstance?.unlockTouches()
        touchLockManager?.unlockTouches()
        touchLockManager = null
        instance = null
        Timber.i("AuraAccessibilityService destroyed")
        super.onDestroy()
    }

    // ── Perception ──────────────────────────────────────────────────

    /** Excludes the keyboard, AURA overlays and background applications. */
    fun getScreenRoots(): List<AccessibilityNodeInfo> {
        val candidates = windows
            .filter { (it.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM || it.isFocused || it.isActive) &&
                it.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                it.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
            .sortedWith(compareByDescending<android.view.accessibility.AccessibilityWindowInfo> { it.isActive }
                .thenByDescending { it.isFocused }.thenByDescending { it.layer })
            .mapNotNull { it.root }
        val active = rootInActiveWindow
        val activePackage = ScreenPackagePicker.pick(
            activeRootPackage = active?.packageName?.toString(),
            activeInCandidates = active != null && candidates.any { it.windowId == active.windowId },
            candidatePackages = candidates.map { it.packageName?.toString() },
            ownPackage = packageName
        )
        val result = candidates.filter {
            val keep = it.packageName?.toString() == activePackage && activePackage != null
            if (!keep) it.recycle()
            keep
        }.toMutableList()
        if (active != null) {
            if (activePackage != null && active.packageName?.toString() == activePackage && result.none { it.windowId == active.windowId }) {
                result.add(0, active)
            } else active.recycle()
        }
        return result
    }

    /** Captures and releases all roots; no node objects survive the snapshot. */
    fun captureScreenState(): ScreenState {
        val roots = getScreenRoots()
        return try { ScreenTreeSerializer().serialize(roots) }
        finally { roots.forEach { it.recycle() } }
    }

    fun getScreenRoot(): AccessibilityNodeInfo? {
        val roots = getScreenRoots()
        val chosen = roots.firstOrNull { hasUsableContent(it) } ?: roots.firstOrNull()
        roots.filter { it !== chosen }.forEach { it.recycle() }
        return chosen
    }

    private fun hasUsableContent(node: AccessibilityNodeInfo): Boolean {
        return countUsableNodes(node, 0) >= 1
    }

    private fun countUsableNodes(node: AccessibilityNodeInfo, depth: Int): Int {
        if (depth > 6) return 0
        var count = 0
        val isInteractive = node.isClickable || node.isEditable || node.isScrollable
        val hasText = !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank()
        if (isInteractive || hasText) {
            count++
            if (count >= 3) return count
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            count += countUsableNodes(child, depth + 1)
            child.recycle()
            if (count >= 3) return count
        }
        return count
    }

    // ── Action primitives ───────────────────────────────────────────

    /**
     * Performs a click action on the given node.
     * Walks up the tree if the node itself is not clickable.
     */
    fun tapNode(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(node)
        try {
            while (current != null) {
                if (current.isClickable && current.isEnabled) {
                    return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                val parent = current.parent
                current.recycle()
                current = parent
            }
            return false
        } finally { current?.recycle() }
    }

    /**
     * Sets text on an editable node (or finds an editable child, or finds the active screen's editable field).
     */
    fun typeText(
        node: AccessibilityNodeInfo,
        text: String
    ): Boolean {
        // Never redirect a mistaken target to another editable field or overwrite the clipboard.
        if (!node.isEditable || !node.isEnabled) return false
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val arguments = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val applied = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
        if (!applied) Timber.w("typeText: ACTION_SET_TEXT rejected; field=%s focused=%s", node.viewIdResourceName, node.isFocused)
        return applied
    }

    /**
     * Scrolls the given scrollable node in the specified direction.
     */
    fun scrollNode(node: AccessibilityNodeInfo, forward: Boolean): Boolean {
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        val result = node.performAction(action)
        Timber.d("scrollNode: ${if (forward) "forward" else "backward"} → $result")
        return result
    }

    /**
     * Performs the system back gesture.
     */
    fun goBack(): Boolean {
        val result = performGlobalAction(GLOBAL_ACTION_BACK)
        Timber.d("goBack → $result")
        return result
    }

    /**
     * Pulls down the system notifications panel.
     */
    fun openNotifications(): Boolean {
        val result = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        Timber.d("openNotifications → $result")
        return result
    }

    /**
     * Pulls down the quick settings panel.
     */
    fun openQuickSettings(): Boolean {
        val result = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        Timber.d("openQuickSettings → $result")
        return result
    }

    /**
     * Navigates to the Home screen.
     */
    fun goHome(): Boolean {
        val result = performGlobalAction(GLOBAL_ACTION_HOME)
        Timber.d("goHome → $result")
        return result
    }

    // ── Gestures via dispatchGesture (Coordinates / Vision fallback) ──

    /**
     * Injects a physical tap gesture at the specified screen coordinates.
     * Essential for vision-based fallback or when accessibility nodes don't respond to ACTION_CLICK.
     */
    private class PendingGesture(
        val result: CompletableDeferred<Boolean>,
        val lock: TouchLockManager?,
        val start: Runnable
    )
    private var pendingGesture: PendingGesture? = null

    /** The navigation loop waits for completion, not merely dispatchGesture acceptance. */
    suspend fun awaitPendingGesture(): Boolean? {
        val pending = pendingGesture ?: return null
        return try {
            withTimeoutOrNull(3_000L) { pending.result.await() } ?: false
        } finally {
            mainHandler.removeCallbacks(pending.start)
            if (!pending.result.isCompleted) pending.result.cancel()
            runCatching { pending.lock?.setPassthrough(false) }
            TouchLockManager.notifyGesture(false)
            if (pendingGesture === pending) pendingGesture = null
        }
    }

    private fun submitGesture(gesture: GestureDescription): Boolean {
        if (pendingGesture != null) return false
        val lock = TouchLockManager.activeInstance
        val result = CompletableDeferred<Boolean>()
        // Primero la ventana del modo Simple (intocable), luego el bloqueo; si algo falla se restaura todo.
        TouchLockManager.notifyGesture(true)
        try { lock?.setPassthrough(true) }
        catch (error: Exception) {
            runCatching { lock?.setPassthrough(false) }
            TouchLockManager.notifyGesture(false)
            return false
        }
        fun complete(success: Boolean) {
            if (result.isCompleted) return
            runCatching { lock?.setPassthrough(false) }
            TouchLockManager.notifyGesture(false)
            result.complete(success)
        }
        val start = Runnable {
            if (result.isCompleted) return@Runnable
            if (isSuspended) { complete(false); return@Runnable }
            try {
                val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(description: GestureDescription?) { complete(true) }
                    override fun onCancelled(description: GestureDescription?) { complete(false) }
                }, mainHandler)
                if (!accepted) complete(false)
            } catch (error: Exception) {
                Timber.w(error, "Gesture dispatch failed")
                complete(false)
            }
        }
        pendingGesture = PendingGesture(result, lock, start)
        // Give WindowManager time to withdraw the overlay's input surface before injecting.
        // Con la ventana del modo Simple puesta, además hay que esperar a que se aplique NOT_TOUCHABLE.
        mainHandler.postDelayed(start, if (TouchLockManager.passthroughListener != null) 250L else 120L)
        return true
    }

    fun dispatchTap(x: Float, y: Float, durationMs: Long = 80L): Boolean {
        val path = Path().apply { moveTo(x, y) }
        Timber.d("dispatchTap at ($x, $y)")
        return submitGesture(GestureDescription.Builder().addStroke(
            GestureDescription.StrokeDescription(path, 0, durationMs)).build())
    }

    fun dispatchSwipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 300L): Boolean {
        val path = Path().apply { moveTo(startX, startY); lineTo(endX, endY) }
        return submitGesture(GestureDescription.Builder().addStroke(
            GestureDescription.StrokeDescription(path, 0, durationMs)).build())
    }

    /**
     * Executes a navigation [AgentAction] directly against the active screen.
     * Uses [screenState] when available to resolve precise spatial coordinates.
     */
    fun executeAction(
        action: com.aura.mvp.orchestration.agent.AgentAction,
        screenState: com.aura.mvp.system.accessibility.ScreenState? = null,
        relocate: Boolean = false
    ): Boolean {
        // Safety guard: never dispatch gestures while a sensitive app is in the foreground
        if (isSuspended) {
            Timber.w("executeAction: AURA is suspended (sensitive app in foreground) — action blocked: ${action::class.simpleName}")
            return false
        }

        return when (action) {
            is com.aura.mvp.orchestration.agent.AgentAction.TapElement -> {
                // If coordinates explicitly provided, dispatch physical tap directly
                if (action.x != null && action.y != null) {
                    Timber.d("executeAction: dispatching tap at coordinates (${action.x}, ${action.y})")
                    return dispatchTap(action.x, action.y)
                }

                val target = screenState?.resolveNode(action.elementId) ?: return false
                val node = resolveLiveNode(target, screenState.activePackage, relocate, screenState.nodes) ?: return false
                try {
                    if (!node.isEnabled) false
                    else if (tapNode(node)) true
                    else {
                        val b = Rect().also { node.getBoundsInScreen(it) }
                        dispatchTap(b.centerX().toFloat(), b.centerY().toFloat())
                    }
                } finally { node.recycle() }
            }

            is com.aura.mvp.orchestration.agent.AgentAction.TypeText -> {
                val target = screenState?.resolveNode(action.elementId) ?: return false
                if (!target.isEditable || !target.isEnabled) return false
                val node = resolveLiveNode(target, screenState.activePackage) ?: return false
                try { typeText(node, action.text) }
                finally { node.recycle() }
            }

            is com.aura.mvp.orchestration.agent.AgentAction.Scroll -> {
                val target = if (action.elementId != null) screenState?.resolveNode(action.elementId)
                    else screenState?.nodes?.firstOrNull { it.isScrollable && it.isEnabled }
                if (action.elementId != null && target == null) return false
                val node = target?.let { resolveLiveNode(it, screenState?.activePackage) }
                if (target != null && node == null) return false
                try {
                    if (node != null && action.direction in listOf(ScrollDirection.UP, ScrollDirection.DOWN) &&
                        scrollNode(node, action.direction == ScrollDirection.DOWN)) return true
                    val metrics = resources.displayMetrics
                    val b = if (node != null) Rect().also { node.getBoundsInScreen(it) }
                        else Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
                    val x = b.centerX().toFloat()
                    val y = b.centerY().toFloat()
                    val dy = b.height() * 0.3f
                    val dx = b.width() * 0.3f
                    when (action.direction) {
                        ScrollDirection.UP -> dispatchSwipe(x, y - dy, x, y + dy)
                        ScrollDirection.DOWN -> dispatchSwipe(x, y + dy, x, y - dy)
                        ScrollDirection.LEFT -> dispatchSwipe(x - dx, y, x + dx, y)
                        ScrollDirection.RIGHT -> dispatchSwipe(x + dx, y, x - dx, y)
                    }
                } finally { node?.recycle() }
            }

            is com.aura.mvp.orchestration.agent.AgentAction.GoBack -> {
                goBack()
            }

            is com.aura.mvp.orchestration.agent.AgentAction.OpenNotifications -> {
                openNotifications()
            }

            is com.aura.mvp.orchestration.agent.AgentAction.OpenQuickSettings -> {
                openQuickSettings()
            }

            is com.aura.mvp.orchestration.agent.AgentAction.GoHome -> {
                goHome()
            }

            is com.aura.mvp.orchestration.agent.AgentAction.ToggleSystemSetting -> {
                val settingsManager = com.aura.mvp.system.settings.SystemSettingsManager(this)
                settingsManager.toggleSetting(action.setting, action.state)
            }

            is com.aura.mvp.orchestration.agent.AgentAction.DiagnoseAndLaunchApp -> {
                val launcher = com.aura.mvp.system.intents.AppLauncher(this)
                val result = launcher.launchApp(action.appName)
                Timber.i("executeAction: DiagnoseAndLaunchApp result = $result")
                result is com.aura.mvp.system.intents.AppLaunchResult.Launched ||
                        result is com.aura.mvp.system.intents.AppLaunchResult.RedirectedToStore
            }

            is com.aura.mvp.orchestration.agent.AgentAction.GoalReached -> {
                Timber.i("executeAction: GoalReached summary='${action.summary}'")
                true
            }

            is com.aura.mvp.orchestration.agent.AgentAction.RequestClarification -> {
                Timber.i("executeAction: RequestClarification message='${action.message}'")
                true
            }
        }
    }

    /**
     * Toque «real» para cuando ACTION_CLICK no cambió nada (p. ej. un campo de Instagram): si el nodo es
     * editable le pide foco y clic, y siempre despacha un toque físico en el centro de sus límites.
     * Quien llama espera el gesto con [awaitPendingGesture] (null = no hubo gesto). Reubica el nodo si se movió.
     */
    fun tapNodeAsGesture(target: ScreenNode, state: ScreenState): Boolean {
        if (isSuspended) return false
        val node = resolveLiveNode(target, state.activePackage, relocate = true, original = state.nodes) ?: return false
        try {
            if (!node.isEnabled) return false
            if (target.isEditable) {
                // Solo foco; si no hay foco, el gesto (nunca clic + gesto: sería doble clic).
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                node.refresh()
                if (node.isFocused) return true
            }
            val b = Rect().also { node.getBoundsInScreen(it) }
            if (b.isEmpty) return false
            return dispatchTap(b.centerX().toFloat(), b.centerY().toFloat())
        } finally { node.recycle() }
    }

    /**
     * Resolve the original window/path and reject nodes changed while the LLM was thinking.
     * Con [relocate] (modo Simple), si el nodo se movió lo vuelve a buscar por atributos y solo lo da si es único.
     */
    private fun resolveLiveNode(target: ScreenNode, expectedPackage: String?, relocate: Boolean = false, original: List<ScreenNode> = emptyList()): AccessibilityNodeInfo? {
        resolveLiveNodeExact(target, expectedPackage)?.let { return it }
        if (!relocate) return null
        return relocateLiveNode(target, expectedPackage, original)
    }

    private fun relocateLiveNode(target: ScreenNode, expectedPackage: String?, original: List<ScreenNode>): AccessibilityNodeInfo? {
        val roots = getScreenRoots()
        try {
            val usable = roots.filter { it.packageName?.toString() == expectedPackage }
            val fresh = ScreenTreeSerializer().serialize(usable)
            val picked = NodeRelocator.find(target, fresh.nodes, original) ?: run {
                Timber.w("resolveLiveNode: no se pudo reubicar el nodo")
                return null
            }
            val root = usable.firstOrNull { it.windowId == picked.windowId } ?: return null
            var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(root)
            try {
                for (index in picked.treePath) {
                    val parent = current ?: return null
                    if (index < 0 || index >= parent.childCount) return null
                    val child = parent.getChild(index)
                    current = null
                    parent.recycle()
                    current = child ?: return null
                }
                val node = current ?: return null
                current = null // ownership transferred to caller
                Timber.i("resolveLiveNode: nodo reubicado por atributos")
                return node
            } catch (e: IndexOutOfBoundsException) {
                return null
            } catch (e: IllegalStateException) {
                return null
            } finally { current?.recycle() }
        } finally { roots.forEach { it.recycle() } }
    }

    private fun resolveLiveNodeExact(target: ScreenNode, expectedPackage: String?): AccessibilityNodeInfo? {
        val roots = getScreenRoots()
        try {
            val root = roots.firstOrNull {
                it.windowId == target.windowId && it.packageName?.toString() == expectedPackage
            } ?: return null
            var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(root)
            try {
                for (index in target.treePath) {
                    val parent = current ?: return null
                    // The tree may have shrunk since the snapshot was taken.
                    if (index < 0 || index >= parent.childCount) {
                        Timber.w("resolveLiveNode: stale path index=$index childCount=${parent.childCount}")
                        return null
                    }
                    val child = parent.getChild(index)
                    current = null
                    parent.recycle()
                    current = child ?: return null
                }
                val node = current ?: return null
                val fresh = ScreenTreeSerializer().serialize(node).nodes.firstOrNull()
                if (fresh != null && target.matchesControl(fresh)) {
                    current = null // ownership transferred to caller
                    return node
                }
                Timber.w("resolveLiveNode: target identity changed; resource=%s editable=%s boundsChanged=%s", target.viewIdResourceName,
                    target.isEditable, fresh?.bounds != target.bounds)
                return null
            } catch (e: IndexOutOfBoundsException) {
                // childCount can still change between the check and getChild() (race with the UI thread).
                Timber.w(e, "resolveLiveNode: view tree changed during resolution")
                return null
            } catch (e: IllegalStateException) {
                Timber.w(e, "resolveLiveNode: node no longer valid")
                return null
            } finally {
                current?.recycle()
            }
        } finally { roots.forEach { it.recycle() } }
    }
}
