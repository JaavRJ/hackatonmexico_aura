package com.aura.mvp.engine

import com.aura.mvp.engine.contracts.AuraEngine
import com.aura.mvp.engine.contracts.EngineEvent
import com.aura.mvp.engine.contracts.EngineState
import com.aura.mvp.engine.contracts.GoalListener
import com.aura.mvp.engine.contracts.GoalRunner
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.presentation.AuraTexts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.UUID

/**
 * Motor único: traduce los callbacks de [GoalRunner] a [EngineState].
 *
 * Los eventos entran por un canal y se procesan en orden dentro de [scope]; [send] nunca bloquea.
 * Cada ejecución tiene un número de generación: al cancelar o arrancar otra, los callbacks de la
 * anterior se ignoran, así que un callback tardío nunca sobrescribe [EngineState.Cancelled].
 */
class DefaultAuraEngine(
    private val runner: GoalRunner,
    private val scope: CoroutineScope
) : AuraEngine {

    private val _state = MutableStateFlow<EngineState>(EngineState.Idle)
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    private val events = Channel<EngineEvent>(Channel.UNLIMITED)
    private val lock = Any()

    // Todo lo siguiente se toca solo bajo [lock].
    private var generation = 0L
    private var finished = true            // la ejecución actual ya dio su estado final
    private var job: Job? = null
    private var currentGoal = ""
    private var currentTurbo = false
    private var acting = false
    private var pendingConfirmId: String? = null
    private var pendingConfirm: CompletableDeferred<Boolean>? = null

    init {
        scope.launch {
            for (event in events) {
                try {
                    handle(event)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "DefaultAuraEngine: error procesando $event")
                }
            }
        }
    }

    override fun send(event: EngineEvent) {
        events.trySend(event)
    }

    private fun handle(event: EngineEvent) {
        when (event) {
            is EngineEvent.Goal -> start(event.text, event.turbo)
            is EngineEvent.Answer -> {
                val goal = synchronized(lock) {
                    (_state.value as? EngineState.NeedsClarification)?.let { currentGoal }
                } ?: return
                start(ClarificationContext.combine(goal, event.text), synchronized(lock) { currentTurbo })
            }
            is EngineEvent.Confirm -> confirm(event.id, event.approved)
            EngineEvent.Cancel -> cancel()
        }
    }

    private fun start(goal: String, turbo: Boolean) {
        val gen: Long
        val previous: Job?
        synchronized(lock) {
            generation++
            gen = generation
            previous = job
            pendingConfirm?.complete(false)
            pendingConfirm = null
            pendingConfirmId = null
            finished = false
            acting = false
            currentGoal = goal
            currentTurbo = turbo
            _state.value = EngineState.Thinking(goal, AuraTexts.PREPARING)
        }
        previous?.cancel()
        val newJob = scope.launch {
            previous?.join()
            synchronized(lock) { if (gen != generation) return@launch }
            try {
                runner.run(goal, turbo, RunListener(gen, goal))
                // Retornó sin callback terminal: no dejamos la UI colgada en un estado activo.
                finish(gen, EngineState.Failed(AuraTexts.TASK_FAILED))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                finish(gen, EngineState.Failed(AuraTexts.TASK_FAILED))
            }
        }
        synchronized(lock) { job = newJob }
    }

    private fun cancel() {
        synchronized(lock) {
            // Una aclaración pendiente es un estado terminal, pero cerrar la hoja sí debe cancelarla.
            if (finished && _state.value !is EngineState.NeedsClarification) return
            generation++
            finished = true
            pendingConfirm?.complete(false)
            pendingConfirm = null
            pendingConfirmId = null
            job?.cancel()
            _state.value = EngineState.Cancelled
        }
    }

    private fun confirm(id: String, approved: Boolean) {
        synchronized(lock) {
            if (finished || id != pendingConfirmId) return
            val deferred = pendingConfirm
            pendingConfirm = null
            pendingConfirmId = null
            if (approved) {
                _state.value = EngineState.Thinking(currentGoal, AuraTexts.WORKING)
            } else {
                finished = true
                job?.cancel()
                _state.value = EngineState.Cancelled
            }
            deferred?.complete(approved)
        }
    }

    /** Fija un estado final solo si la ejecución [gen] sigue vigente y no terminó. */
    private fun finish(gen: Long, final: EngineState) {
        synchronized(lock) {
            if (gen != generation || finished) return
            finished = true
            _state.value = final
        }
    }

    private inner class RunListener(private val gen: Long, private val goal: String) : GoalListener {
        private fun live() = gen == generation && !finished

        override fun onStatus(status: String) = synchronized(lock) {
            if (!live()) return@synchronized
            _state.value = if (acting) EngineState.Acting(goal, status) else EngineState.Thinking(goal, status)
        }

        override fun onBeforeAction(action: AgentAction) = synchronized(lock) {
            if (!live()) return@synchronized
            acting = true
            _state.value = EngineState.Acting(goal, AuraTexts.WORKING)
        }

        override fun onClarification(question: String) =
            finish(gen, EngineState.NeedsClarification(goal, question))

        override fun onComplete(action: AgentAction, success: Boolean) {
            val summary = when {
                action is AgentAction.DiagnoseAndLaunchApp ->
                    if (success) "Abriendo la aplicación…" else "No encontré esa aplicación."
                action is AgentAction.GoalReached && success -> action.summary
                success -> AuraTexts.TASK_DONE
                else -> AuraTexts.TASK_FAILED
            }
            finish(gen, EngineState.Done(summary, success, action))
        }

        override fun onError(reason: String) = finish(
            gen,
            if (reason.startsWith("Acción cancelada.")) EngineState.Cancelled else EngineState.Failed(reason)
        )

        override suspend fun onConfirmation(question: String): Boolean {
            val deferred = CompletableDeferred<Boolean>()
            synchronized(lock) {
                if (!live()) return false
                val id = UUID.randomUUID().toString()
                pendingConfirmId = id
                pendingConfirm = deferred
                acting = false
                _state.value = EngineState.NeedsConfirmation(id, question)
            }
            return deferred.await()
        }
    }
}
