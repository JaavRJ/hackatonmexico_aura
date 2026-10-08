package com.aura.mvp.system.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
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
        /** Singleton reference so the orchestration layer can call into this service directly. */
        @Volatile
        var instance: AuraAccessibilityService? = null
            private set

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

    /** Manages the touch-lock overlay; lazily initialized when needed for suspend/resume. */
    private var touchLockManager: TouchLockManager? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        touchLockManager = TouchLockManager(this)
        Timber.i("AuraAccessibilityService connected — agent is ready")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        // Only react to foreground app changes
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val pkg = event.packageName?.toString() ?: return

        // Ignore events from AURA itself
        if (pkg == packageName) return

        val isSensitive = pkg in SENSITIVE_PACKAGES
        val isSystemDialog = pkg in SYSTEM_DIALOG_PACKAGES

        when {
            // ── Case 1: a sensitive app came to the foreground ──────────────
            isSensitive -> {
                if (!isSuspended) {
                    isSuspended = true
                    suspendedSinceMs = System.currentTimeMillis()
                    touchLockManager?.unlockTouches()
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
                    Timber.d("AuraAccessibilityService: cooldown not elapsed yet (${elapsed}ms / ${SUSPENSION_COOLDOWN_MS}ms) for '$pkg'")
                }
            }
        }
    }

    override fun onInterrupt() {
        Timber.w("AuraAccessibilityService interrupted")
    }

    override fun onDestroy() {
        touchLockManager?.unlockTouches()
        touchLockManager = null
        instance = null
        Timber.i("AuraAccessibilityService destroyed")
        super.onDestroy()
    }

    // ── Perception ──────────────────────────────────────────────────

    /**
     * Returns the root [AccessibilityNodeInfo] of the currently active window,
     * or null if the tree is unavailable.
     */
    /**
     * Returns the root [AccessibilityNodeInfo] of the currently active window,
     * or null if the tree is unavailable.
     */
    /**
     * Devuelve las raíces de accesibilidad de todas las ventanas relevantes de la aplicación
     * en primer plano, ordenadas por prioridad (capa superior / diálogos y popups primero).
     */
    fun getScreenRoots(): List<AccessibilityNodeInfo> {
        val result = mutableListOf<AccessibilityNodeInfo>()
        try {
            val appWindows = windows.filter { w ->
                val r = w.root
                val pkg = r?.packageName?.toString() ?: ""
                pkg.isNotEmpty() && pkg != packageName && 
                w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
            }

            // Ordenamos ventanas:
            // 1. Con foco de accesibilidad / input
            // 2. Activas
            // 3. Capa superior (layer más alto = más al frente / diálogos sobre la actividad base)
            val sortedWindows = appWindows.sortedWith(
                compareByDescending<android.view.accessibility.AccessibilityWindowInfo> { it.isFocused }
                    .thenByDescending { it.isActive }
                    .thenByDescending { it.layer }
            )

            for (w in sortedWindows) {
                w.root?.let { result.add(it) }
            }
        } catch (e: Exception) {
            Timber.w(e, "getScreenRoots: error al obtener ventanas")
        }

        // Si rootInActiveWindow no está en la lista y pertenece a la app externa, lo añadimos
        val active = rootInActiveWindow
        if (active != null && active.packageName?.toString() != packageName) {
            if (!result.any { it == active }) {
                result.add(0, active)
            }
        }

        return result
    }

    /**
     * Returns the root [AccessibilityNodeInfo] of the currently active/topmost window with content,
     * or null if the tree is unavailable.
     */
    fun getScreenRoot(): AccessibilityNodeInfo? {
        val roots = getScreenRoots()
        // Buscamos la primera ventana que tenga contenido interactivo o texto
        for (r in roots) {
            if (hasUsableContent(r)) return r
        }
        return roots.firstOrNull() ?: rootInActiveWindow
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

    /**
     * Finds a node in the tree matching the given [targetNodeId] assigned by [ScreenTreeSerializer].
     * Traverses in the same deterministic order as [ScreenTreeSerializer], or searches by viewId.
     */
    fun findNodeById(root: AccessibilityNodeInfo, targetNodeId: String): AccessibilityNodeInfo? {
        val targetIndex = targetNodeId.removePrefix("n").toIntOrNull()
        if (targetIndex != null) {
            val found = searchNodeByIndex(root, targetIndex, IntArray(1) { 0 })
            if (found != null) return found
        }
        return findNodeByViewId(root, targetNodeId)
    }

    private fun findNodeByViewId(root: AccessibilityNodeInfo, viewId: String): AccessibilityNodeInfo? {
        val directList = root.findAccessibilityNodeInfosByViewId(viewId)
        if (!directList.isNullOrEmpty()) return directList.first()

        val pkg = root.packageName?.toString() ?: ""
        if (pkg.isNotEmpty() && !viewId.contains(":id/")) {
            val fullId = "$pkg:id/$viewId"
            val fullList = root.findAccessibilityNodeInfosByViewId(fullId)
            if (!fullList.isNullOrEmpty()) return fullList.first()
        }
        return null
    }


    private fun isRelevantNode(node: AccessibilityNodeInfo): Boolean {
        val bounds = android.graphics.Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.width() <= 0 || bounds.height() <= 0) return false
        if (bounds.bottom <= 0 || bounds.right <= 0) return false
        val isClickableOrEditable = node.isClickable || node.isEditable
        val hasText = !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank()
        return isClickableOrEditable || hasText
    }

    private fun hasInteractiveDescendants(node: AccessibilityNodeInfo): Boolean {
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val isInteractive = child.isClickable || child.isEditable || child.isScrollable
            val hasMore = if (!isInteractive) hasInteractiveDescendants(child) else true
            child.recycle()
            if (isInteractive || hasMore) return true
        }
        return false
    }

    private fun searchNodeByIndex(
        node: AccessibilityNodeInfo,
        targetIndex: Int,
        counter: IntArray
    ): AccessibilityNodeInfo? {
        val isRelevant = isRelevantNode(node)
        if (isRelevant) {
            if (counter[0] == targetIndex) {
                return node
            }
            counter[0]++

            if ((node.isClickable || node.isEditable) && !hasInteractiveDescendants(node)) {
                return null
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = searchNodeByIndex(child, targetIndex, counter)
            if (found != null) return found
            child.recycle()
        }

        return null
    }

    // ── Action primitives ───────────────────────────────────────────

    /**
     * Performs a click action on the given node.
     * Walks up the tree if the node itself is not clickable.
     */
    fun tapNode(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable) {
                val result = current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                Timber.d("tapNode: clicked '${node.text ?: node.contentDescription}' → $result")
                return result
            }
            current = current.parent
        }
        Timber.w("tapNode: no clickable ancestor found for '${node.text ?: node.contentDescription}'")
        return false
    }

    /**
     * Sets text on an editable node (or finds an editable child, or finds the active screen's editable field).
     */
    fun typeText(
        node: AccessibilityNodeInfo,
        text: String,
        root: AccessibilityNodeInfo? = null
    ): Boolean {
        var targetNode: AccessibilityNodeInfo = node
        if (!targetNode.isEditable) {
            val editableChild = findEditableChild(node)
            if (editableChild != null) {
                targetNode = editableChild
            }
        }

        // Si el nodo seleccionado por el LLM no era editable (ej: burbuja de mensaje seleccionada por error),
        // buscamos el campo editable principal de la pantalla actual (ej: compositor de chat)
        if (!targetNode.isEditable && root != null) {
            val screenEditable = findFirstEditableNode(root)
            if (screenEditable != null) {
                Timber.i("typeText: nodo no era editable; redirigiendo al campo editable de pantalla: '${screenEditable.className}' (${screenEditable.viewIdResourceName})")
                targetNode = screenEditable
            }
        }

        targetNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val arguments = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        var result = targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
        if (!result) {
            // Reintento: tocar primero para ganar foco del teclado y reintentar
            val tapped = tapNode(targetNode)
            if (!tapped) {
                val bounds = android.graphics.Rect()
                targetNode.getBoundsInScreen(bounds)
                if (bounds.width() > 0 && bounds.height() > 0) {
                    dispatchTap(bounds.centerX().toFloat(), bounds.centerY().toFloat())
                }
            }
            try {
                Thread.sleep(200)
            } catch (_: InterruptedException) {}
            result = targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
            if (!result) {
                val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (focused != null && focused.isEditable) {
                    result = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
                    focused.recycle()
                }
            }

            // Fallback universal: Copiar al portapapeles y pegar con ACTION_PASTE
            if (!result) {
                try {
                    val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    val clip = android.content.ClipData.newPlainText("aura_text", text)
                    clipboard?.setPrimaryClip(clip)
                    result = targetNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                    Timber.d("typeText: intento con ACTION_PASTE → $result")
                } catch (e: Exception) {
                    Timber.w(e, "typeText: error en fallback ACTION_PASTE")
                }
            }
        }
        Timber.d("typeText: set '$text' → $result")
        return result
    }

    private fun findFirstEditableNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findFirstEditableNode(child)
            if (found != null) return found
            child.recycle()
        }
        return null
    }

    private fun findEditableChild(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (child.isEditable) return child
            val nested = findEditableChild(child)
            if (nested != null) return nested
            child.recycle()
        }
        return null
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
    fun dispatchTap(x: Float, y: Float, durationMs: Long = 80L): Boolean {
        TouchLockManager.activeInstance?.setPassthrough(true)

        val path = android.graphics.Path().apply {
            moveTo(x, y)
        }
        val stroke = android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, durationMs)
        val gesture = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(stroke)
            .build()

        Timber.d("dispatchTap at ($x, $y)")
        return dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: android.accessibilityservice.GestureDescription?) {
                Timber.d("dispatchTap: gesture completed at ($x, $y)")
                TouchLockManager.activeInstance?.setPassthrough(false)
            }
            override fun onCancelled(gestureDescription: android.accessibilityservice.GestureDescription?) {
                Timber.w("dispatchTap: gesture cancelled at ($x, $y)")
                TouchLockManager.activeInstance?.setPassthrough(false)
            }
        }, null)
    }

    /**
     * Injects a swipe gesture on screen from (startX, startY) to (endX, endY).
     */
    fun dispatchSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long = 300L
    ): Boolean {
        TouchLockManager.activeInstance?.setPassthrough(true)

        val path = android.graphics.Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, durationMs)
        val gesture = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(stroke)
            .build()

        Timber.d("dispatchSwipe from ($startX, $startY) to ($endX, $endY)")
        return dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: android.accessibilityservice.GestureDescription?) {
                Timber.d("dispatchSwipe: gesture completed")
                TouchLockManager.activeInstance?.setPassthrough(false)
            }
            override fun onCancelled(gestureDescription: android.accessibilityservice.GestureDescription?) {
                Timber.w("dispatchSwipe: gesture cancelled")
                TouchLockManager.activeInstance?.setPassthrough(false)
            }
        }, null)
    }

    /**
     * Executes a navigation [AgentAction] directly against the active screen.
     * Uses [screenState] when available to resolve precise spatial coordinates.
     */
    fun executeAction(
        action: com.aura.mvp.orchestration.agent.AgentAction,
        screenState: com.aura.mvp.system.accessibility.ScreenState? = null
    ): Boolean {
        // Safety guard: never dispatch gestures while a sensitive app is in the foreground
        if (isSuspended) {
            Timber.w("executeAction: AURA is suspended (sensitive app in foreground) — action blocked: ${action::class.simpleName}")
            return false
        }

        val root = getScreenRoot()

        return when (action) {
            is com.aura.mvp.orchestration.agent.AgentAction.TapElement -> {
                // If coordinates explicitly provided, dispatch physical tap directly
                if (action.x != null && action.y != null) {
                    Timber.d("executeAction: dispatching tap at coordinates (${action.x}, ${action.y})")
                    return dispatchTap(action.x, action.y)
                }

                val targetScreenNode = screenState?.resolveNode(action.elementId)

                // 1. Prioridad: clic nativo por accesibilidad vía ACTION_CLICK (ignora overlays y es instantáneo)
                if (action.elementId != null) {
                    val targetId = targetScreenNode?.nodeId ?: action.elementId
                    val allRoots = getScreenRoots().ifEmpty { listOfNotNull(root) }
                    var node: AccessibilityNodeInfo? = null
                    for (r in allRoots) {
                        node = findNodeById(r, targetId)
                            ?: (targetScreenNode?.let { findNodeByScreenNode(r, it) })
                        if (node != null) break
                    }

                    if (node != null) {
                        val tapped = tapNode(node)
                        if (tapped) {
                            Timber.i("executeAction: tapNode (ACTION_CLICK) exitoso en elemento '${action.elementId}' (resuelto como $targetId)")
                            return true
                        }
                    }
                }

                // 2. Fallback: toque físico por coordenadas si ACTION_CLICK no respondió o el nodo no se halló
                if (targetScreenNode != null && targetScreenNode.bounds.size == 4) {
                    val cx = (targetScreenNode.bounds[0] + targetScreenNode.bounds[2]) / 2f
                    val cy = (targetScreenNode.bounds[1] + targetScreenNode.bounds[3]) / 2f
                    Timber.d("executeAction: fallback dispatchTap en ($cx, $cy) para elemento '${action.elementId}' (nodo ${targetScreenNode.nodeId})")
                    return dispatchTap(cx, cy)
                }

                Timber.w("executeAction: TapElement could not resolve elementId '${action.elementId}' or coordinates")
                false
            }

            is com.aura.mvp.orchestration.agent.AgentAction.TypeText -> {
                val targetScreenNode = screenState?.resolveNode(action.elementId)
                val targetId = targetScreenNode?.nodeId ?: action.elementId
                val allRoots = getScreenRoots().ifEmpty { listOfNotNull(root) }
                var node: AccessibilityNodeInfo? = null
                var activeNodeRoot: AccessibilityNodeInfo? = null
                for (r in allRoots) {
                    node = findNodeById(r, targetId)
                        ?: (targetScreenNode?.let { findNodeByScreenNode(r, it) })
                        ?: findFirstEditableNode(r)
                    if (node != null) {
                        activeNodeRoot = r
                        break
                    }
                }

                if (node != null) {
                    typeText(node, action.text, activeNodeRoot)
                } else {
                    // Fallback: si tenemos las coordenadas en screenState, tocamos primero para enfocar el teclado
                    if (targetScreenNode != null && targetScreenNode.bounds.size == 4) {
                        val cx = (targetScreenNode.bounds[0] + targetScreenNode.bounds[2]) / 2f
                        val cy = (targetScreenNode.bounds[1] + targetScreenNode.bounds[3]) / 2f
                        dispatchTap(cx, cy)
                        val freshRoot = getScreenRoot()
                        val freshNode = freshRoot?.let { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditableNode(it) ?: findNodeById(it, targetId) }
                        if (freshNode != null) {
                            typeText(freshNode, action.text, freshRoot)
                        } else {
                            Timber.w("executeAction: TypeText node '${action.elementId}' not found after tap")
                            false
                        }
                    } else {
                        Timber.w("executeAction: TypeText node '${action.elementId}' not found")
                        false
                    }
                }
            }

            is com.aura.mvp.orchestration.agent.AgentAction.Scroll -> {
                var midX: Float
                var midY: Float
                var deltaY = 300f
                var deltaX = 250f

                // 1. First priority: find container from screenState
                val containerFromState = if (action.elementId != null) {
                    screenState?.resolveNode(action.elementId)
                } else {
                    screenState?.nodes?.find { it.isScrollable }
                }

                if (containerFromState != null && containerFromState.bounds.size == 4) {
                    val b = containerFromState.bounds
                    midX = (b[0] + b[2]) / 2f
                    midY = (b[1] + b[3]) / 2f
                    deltaY = ((b[3] - b[1]) * 0.35f).coerceIn(150f, 500f)
                    deltaX = ((b[2] - b[0]) * 0.35f).coerceIn(100f, 400f)
                    Timber.d("executeAction: scrolling inside container '${containerFromState.nodeId}' at ($midX, $midY), deltaY=$deltaY")
                } else if (root != null) {
                    // 2. Second priority: find scrollable node in live tree
                    val scrollableNode = if (action.elementId != null) {
                        findNodeById(root, action.elementId)
                    } else {
                        findFirstScrollableNode(root)
                    }

                    if (scrollableNode != null) {
                        val bounds = android.graphics.Rect()
                        scrollableNode.getBoundsInScreen(bounds)
                        midX = bounds.centerX().toFloat()
                        midY = bounds.centerY().toFloat()
                        deltaY = (bounds.height() * 0.35f).coerceIn(150f, 500f)
                        deltaX = (bounds.width() * 0.35f).coerceIn(100f, 400f)
                        Timber.d("executeAction: scrolling live node bounds=$bounds at ($midX, $midY)")
                    } else {
                        val displayMetrics = resources.displayMetrics
                        midX = displayMetrics.widthPixels / 2f
                        midY = displayMetrics.heightPixels / 2f
                    }
                } else {
                    val displayMetrics = resources.displayMetrics
                    midX = displayMetrics.widthPixels / 2f
                    midY = displayMetrics.heightPixels / 2f
                }

                when (action.direction) {
                    com.aura.mvp.orchestration.agent.ScrollDirection.UP -> {
                        dispatchSwipe(midX, midY - deltaY, midX, midY + deltaY)
                    }
                    com.aura.mvp.orchestration.agent.ScrollDirection.DOWN -> {
                        dispatchSwipe(midX, midY + deltaY, midX, midY - deltaY)
                    }
                    com.aura.mvp.orchestration.agent.ScrollDirection.LEFT -> {
                        dispatchSwipe(midX - deltaX, midY, midX + deltaX, midY)
                    }
                    com.aura.mvp.orchestration.agent.ScrollDirection.RIGHT -> {
                        dispatchSwipe(midX + deltaX, midY, midX - deltaX, midY)
                    }
                }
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

    private fun findFirstScrollableNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findFirstScrollableNode(child)
            if (found != null) return found
            child.recycle()
        }
        return null
    }

    private fun findNodeByScreenNode(root: AccessibilityNodeInfo, target: com.aura.mvp.system.accessibility.ScreenNode): AccessibilityNodeInfo? {
        if (target.bounds.size == 4) {
            val targetRect = android.graphics.Rect(target.bounds[0], target.bounds[1], target.bounds[2], target.bounds[3])
            val byBounds = findNodeByBounds(root, targetRect)
            if (byBounds != null) return byBounds
        }
        if (!target.viewIdResourceName.isNullOrBlank()) {
            val byId = root.findAccessibilityNodeInfosByViewId(target.viewIdResourceName).firstOrNull()
            if (byId != null) return byId
        }
        return null
    }

    private fun findNodeByBounds(node: AccessibilityNodeInfo, targetRect: android.graphics.Rect): AccessibilityNodeInfo? {
        val bounds = android.graphics.Rect()
        node.getBoundsInScreen(bounds)
        if (bounds == targetRect && (node.isClickable || node.isEditable || !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank())) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findNodeByBounds(child, targetRect)
            if (found != null) return found
            child.recycle()
        }
        return null
    }
}
