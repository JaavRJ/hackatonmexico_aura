package com.aura.mvp.orchestration

import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.LLMGateway
import com.aura.mvp.orchestration.agent.SystemSetting
import com.aura.mvp.system.accessibility.AuraAccessibilityService
import com.aura.mvp.system.accessibility.ScreenState
import com.aura.mvp.system.accessibility.ScreenTreeSerializer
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
        val fastPathAction = resolveLocalFastPath(goal)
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
        val maxSteps = 8
        var currentStep = 0
        var isTouchLockActive = false
        var lastAction: AgentAction? = null

        while (currentStep < maxSteps) {
            currentStep++

            // 1. Percepción: espera dinámica a que la pantalla esté lista con nodos interactivos
            var screenState: ScreenState? = null
            val isAfterLaunch = lastAction is AgentAction.DiagnoseAndLaunchApp
            val maxWaitMs = if (isAfterLaunch) 4500L else 1200L
            val pollIntervalMs = 250L
            var waitedMs = 0L

            while (waitedMs <= maxWaitMs) {
                val root = service.getScreenRoot()
                val isLauncher = root?.packageName?.toString()?.contains("launcher") == true
                val isAura = root?.packageName?.toString() == service.packageName

                // Si acabamos de abrir una app, esperamos hasta que la ventana activa no sea el launcher ni Aura
                if (root != null && !isAura && (!isAfterLaunch || !isLauncher)) {
                    val serializer = ScreenTreeSerializer()
                    val candidate = serializer.serialize(root)
                    if (candidate.nodes.isNotEmpty()) {
                        screenState = candidate
                        Timber.d("SingleStepExecutor: paso $currentStep — árbol capturado en ${waitedMs}ms: ${candidate.nodes.size} nodos, pkg=${candidate.activePackage}")
                        break
                    }
                }
                kotlinx.coroutines.delay(pollIntervalMs)
                waitedMs += pollIntervalMs
            }

            if (screenState == null || screenState.nodes.isEmpty()) {
                val root = service.getScreenRoot()
                screenState = if (root != null) {
                    ScreenTreeSerializer().serialize(root)
                } else {
                    ScreenState(fromAccessibilityTree = false)
                }
                Timber.w("SingleStepExecutor: paso $currentStep — estado tras espera: ${screenState.nodes.size} nodos, pkg=${screenState.activePackage}")

                // Si la pantalla sigue vacía tras lanzar una app, dar una pequeña prórroga extra por si está terminando de cargar
                if (screenState.nodes.isEmpty() && isAfterLaunch) {
                    Timber.w("SingleStepExecutor: ventana aún sin nodos tras abrir app, esperando 1.5s extra...")
                    kotlinx.coroutines.delay(1500L)
                    val retryRoot = service.getScreenRoot()
                    if (retryRoot != null) {
                        val candidate = ScreenTreeSerializer().serialize(retryRoot)
                        if (candidate.nodes.isNotEmpty()) {
                            screenState = candidate
                            Timber.i("SingleStepExecutor: reintento exitoso: ${screenState.nodes.size} nodos, pkg=${screenState.activePackage}")
                        }
                    }
                }
            }

            // 2. Decisión (LLM)
            val action = try {
                llmGateway.decideNextStep(
                    goal = goal,
                    screenState = screenState,
                    stepHistory = stepHistory
                )
            } catch (e: Exception) {
                Timber.e(e, "SingleStepExecutor: error consultando el LLM en paso $currentStep")
                onError("No se pudo contactar al asistente. Verifica tu conexión a internet.")
                return
            }

            if (action == null) {
                Timber.w("SingleStepExecutor: el LLM no devolvió una acción válida en paso $currentStep")
                onError("El asistente no entendió la instrucción. Intenta decirla de otra forma.")
                return
            }

            lastAction = action
            Timber.i("SingleStepExecutor: paso $currentStep — acción decidida: ${action::class.simpleName}")

            // 3. Casos terminales
            if (action is AgentAction.RequestClarification) {
                onClarificationNeeded(action.message)
                return
            }

            if (action is AgentAction.GoalReached) {
                Timber.i("SingleStepExecutor: objetivo alcanzado en paso $currentStep: '${action.summary}'")
                onComplete(action, true)
                return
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
                    val label = screenState.nodes.find { it.nodeId == action.elementId }?.let { it.text ?: it.contentDescription }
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
                    val label = screenState.nodes.find { it.nodeId == action.elementId }?.let { it.text ?: it.contentDescription }
                    if (label != null) "Toqué '$label' (${action.elementId})" else "Toqué el elemento ${action.elementId ?: "en coordenadas"}"
                }
                is AgentAction.TypeText -> "Escribí '${action.text}'"
                is AgentAction.Scroll -> "Desplacé la pantalla ${action.direction}"
                is AgentAction.GoBack -> "Retrocedí una pantalla"
                is AgentAction.DiagnoseAndLaunchApp -> "Abrí la aplicación ${action.appName}"
                is AgentAction.ToggleSystemSetting -> "Cambié ajuste ${action.setting}"
                is AgentAction.OpenNotifications -> "Abrí el panel de notificaciones"
                is AgentAction.OpenQuickSettings -> "Abrí ajustes rápidos"
                is AgentAction.GoHome -> "Fui al inicio"
                else -> action::class.simpleName ?: "Acción ejecutada"
            }
            stepHistory.add(historyEntry)
        }

        // Si se agotó el límite de pasos
        val finalAction = lastAction ?: AgentAction.GoalReached("Tarea completada")
        onComplete(finalAction, true)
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

    /**
     * Resuelve comandos directos y predecibles (abrir apps, linterna, ir al inicio, etc.)
     * sin necesidad de consultar al LLM en la nube, garantizando respuesta instantánea (0ms)
     * e inmunidad a fallos de red.
     */
    private fun resolveLocalFastPath(goal: String): AgentAction? {
        val clean = goal.trim().lowercase()
            .replace("á", "a").replace("é", "e").replace("í", "i").replace("ó", "o").replace("ú", "u")

        // 1. Pantalla principal / Atrás
        if (clean in listOf("inicio", "ir al inicio", "ve al inicio", "ir a inicio", "vete al inicio", "pantalla principal", "home", "ir a la pantalla principal", "vete al home")) {
            return AgentAction.GoHome
        }
        if (clean in listOf("atras", "regresar", "volver", "ve atras", "dale atras")) {
            return AgentAction.GoBack
        }

        // 2. Notificaciones / Ajustes rápidos
        if (clean in listOf("notificaciones", "abre notificaciones", "abrir notificaciones", "abre las notificaciones", "baja las notificaciones", "panel de notificaciones")) {
            return AgentAction.OpenNotifications
        }
        if (clean in listOf("ajustes rapidos", "abre ajustes rapidos", "abrir ajustes rapidos", "panel rapido")) {
            return AgentAction.OpenQuickSettings
        }

        // 3. Linterna
        if (clean.contains("linterna") || clean.contains("antorcha") || clean.contains("luz")) {
            val isOff = clean.contains("apaga") || clean.contains("desactiva") || clean.contains("quitar")
            val isOn = clean.contains("prende") || clean.contains("enciende") || clean.contains("activa") || clean.contains("pon") || clean.contains("abre")
            if (isOff) return AgentAction.ToggleSystemSetting(SystemSetting.FLASHLIGHT, false)
            if (isOn) return AgentAction.ToggleSystemSetting(SystemSetting.FLASHLIGHT, true)
        }

        // 4. Nombre directo de aplicación (ej: "whatsapp", "youtube", "la camara")
        val directApps = setOf(
            "whatsapp", "whats", "wasap", "guasap", "facebook", "feis", "face",
            "instagram", "insta", "youtube", "yutu", "yutub", "tiktok", "spotify",
            "netflix", "uber", "didi", "mercado libre", "mercadolibre", "amazon",
            "gmail", "correo", "maps", "google maps", "fotos", "galeria", "chrome",
            "calculadora", "camara", "ajustes", "configuracion", "telefono", "reloj", "contactos"
        )
        val candidateWithoutArticle = clean
            .replace(Regex("^(el|la|los|las|un|una|mi)\\s+"), "")
            .replace(Regex("^(app|aplicacion|programa)\\s+(de\\s+)?"), "")
            .trim()

        if (candidateWithoutArticle in directApps) {
            return AgentAction.DiagnoseAndLaunchApp(appName = candidateWithoutArticle)
        }

        // 5. Apertura directa con verbos ("abre whatsapp", "abrir facebook", "pon youtube", "entra a ajustes", etc.)
        val openMatch = Regex("^(abre|abrir|pon|poner|inicia|iniciar|lanza|lanzar|entra a|entrar a|open|launch)\\s+(el\\s+|la\\s+|los\\s+|las\\s+|mi\\s+)?(app\\s+de\\s+|aplicacion\\s+de\\s+)?([a-z0-9_\\s]+)$")
            .find(clean)

        if (openMatch != null) {
            val rawTarget = openMatch.groupValues[4].trim()
            // Evitamos falsos positivos para comandos compuestos (ej: "abre whatsapp y escribe hola")
            if (!rawTarget.contains(" y ") && !rawTarget.contains(" para ") && !rawTarget.contains(" pero ") && rawTarget.split(" ").size <= 3) {
                return AgentAction.DiagnoseAndLaunchApp(appName = rawTarget)
            }
        }

        return null
    }
}
