package com.aura.mvp.system.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import timber.log.Timber

/**
 * Core AccessibilityService for AURA.
 *
 * Responsibilities:
 * - Expose the accessibility tree of the current screen on demand
 * - Inject synthetic touches, text input, scroll and back gestures
 * - Report accessibility events for the Perception-Action loop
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
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Timber.i("AuraAccessibilityService connected — agent is ready")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Events are not processed reactively in AURA's architecture.
        // Instead, the PerceptionActionLoop polls getScreenTree() on demand
        // at each step of the cycle.
    }

    override fun onInterrupt() {
        Timber.w("AuraAccessibilityService interrupted")
    }

    override fun onDestroy() {
        instance = null
        Timber.i("AuraAccessibilityService destroyed")
        super.onDestroy()
    }

    // ── Perception ──────────────────────────────────────────────────

    /**
     * Returns the root [AccessibilityNodeInfo] of the currently active window,
     * or null if the tree is unavailable.
     */
    fun getScreenRoot(): AccessibilityNodeInfo? {
        return rootInActiveWindow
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
     * Sets text on an editable node.
     */
    fun typeText(node: AccessibilityNodeInfo, text: String): Boolean {
        if (!node.isEditable) {
            Timber.w("typeText: node is not editable — '${node.text}'")
            return false
        }
        val arguments = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val result = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
        Timber.d("typeText: set '$text' → $result")
        return result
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
}
