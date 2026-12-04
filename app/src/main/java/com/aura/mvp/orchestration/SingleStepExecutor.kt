package com.aura.mvp.orchestration

import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.LLMGateway
import com.aura.mvp.orchestration.agent.SystemSetting
import com.aura.mvp.orchestration.agent.ActionSandbox
import com.aura.mvp.engine.contracts.GoalRoute
import com.aura.mvp.engine.contracts.GoalRoutePolicy
import com.aura.mvp.engine.contracts.ScreenStabilizer
import com.aura.mvp.engine.screen.AccessibilityScreenStabilizer
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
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
class SingleStepExecutor(
    private val llmGateway: LLMGateway,
    stabilizer: ScreenStabilizer = AccessibilityScreenStabilizer(AuraAccessibilityService.screenChanges),
    private val routePolicy: GoalRoutePolicy = RulesOnlyRoutePolicy,
) {
    private val settler = PostActionSettler(stabilizer)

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
        onError: (reason: String) -> Unit,
        turbo: Boolean = false,
        onConfirmation: suspend (String) -> Boolean = { false }
    ) {
        processGoalWithinDeadline(goal, onClarificationNeeded, onBeforeActionExecution,
            onStepStatus, onComplete, onError, turbo, onConfirmation)
    }

    private suspend fun processGoalWithinDeadline(
        goal: String,
        onClarificationNeeded: (String) -> Unit,
        onBeforeActionExecution: (AgentAction) -> Unit,
        onStepStatus: ((String) -> Unit)?,
        onComplete: (AgentAction, Boolean) -> Unit,
        onError: (String) -> Unit,
        turbo: Boolean,
        onConfirmation: suspend (String) -> Boolean
    ) {
        val service = AuraAccessibilityService.instance
        if (service == null) {
            Timber.w("SingleStepExecutor: servicio de accesibilidad no disponible")
            onError("Activa «Ayuda en tus aplicaciones» desde el inicio de AURA.")
            return
        }

        if (AuraAccessibilityService.isSuspended) {
            Timber.w("SingleStepExecutor: AURA suspendida (app bancaria en primer plano)")
            onError("AURA está suspendida porque hay una app bancaria abierta.")
            return
        }

        // ── Ruta de la petición: reglas fijas, modelo local o nube (GoalRoutePolicy) ──
        // route() puede tardar varios segundos si carga o consulta Gemma; es cancelable.
        val route = routePolicy.route(goal) { status -> onStepStatus?.invoke(status) }
        currentCoroutineContext().ensureActive()
        when (route) {
            is GoalRoute.Unavailable -> {
                Timber.i("SingleStepExecutor: petición no disponible ahora")
                onError(route.message)
                return
            }
            is GoalRoute.Local -> {
                val fastPathAction = route.action
                Timber.i("SingleStepExecutor: resuelto localmente (${route.source}): ${fastPathAction::class.simpleName}")
                onBeforeActionExecution(fastPathAction)
                // Pausa mínima (<=100 ms) para que el overlay de TouchLock llegue a pintarse antes del gesto.
                kotlinx.coroutines.delay(100L)
                val success = settler.runAndSettle(fastPathAction) {
                    val dispatched = service.executeAction(fastPathAction, null)
                    service.awaitPendingGesture() ?: dispatched
                }
                onComplete(fastPathAction, success)
                return
            }
            GoalRoute.Cloud -> Unit
        }

        // ── Perception-Action Loop (Multi-paso) ─────────────────────────────────
        val stepHistory = mutableListOf<String>()
        val maxSteps = 12
        var deadlineNanos = System.nanoTime() + 120_000_000_000L
        var currentStep = 0
        var isTouchLockActive = false
        var lastAction: AgentAction? = null
        var lastForegroundPackage: String? = null
        val loopGuard = NavigationLoopGuard()
        val saveGuard = RepeatAfterSaveGuard()
        var inventedNumbers = 0
        var previousActionSucceeded = true
        val attemptedCommits = mutableSetOf<List<String>>()
        var lastWrittenAction: AgentAction.TypeText? = null
        var failedTextWrite: AgentAction.TypeText? = null

        while (currentStep < maxSteps) {
            currentCoroutineContext().ensureActive()
            if (System.nanoTime() >= deadlineNanos) {
                onError("La tarea está tardando demasiado. Intenta una petición más breve.")
                return
            }
            currentStep++

            // 1. Percepción: espera dinámica a que la pantalla esté lista con nodos interactivos
            var screenState: ScreenState? = null
            val isAfterLaunch = lastAction is AgentAction.DiagnoseAndLaunchApp
            val maxWaitMs = if (isAfterLaunch) 5000L else 1200L
            val pollIntervalMs = 250L
            var waitedMs = 0L

            // El estabilizador ya esperó tras la acción anterior; este sondeo solo confirma nodos
            // interactivos. Su intervalo de 250 ms es de polling (no una pausa fija de seguridad).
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

            // Tras una acción, que la pantalla deje de moverse (ventanas que entran con animación).
            if (currentStep > 1 && screenState != null && screenState.nodes.isNotEmpty()) {
                val first: ScreenState = screenState
                screenState = SteadyScreen.await(first) { service.captureScreenState() }
                    .takeIf { it.nodes.isNotEmpty() && it.activePackage != service.packageName } ?: first
                lastForegroundPackage = screenState.activePackage
            }

            if (screenState == null || screenState.nodes.isEmpty()) {
                if (currentStep == 1) {
                    screenState = ScreenState(activePackage = service.packageName)
                } else {
                    onError("No pude leer esta pantalla. Abre la aplicación e intenta de nuevo.")
                    return
                }
            }

            onStepStatus?.invoke("Buscando el siguiente paso…")

            // 2. Decisión (LLM)
            val action = try {
                withTimeout(((deadlineNanos - System.nanoTime()) / 1_000_000).coerceAtLeast(1)) {
                    llmGateway.decideNextStep(goal = goal, screenState = screenState, stepHistory = stepHistory)
                }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                onError("La tarea está tardando demasiado. Intenta una petición más breve.")
                return
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "SingleStepExecutor: error consultando el LLM en paso $currentStep")
                onError("AURA no pudo conectarse. Verifica tu conexión a internet.")
                return
            }

            // Si el usuario canceló mientras el LLM pensaba, no ejecutamos nada más
            currentCoroutineContext().ensureActive()

            if (action == null) {
                Timber.w("SingleStepExecutor: el LLM no devolvió una acción válida en paso $currentStep")
                onError("AURA no entendió tu petición. Intenta decirla de otra forma.")
                return
            }

            Timber.i("SingleStepExecutor: paso $currentStep — acción decidida: ${action::class.simpleName}")
            if (action is AgentAction.TapElement) {
                // Solo en depuración (Timber no se planta en release): qué botón se eligió.
                val target = screenState.resolveNode(action.elementId)
                Timber.d("SingleStepExecutor: paso %d toca «%s»", currentStep, (target?.text ?: target?.contentDescription ?: target?.viewIdResourceName)?.take(40))
            }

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

            val target = when (action) {
                is AgentAction.TapElement -> screenState.resolveNode(action.elementId)
                is AgentAction.TypeText -> screenState.resolveNode(action.elementId)
                else -> null
            }
            if (failedTextWrite != null && action is AgentAction.TapElement && target?.isEditable != true) {
                val control = "${target?.text.orEmpty()} ${target?.contentDescription.orEmpty()} ${target?.viewIdResourceName.orEmpty()}".lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ")
                if (Regex("\\b(buscar|search|enviar|send|submit)\\b").containsMatchIn(control)) {
                    onError("No pude escribir el texto. Detuve la tarea para no buscar ni enviar con el campo vacío.")
                    return
                }
            }
            if (action is AgentAction.TypeText && !TypedNumbers.fromGoal(goal, action.text)) {
                inventedNumbers++
                if (inventedNumbers > 1) {
                    onClarificationNeeded("Me falta un dato para seguir. ¿Qué quieres que ponga?")
                    return
                }
                stepHistory.add("No escribí '${action.text.take(40)}': la persona no dijo ese número. " +
                    "No inventes horas, fechas, cantidades ni teléfonos: usa request_clarification para preguntarlo.")
                continue
            }
            if (action is AgentAction.TapElement) when (saveGuard.check(target)) {
                RepeatAfterSaveGuard.Verdict.WARN -> {
                    stepHistory.add("No toqué '${saveGuard.label(target)}': ya lo usaste y después guardaste, así que eso ya quedó hecho. " +
                        "No lo empieces otra vez: si la pantalla muestra el resultado, usa goal_reached.")
                    continue
                }
                RepeatAfterSaveGuard.Verdict.STOP -> {
                    Timber.i("SingleStepExecutor: el agente quiso repetir lo que ya guardó; la tarea ya está hecha")
                    onComplete(AgentAction.GoalReached("Ya quedó guardado."), true)
                    return
                }
                RepeatAfterSaveGuard.Verdict.FILL_FIRST -> {
                    stepHistory.add("No toqué '${saveGuard.label(target)}': acabas de abrir algo nuevo y aún no pusiste ningún dato; " +
                        "guardar así deja lo que la app trae por defecto. Pon el dato que pidió la persona o, si no lo dijo, usa request_clarification.")
                    continue
                }
                RepeatAfterSaveGuard.Verdict.ASK -> {
                    onClarificationNeeded("Antes de guardar necesito el dato. ¿Qué quieres que ponga?")
                    return
                }
                RepeatAfterSaveGuard.Verdict.ALLOW -> Unit
            }
            if (loopGuard.isStuck(screenState, action)) {
                onClarificationNeeded("La pantalla no está respondiendo como esperaba. ¿Qué necesitas encontrar o hacer?")
                return
            }

            val validation = ActionSandbox().validate(action, target, !screenState.fromAccessibilityTree)
            when (validation) {
                is ActionSandbox.ValidationResult.Rejected -> {
                    previousActionSucceeded = false
                    stepHistory.add("La acción fue rechazada: ${validation.reason}. Elige un control válido de esta pantalla.")
                    continue
                }
                is ActionSandbox.ValidationResult.RequiresConfirmation -> {
                    // The explicit authorization below is required even in turbo mode.
                    Unit
                }
                ActionSandbox.ValidationResult.Approved -> Unit
            }

            val isCommit = FinalActionPolicy.isCommit(action, target, lastWrittenAction ?: lastAction) ||
                validation is ActionSandbox.ValidationResult.RequiresConfirmation
            val commitKey = FinalActionPolicy.commitKey(action, target, screenState)
            if (isCommit && commitKey in attemptedCommits) {
                onError("La acción final ya se intentó. Revisa la aplicación antes de volver a enviarla.")
                return
            }
            if (FinalActionPolicy.requiresReview(action, target, lastWrittenAction ?: lastAction, turbo, validation)) {
                val review = ConfirmationQuestion.describe(target, screenState)
                val reviewStarted = System.nanoTime()
                val result = ConfirmationGate.review(screenState, review, onConfirmation) { service.captureScreenState() }
                // Reading/review time does not consume the navigation budget.
                deadlineNanos += System.nanoTime() - reviewStarted
                when (result) {
                    ConfirmationGate.Result.CANCELLED -> {
                        onError("Acción cancelada. Puedes corregir el borrador en la aplicación o hacer otra petición.")
                        return
                    }
                    ConfirmationGate.Result.SCREEN_CHANGED -> {
                        onError("La pantalla cambió. Revisa el borrador y vuelve a hacer tu petición; no ejecuté la acción final.")
                        return
                    }
                    ConfirmationGate.Result.APPROVED -> Unit
                }
                // Confirmation UI temporarily replaces the touch lock.
                isTouchLockActive = false
            }

            // 4. Acción física: activar TouchLock si no estaba activo
            if (!isTouchLockActive) {
                onBeforeActionExecution(action)
                isTouchLockActive = true
                // Pausa mínima (<=100 ms) para que el overlay de TouchLock se pinte antes del gesto.
                kotlinx.coroutines.delay(100L)
            }

            // Notificar estado al banner de TouchLock
            val statusMsg = when (action) {
                is AgentAction.DiagnoseAndLaunchApp -> "Abriendo la aplicación…"
                is AgentAction.TapElement -> {
                    "Avanzando en la aplicación…"
                }
                is AgentAction.TypeText -> "Escribiendo texto…"
                is AgentAction.Scroll -> "Desplazando la pantalla…"
                is AgentAction.GoBack -> "Regresando…"
                is AgentAction.ToggleSystemSetting -> "Ajustando el teléfono…"
                is AgentAction.OpenNotifications -> "Abriendo notificaciones…"
                is AgentAction.OpenQuickSettings -> "Abriendo ajustes…"
                is AgentAction.GoHome -> "Yendo al inicio…"
                else -> "Trabajando en eso…"
            }
            onStepStatus?.invoke(statusMsg)

            // Recheck the reviewed context after the lock transition, immediately before committing.
            if (isCommit && !FinalActionPolicy.sameReviewScreen(screenState, service.captureScreenState())) {
                onError("La pantalla cambió antes de la acción final. Revisa la aplicación; no la ejecuté.")
                return
            }
            // 5. Ejecución de la acción en pantalla
            val success = try {
                settler.runAndSettle(action) {
                    val dispatched = service.executeAction(action, screenState)
                    service.awaitPendingGesture() ?: dispatched
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: RuntimeException) {
                // Accessibility tree can mutate under us; treat as a failed step and re-observe.
                Timber.w(e, "SingleStepExecutor: excepción al ejecutar ${action::class.simpleName}")
                settler.settleAfterFailure()
                false
            }
            if (isCommit) {
                attemptedCommits.add(commitKey)
                if (!success) {
                    onError("No pude verificar la acción final. Revisa la aplicación antes de intentarlo otra vez.")
                    return
                }
            }
            if (action is AgentAction.TypeText) failedTextWrite = if (success) null else action
            if (success && action is AgentAction.TypeText) lastWrittenAction = action
            if (success && action is AgentAction.TapElement) saveGuard.onTapped(target)
            if (success && action is AgentAction.TypeText) saveGuard.onTyped()
            previousActionSucceeded = success
            lastAction = if (success) action else null
            Timber.i("SingleStepExecutor: paso $currentStep — ejecución ${if (success) "exitosa" else "fallida"}")

            if (!success) {
                Timber.w("SingleStepExecutor: falló la acción física en el paso $currentStep")
                if (currentStep >= maxSteps) {
                    onComplete(action, false)
                    return
                }
                stepHistory.add(if (action is AgentAction.TypeText)
                    "No se pudo escribir el texto. NO pulses Buscar ni Enviar. Primero enfoca de nuevo el campo correcto y reintenta escribir; el campo todavía no contiene la petición."
                    else "Intenté realizar ${action::class.simpleName}, pero no tuvo efecto. Prueba seleccionando otro elemento.")
                // La espera de estabilidad ya ocurrió en runAndSettle (o en settleAfterFailure).
                continue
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

        onClarificationNeeded("No terminé la tarea en los pasos disponibles. ¿Puedes hacer una petición más concreta?")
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

/** Política por defecto: solo las reglas fijas; lo demás va a la nube (comportamiento anterior a la Fase 2). */
internal object RulesOnlyRoutePolicy : GoalRoutePolicy {
    override suspend fun route(goal: String, onStatus: (String) -> Unit): GoalRoute =
        LocalIntentResolver.resolve(goal)?.let { GoalRoute.Local(it, GoalRoute.Source.RULES) } ?: GoalRoute.Cloud
}
