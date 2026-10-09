package com.aura.mvp.orchestration

import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.LLMGateway
import com.aura.mvp.orchestration.agent.SystemSetting
import com.aura.mvp.orchestration.agent.ActionSandbox
import kotlinx.coroutines.withTimeoutOrNull
import com.aura.mvp.system.accessibility.AuraAccessibilityService
import com.aura.mvp.system.accessibility.ScreenState
import com.aura.mvp.system.accessibility.resolveNode
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import timber.log.Timber

/**
 * Ejecuta un único paso del agente por instrucción del usuario.
 *
 * Flujo:
 *  1. Lee el árbol de accesibilidad de la pantalla actual.
 *  2. Consulta al LLM para decidir la próxima acción.
 *  3. Si es una aclaración, la entrega sin bloquear la pantalla ni ejecutar gestos.
 *  4. Si es una acción en pantalla, notifica antes para activar el bloqueo táctil (TouchLock).
 *  5. Ejecuta la acción y reporta el resultado.
 */
class SingleStepExecutor(private val llmGateway: LLMGateway) {

    /**
     * Procesa una instrucción del usuario diferenciando aclaraciones de acciones en pantalla.
     *
     * @param goal                   Instrucción del usuario.
     * @param onClarificationNeeded  Llamado si el LLM necesita más información (no bloquea pantalla).
     * @param onBeforeActionExecution Llamado justo antes de ejecutar una acción real (permite activar TouchLock).
     * @param onComplete             Llamado al finalizar la ejecución de la acción.
     * @param onError                Llamado ante errores de conexión o servicio.
     */
    suspend fun processGoal(
        goal: String,
        onClarificationNeeded: (message: String) -> Unit,
        onBeforeActionExecution: (action: AgentAction) -> Unit,
        onStepStatus: ((status: String) -> Unit)? = null,
        onComplete: (action: AgentAction, success: Boolean) -> Unit,
        onError: (reason: String) -> Unit
    ) {
        val finished = withTimeoutOrNull(120_000L) {
            processGoalWithinDeadline(goal, onClarificationNeeded, onBeforeActionExecution,
                onStepStatus, onComplete, onError)
            true
        }
        if (finished == null) onError("La tarea está tardando demasiado. Intenta una instrucción más breve.")
    }

