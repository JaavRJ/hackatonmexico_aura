package com.aura.mvp.orchestration.fsm

/**
 * Represents a pending action that requires user confirmation.
 * Used in the [AuraState.ConfirmationRequired] state.
 */
data class PendingAction(
    /** Human-readable description of what the action will do */
    val description: String,
    /** The reason confirmation is required (e.g. "payment detected") */
    val reason: String,
    /** The raw action data (for execution after confirmation) */
    val actionData: Map<String, String> = emptyMap()
)

/**
 * The complete set of states for AURA's finite state machine.
 *
 * Modeled as a Kotlin sealed class so the compiler enforces exhaustive
 * handling in `when` expressions — no state can be accidentally ignored.
 *
 * State transitions are managed exclusively by [FSMController].
 * The presentation layer observes these states via `StateFlow<AuraState>`.
 *
 * ```
 * IDLE → LISTENING → PROCESSING_INTENT → AGENT_ACTIVE_LOCKED → SUCCESS_UNLOCKED → IDLE
 *                                       ↘ CONFIRMATION_REQUIRED ↗
 *                          (can also interrupt AGENT_ACTIVE_LOCKED)
 * ```
 */
sealed class AuraState {

    /**
     * The agent is idle, waiting for user interaction.
     * The floating bubble is visible and pulsing subtly.
     */
    data object Idle : AuraState()

    /**
     * Push-to-Talk is active — the microphone is recording.
     * The bubble shows a listening animation (expanding waves).
     */
    data object Listening : AuraState()

    /**
     * The user's voice input has been transcribed and the LLM
     * is determining the intent and whether it's fast-path or navigation.
     *
     * @param transcript The raw text from STT
     */
    data class ProcessingIntent(val transcript: String) : AuraState()

    /**
     * An action requires explicit user confirmation before execution.
     * This can happen:
     * - At the start (fast-path critical action)
     * - At any step during AGENT_ACTIVE_LOCKED (ActionSandbox blocked it)
     *
     * @param pendingAction Details of the action awaiting confirmation
     */
    data class ConfirmationRequired(val pendingAction: PendingAction) : AuraState()

    /**
     * The agent is actively navigating. The screen is locked — the user
     * cannot interact with other apps until this state ends.
     *
     * This state can auto-transition on itself (one step per transition)
     * and can exit to [ConfirmationRequired] if ActionSandbox blocks a step.
     *
     * @param currentStep Current step number in the perception-action cycle
     * @param maxSteps Maximum allowed steps (from remote config, default 10)
     * @param statusMessage Brief description of what the agent is doing now
     */
    data class AgentActiveLocked(
        val currentStep: Int,
        val maxSteps: Int,
        val statusMessage: String = "Trabajando..."
    ) : AuraState()

    /**
     * The task completed successfully. The screen is unlocked,
     * TTS announces the result, and a Snackbar is shown.
     *
     * @param summary Human-readable summary of what was accomplished
     */
    data class SuccessUnlocked(val summary: String) : AuraState()
}
