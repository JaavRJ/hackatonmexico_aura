package com.aura.mvp.orchestration.agent

import kotlinx.serialization.Serializable

/**
 * Sealed hierarchy representing every action the LLM can request.
 *
 * The LLM's function-calling output is deserialized into one of these.
 * [ActionSandbox] validates each action before execution.
 * [AuraAccessibilityService] executes the validated action.
 *
 * Two categories:
 * - **Navigation primitives**: used inside the Perception-Action loop
 * - **Fast-path actions**: resolved in a single call, no loop needed
 */
sealed class AgentAction {

    // ── Navigation primitives (Perception-Action loop) ──────────

    /**
     * Tap an element on the current screen.
     * Uses [elementId] when the accessibility tree is available,
     * or [coordinates] when using the vision fallback.
     */
    @Serializable
    data class TapElement(
        val elementId: String? = null,
        val x: Float? = null,
        val y: Float? = null
    ) : AgentAction()

    /**
     * Type text into an editable field.
     */
    @Serializable
    data class TypeText(
        val elementId: String,
        val text: String
    ) : AgentAction()

    /**
     * Scroll the screen or a specific container (carousel, list) in a direction.
     * If [elementId] is provided, the scroll is performed inside that element's bounds.
     */
    @Serializable
    data class Scroll(
        val direction: ScrollDirection,
        val elementId: String? = null
    ) : AgentAction()

    /**
     * Press the system back button/gesture.
     */
    @Serializable
    data object GoBack : AgentAction()

    /**
     * Pull down the system notifications panel.
     */
    @Serializable
    data object OpenNotifications : AgentAction()

    /**
     * Pull down the quick settings panel (Wi-Fi, Bluetooth, Flashlight toggles).
     */
    @Serializable
    data object OpenQuickSettings : AgentAction()

    /**
     * Go to the Android home screen.
     */
    @Serializable
    data object GoHome : AgentAction()

    /**
     * The LLM determined that the user's goal has been achieved.
     */
    @Serializable
    data class GoalReached(
        val summary: String
    ) : AgentAction()

    // ── Fast-path actions (skip the loop) ───────────────────────

    /**
     * Check if an app is installed and launch it, or redirect to Play Store.
     */
    @Serializable
    data class DiagnoseAndLaunchApp(
        val appName: String
    ) : AgentAction()

    /**
     * Toggle a system setting (wifi, bluetooth, flashlight).
     */
    @Serializable
    data class ToggleSystemSetting(
        val setting: SystemSetting,
        val state: Boolean
    ) : AgentAction()

    /**
     * Ask the user for clarification via TTS.
     */
    @Serializable
    data class RequestClarification(
        val message: String
    ) : AgentAction()
}

@Serializable
enum class ScrollDirection {
    UP, DOWN, LEFT, RIGHT
}

@Serializable
enum class SystemSetting {
    WIFI, BLUETOOTH, FLASHLIGHT
}
