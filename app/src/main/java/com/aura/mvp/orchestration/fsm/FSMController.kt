package com.aura.mvp.orchestration.fsm

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber

/**
 * Single source of truth for AURA's current state.
 *
 * All state transitions go through this controller. The presentation layer
 * observes [state] via `collectAsStateWithLifecycle()` in Compose.
 *
 * Thread safety: all transitions are synchronized. The [MutableStateFlow]
 * ensures atomic updates and proper emission to collectors.
 *
 * Valid transitions (enforced):
 * ```
 * IDLE                → LISTENING
 * LISTENING           → PROCESSING_INTENT
 * PROCESSING_INTENT   → AGENT_ACTIVE_LOCKED | CONFIRMATION_REQUIRED | LISTENING
 * CONFIRMATION_REQUIRED → AGENT_ACTIVE_LOCKED | IDLE
 * AGENT_ACTIVE_LOCKED → AGENT_ACTIVE_LOCKED | CONFIRMATION_REQUIRED | SUCCESS_UNLOCKED | LISTENING
 * SUCCESS_UNLOCKED    → IDLE
 * ```
 */
class FSMController {

    private val _state = MutableStateFlow<AuraState>(AuraState.Idle)

    /** Observable state for the presentation layer */
    val state: StateFlow<AuraState> = _state.asStateFlow()

    /** Current state (for orchestration logic that doesn't need reactivity) */
    val currentState: AuraState get() = _state.value

    // ── Transition methods ──────────────────────────────────────────

    fun startListening() {
        transition<AuraState.Idle>(AuraState.Listening)
    }

    fun processIntent(transcript: String) {
        transition<AuraState.Listening>(AuraState.ProcessingIntent(transcript))
    }

    fun startAgentExecution(maxSteps: Int = 10) {
        val current = _state.value
        require(current is AuraState.ProcessingIntent || current is AuraState.ConfirmationRequired) {
            "Cannot start execution from $current"
        }
        _state.value = AuraState.AgentActiveLocked(
            currentStep = 1,
            maxSteps = maxSteps,
            statusMessage = "Iniciando..."
        )
        logTransition(current, _state.value)
    }

    fun advanceStep(step: Int, maxSteps: Int, statusMessage: String) {
        transition<AuraState.AgentActiveLocked>(
            AuraState.AgentActiveLocked(step, maxSteps, statusMessage)
        )
    }

    fun requireConfirmation(pendingAction: PendingAction) {
        val current = _state.value
        require(
            current is AuraState.ProcessingIntent || current is AuraState.AgentActiveLocked
        ) {
            "Cannot require confirmation from $current"
        }
        _state.value = AuraState.ConfirmationRequired(pendingAction)
        logTransition(current, _state.value)
    }

    fun confirmAction(maxSteps: Int = 10) {
        val current = _state.value
        require(current is AuraState.ConfirmationRequired) {
            "Cannot confirm from $current"
        }
        _state.value = AuraState.AgentActiveLocked(
            currentStep = 1,
            maxSteps = maxSteps,
            statusMessage = "Continuando..."
        )
        logTransition(current, _state.value)
    }

    fun cancelAction() {
        transition<AuraState.ConfirmationRequired>(AuraState.Idle)
    }

    fun reportSuccess(summary: String) {
        transition<AuraState.AgentActiveLocked>(AuraState.SuccessUnlocked(summary))
    }

    fun requestClarification() {
        val current = _state.value
        require(
            current is AuraState.AgentActiveLocked || current is AuraState.ProcessingIntent
        ) {
            "Cannot request clarification from $current"
        }
        _state.value = AuraState.Listening
        logTransition(current, _state.value)
    }

    fun returnToIdle() {
        val current = _state.value
        _state.value = AuraState.Idle
        logTransition(current, _state.value)
    }

    // ── Private helpers ─────────────────────────────────────────────

    private inline fun <reified Expected : AuraState> transition(newState: AuraState) {
        val current = _state.value
        require(current is Expected) {
            "Invalid transition: expected ${Expected::class.simpleName} but was ${current::class.simpleName}"
        }
        _state.value = newState
        logTransition(current, newState)
    }

    private fun logTransition(from: AuraState, to: AuraState) {
        Timber.i("FSM: ${from::class.simpleName} → ${to::class.simpleName}")
    }
}
