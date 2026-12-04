package com.aura.mvp.engine.fakes

import com.aura.mvp.engine.contracts.IntentKind
import com.aura.mvp.engine.contracts.NodeSelector
import com.aura.mvp.engine.contracts.ParsedIntent
import com.aura.mvp.engine.contracts.Routine
import com.aura.mvp.engine.contracts.RoutineMatch
import com.aura.mvp.engine.contracts.RoutineMatcher
import com.aura.mvp.engine.contracts.RoutineRecorder
import com.aura.mvp.engine.contracts.RoutineRunResult
import com.aura.mvp.engine.contracts.RoutineRunner
import com.aura.mvp.engine.contracts.RoutineStep
import com.aura.mvp.engine.contracts.RoutineStore
import com.aura.mvp.engine.contracts.RoutineVerification
import com.aura.mvp.engine.contracts.ScreenSignature
import com.aura.mvp.engine.contracts.ScreenSigner
import com.aura.mvp.engine.contracts.missingParameters
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.system.accessibility.ScreenState

/** Fakes compartidos de la Fase 3 (contratos de engine/contracts/Routines.kt). */

val WA_HOME = ScreenSignature("com.whatsapp", "wa_home")
val WA_SEARCH = ScreenSignature("com.whatsapp", "wa_search")
val WA_CHAT = ScreenSignature("com.whatsapp", "wa_chat")

/** La rutina de ejemplo de PLAN §7. */
fun sampleWhatsAppRoutine(
    successes: Int = 7,
    consecutiveFailures: Int = 0,
    enabled: Boolean = true
) = Routine(
    id = "whatsapp.enviar_mensaje",
    intent = IntentKind.SEND_MESSAGE,
    appPackage = "com.whatsapp",
    parameters = listOf("contacto", "mensaje"),
    steps = listOf(
        RoutineStep.OpenApp("com.whatsapp"),
        RoutineStep.Tap(NodeSelector(resourceId = "com.whatsapp:id/menuitem_search"), expectedScreen = WA_HOME),
        RoutineStep.Type(NodeSelector(resourceId = "com.whatsapp:id/search_input"), "{contacto}", WA_SEARCH),
        RoutineStep.Tap(NodeSelector(text = "{contacto}", textContains = true), expectedScreen = WA_SEARCH),
        RoutineStep.Type(NodeSelector(resourceId = "com.whatsapp:id/entry"), "{mensaje}", WA_CHAT),
        RoutineStep.Tap(NodeSelector(resourceId = "com.whatsapp:id/send"), expectedScreen = WA_CHAT, final = true)
    ),
    verification = RoutineVerification.TextVisible("{mensaje}"),
    successes = successes,
    consecutiveFailures = consecutiveFailures,
    enabled = enabled,
    seed = true,
    description = "Mandar un WhatsApp"
)

fun sampleSendIntent(contact: String = "Laura", message: String = "ya llegué") =
    ParsedIntent(IntentKind.SEND_MESSAGE, app = "WhatsApp", params = mapOf("contacto" to contact, "mensaje" to message))

/** Firma = paquete + actividad (suficiente para pruebas del runner sin T-31). */
class FakeScreenSigner : ScreenSigner {
    override fun signatureOf(state: ScreenState) =
        ScreenSignature(state.activePackage.orEmpty(), state.activeActivity.orEmpty())
}

/** En memoria, con la regla de desactivación del contrato. */
class FakeRoutineStore(initial: List<Routine> = emptyList()) : RoutineStore {
    val routines = initial.associateBy { it.id }.toMutableMap()
    override suspend fun all() = routines.values.toList()
    override suspend fun find(intent: IntentKind, appPackage: String) =
        routines.values.firstOrNull { it.intent == intent && it.appPackage == appPackage && it.enabled }
    override suspend fun save(routine: Routine) { routines[routine.id] = routine }
    override suspend fun delete(id: String) { routines.remove(id) }
    override suspend fun recordResult(id: String, success: Boolean): Routine? {
        val r = routines[id] ?: return null
        val updated = if (success) {
            r.copy(successes = r.successes + 1, consecutiveFailures = 0)
        } else {
            val c = r.consecutiveFailures + 1
            r.copy(failures = r.failures + 1, consecutiveFailures = c, enabled = c < Routine.MAX_CONSECUTIVE_FAILURES)
        }
        routines[id] = updated
        return updated
    }
}

class FakeRoutineRecorder(var result: Routine? = null) : RoutineRecorder {
    var goal: String? = null
    val steps = mutableListOf<AgentAction>()
    var finished: Boolean? = null
    var cancelled = false
    override fun start(goal: String, intent: ParsedIntent?) { this.goal = goal; steps.clear() }
    override fun onStepExecuted(before: ScreenState, action: AgentAction, after: ScreenState?) { steps += action }
    override fun finish(success: Boolean): Routine? { finished = success; return if (success) result else null }
    override fun cancel() { cancelled = true }
}

class FakeRoutineRunner(var result: RoutineRunResult = RoutineRunResult.Completed) : RoutineRunner {
    val runs = mutableListOf<Pair<String, Map<String, String>>>()
    override suspend fun run(
        routine: Routine,
        args: Map<String, String>,
        goal: String,
        confirm: suspend (question: String) -> Boolean,
        onStatus: (String) -> Unit
    ): RoutineRunResult {
        runs += routine.id to args
        return result
    }
}

/** Busca en un [FakeRoutineStore] por intención y app, y exige todos los parámetros. */
class FakeRoutineMatcher(private val store: FakeRoutineStore) : RoutineMatcher {
    override suspend fun match(intent: ParsedIntent, appPackage: String): RoutineMatch? {
        val routine = store.find(intent.kind, appPackage) ?: return null
        return if (routine.missingParameters(intent.params).isEmpty()) RoutineMatch(routine, intent.params) else null
    }
}