    private suspend fun processGoalWithinDeadline(
        goal: String,
        onClarificationNeeded: (String) -> Unit,
        onBeforeActionExecution: (AgentAction) -> Unit,
        onStepStatus: ((String) -> Unit)?,
        onComplete: (AgentAction, Boolean) -> Unit,
        onError: (String) -> Unit
    ) {
        val service = AuraAccessibilityService.instance
        if (service == null) {
            Timber.w("SingleStepExecutor: servicio de accesibilidad no disponible")
            onError("El Servicio de Accesibilidad de AURA no está activo.")
            return
        }

        if (AuraAccessibilityService.isSuspended) {
            Timber.w("SingleStepExecutor: AURA suspendida (app bancaria en primer plano)")
            onError("AURA está suspendida porque hay una app bancaria abierta.")
            return
        }

        // ── Fast-path local (abrir apps, linterna, inicio, etc. en 0ms sin LLM) ──
        val fastPathAction = LocalIntentResolver.resolve(goal)
        if (fastPathAction != null) {
            Timber.i("SingleStepExecutor: fast-path resuelto localmente: ${fastPathAction::class.simpleName}")
            onBeforeActionExecution(fastPathAction)
            kotlinx.coroutines.delay(100L)
            val success = service.executeAction(fastPathAction, null)
            if (fastPathAction is AgentAction.DiagnoseAndLaunchApp) {
                kotlinx.coroutines.delay(800L)
            } else {
                kotlinx.coroutines.delay(250L)
            }
            onComplete(fastPathAction, success)
            return
        }

        // ── Perception-Action Loop (Multi-paso) ─────────────────────────────────
        val stepHistory = mutableListOf<String>()
        val maxSteps = 12
        var currentStep = 0
        var isTouchLockActive = false
        var lastAction: AgentAction? = null
        var lastForegroundPackage: String? = null
        val loopGuard = NavigationLoopGuard()
        var previousActionSucceeded = true

        while (currentStep < maxSteps) {
            currentStep++

            // 1. Percepción: espera dinámica a que la pantalla esté lista con nodos interactivos
            var screenState: ScreenState? = null
            val isAfterLaunch = lastAction is AgentAction.DiagnoseAndLaunchApp
            val maxWaitMs = if (isAfterLaunch) 5000L else 1200L
            val pollIntervalMs = 250L
            var waitedMs = 0L

            while (waitedMs <= maxWaitMs) {
                val candidate = service.captureScreenState()
                val primaryPkg = candidate.activePackage
                val isLauncher = primaryPkg?.contains("launcher") == true
                val isStillOldApp = isAfterLaunch && primaryPkg == lastForegroundPackage
                if (candidate.nodes.isNotEmpty() && primaryPkg != service.packageName &&
                    (!isAfterLaunch || !isLauncher) && (!isStillOldApp || waitedMs >= 2500L)) {
                    screenState = candidate
                    lastForegroundPackage = primaryPkg
                    break
                }
                kotlinx.coroutines.delay(pollIntervalMs)
                waitedMs += pollIntervalMs
            }

            if (screenState == null || screenState.nodes.isEmpty()) {
                if (currentStep == 1) {
                    screenState = ScreenState(activePackage = service.packageName)
                } else {
                    onError("No pude leer esta pantalla. Abre la aplicación e intenta de nuevo.")
                    return
                }
            }

            // 2. Decisión (LLM)
            val action = try {
                llmGateway.decideNextStep(
                    goal = goal,
                    screenState = screenState,
                    stepHistory = stepHistory
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "SingleStepExecutor: error consultando el LLM en paso $currentStep")
                onError("No se pudo contactar al asistente. Verifica tu conexión a internet.")
                return
            }

            // Si el usuario canceló mientras el LLM pensaba, no ejecutamos nada más
            currentCoroutineContext().ensureActive()

            if (action == null) {
                Timber.w("SingleStepExecutor: el LLM no devolvió una acción válida en paso $currentStep")
                onError("El asistente no entendió la instrucción. Intenta decirla de otra forma.")
                return
            }

            Timber.i("SingleStepExecutor: paso $currentStep — acción decidida: ${action::class.simpleName}")

            // 3. Casos terminales
            if (action is AgentAction.RequestClarification) {
                onClarificationNeeded(action.message)
                return
            }

            if (action is AgentAction.GoalReached && (!previousActionSucceeded || screenState.nodes.isEmpty() ||
                    !CompletionEvidence.supportsCompletion(lastAction, screenState))) {
                stepHistory.add("El resultado aún no está verificado. Revisa la pantalla y continúa sin declarar éxito.")
                continue
            }

            if (action is AgentAction.GoalReached) {
                Timber.i("SingleStepExecutor: objetivo alcanzado en paso $currentStep: '${action.summary}'")
                onComplete(action, true)
                return
            }

            if (loopGuard.isStuck(screenState, action)) {
                onClarificationNeeded("La pantalla no está respondiendo como esperaba. ¿Qué necesitas encontrar o hacer?")
                return
            }

            val target = when (action) {
                is AgentAction.TapElement -> screenState.resolveNode(action.elementId)
                is AgentAction.TypeText -> screenState.resolveNode(action.elementId)
                else -> null
            }
            val validation = ActionSandbox().validate(action, target, !screenState.fromAccessibilityTree)
            when (validation) {
                is ActionSandbox.ValidationResult.Rejected -> {
                    previousActionSucceeded = false
                    stepHistory.add("La acción fue rechazada: ${validation.reason}. Elige un control válido de esta pantalla.")
                    continue
                }
                is ActionSandbox.ValidationResult.RequiresConfirmation -> {
                    onClarificationNeeded("Esta acción necesita tu revisión. Puedes realizarla directamente en la aplicación y volver a pedirme ayuda.")
                    return
                }
                ActionSandbox.ValidationResult.Approved -> Unit
            }

            // 4. Acción física: activar TouchLock si no estaba activo
            if (!isTouchLockActive) {
                onBeforeActionExecution(action)
                isTouchLockActive = true
                kotlinx.coroutines.delay(100L)
            }

            // Notificar estado al banner de TouchLock
            val statusMsg = when (action) {
                is AgentAction.DiagnoseAndLaunchApp -> "Abriendo ${action.appName.replaceFirstChar { it.uppercase() }}..."
                is AgentAction.TapElement -> {
                    val label = screenState.resolveNode(action.elementId)?.let { it.text ?: it.contentDescription }
                    if (label != null) "Tocando '$label'..." else "Tocando pantalla..."
                }
                is AgentAction.TypeText -> "Escribiendo texto..."
                is AgentAction.Scroll -> "Desplazando pantalla..."
                is AgentAction.GoBack -> "Regresando..."
                is AgentAction.ToggleSystemSetting -> "Ajustando ${action.setting}..."
                is AgentAction.OpenNotifications -> "Abriendo notificaciones..."
                is AgentAction.OpenQuickSettings -> "Abriendo ajustes..."
                is AgentAction.GoHome -> "Yendo al inicio..."
                else -> "Trabajando en eso..."
            }
            onStepStatus?.invoke(statusMsg)

            // 5. Ejecución de la acción en pantalla
            val success = service.executeAction(action, screenState)
            previousActionSucceeded = success
            lastAction = if (success) action else null
            Timber.i("SingleStepExecutor: paso $currentStep — ejecución ${if (success) "exitosa" else "fallida"}")

            if (!success) {
                Timber.w("SingleStepExecutor: falló la acción física en el paso $currentStep")
                if (currentStep >= maxSteps) {
                    onComplete(action, false)
                    return
                }
                stepHistory.add("Intenté realizar ${action::class.simpleName}, pero no tuvo efecto. Prueba seleccionando otro elemento.")
                kotlinx.coroutines.delay(400L)
                continue
            }

            // Pausa breve tras la acción para que la UI de la app comience a responder
            if (action is AgentAction.DiagnoseAndLaunchApp) {
                kotlinx.coroutines.delay(500L)
            } else if (action is AgentAction.TypeText) {
                kotlinx.coroutines.delay(500L)
            } else {
                kotlinx.coroutines.delay(400L)
            }

            // 6. Registrar en el historial de pasos para el LLM con semántica clara
            val historyEntry = when (action) {
                is AgentAction.TapElement -> {
                    val label = screenState.resolveNode(action.elementId)?.let { it.text ?: it.contentDescription }
                    if (label != null) "Toqué '$label' (${action.elementId})" else "Toqué el elemento ${action.elementId ?: "en coordenadas"}"
                }
                is AgentAction.TypeText -> "Escribí '${action.text}'"
                is AgentAction.Scroll -> "Desplacé la pantalla ${action.direction}"
                is AgentAction.GoBack -> "Retrocedí una pantalla"
                is AgentAction.DiagnoseAndLaunchApp -> "Abrí la aplicación ${action.appName}"
                is AgentAction.ToggleSystemSetting -> if (action.setting == SystemSetting.FLASHLIGHT)
                    "Cambié la linterna" else "Abrí los ajustes de ${action.setting}; falta cambiar o verificar el interruptor solicitado"
                is AgentAction.OpenNotifications -> "Abrí el panel de notificaciones"
                is AgentAction.OpenQuickSettings -> "Abrí ajustes rápidos"
                is AgentAction.GoHome -> "Fui al inicio"
                else -> action::class.simpleName ?: "Acción ejecutada"
            }
            stepHistory.add(historyEntry)
        }

        onClarificationNeeded("No terminé la tarea en los pasos disponibles. ¿Puedes indicarme un objetivo más concreto?")
    }

    /**
     * Compatibilidad hacia atrás para llamadas directas de un solo paso.
     */
    suspend fun executeOneStep(
        goal: String,
        onComplete: (action: AgentAction, success: Boolean) -> Unit,
        onError: (reason: String) -> Unit
    ) {
        processGoal(
            goal = goal,
            onClarificationNeeded = { msg ->
                onComplete(AgentAction.RequestClarification(msg), true)
            },
            onBeforeActionExecution = {},
            onComplete = onComplete,
            onError = onError
        )
    }

}
