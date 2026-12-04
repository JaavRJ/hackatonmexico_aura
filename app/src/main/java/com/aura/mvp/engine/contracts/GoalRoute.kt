package com.aura.mvp.engine.contracts

import com.aura.mvp.orchestration.agent.AgentAction

// ── Fase 2: a dónde va cada petición (local o nube) ───────────────────────────────────────────

/** Preferencia de la persona (PLAN §6). Se guarda en AssistantPreferences. */
enum class ModelPreference {
    /** Predeterminado: lo corto en el teléfono si hace falta, lo demás en la nube. */
    LOCAL_AND_CLOUD,
    /** Privacidad total: nada sale del teléfono. Solo funcionan las acciones locales. */
    LOCAL_ONLY
}

fun interface NetworkMonitor {
    /** true si hay una red con internet validada (NET_CAPABILITY_VALIDATED). */
    fun isOnline(): Boolean
}

/** Decisión de la política para una petición. */
sealed interface GoalRoute {
    /** Se resuelve sin nube con una sola acción (reglas fijas o Gemma). */
    data class Local(val action: AgentAction, val source: Source) : GoalRoute

    /** Va al ciclo de navegación con el modelo en la nube (comportamiento de hoy). */
    data object Cloud : GoalRoute

    /** No se puede hacer ahora; [message] se muestra y se dice tal cual (textos en AuraTexts). */
    data class Unavailable(val message: String) : GoalRoute

    enum class Source { RULES, LOCAL_MODEL }
}

/**
 * Política de la Fase 2 (la implementa DefaultGoalRoutePolicy):
 * 1. Reglas fijas (`LocalIntentResolver`) primero, siempre: 0 ms, sin modelo.
 * 2. Con internet y preferencia LOCAL_AND_CLOUD → Cloud (Gemma no se interpone: añadiría 4–6 s).
 * 3. Sin internet o con LOCAL_ONLY → Gemma (`IntentParser`) si el modelo está descargado:
 *    OPEN_APP con app → Local(DiagnoseAndLaunchApp); lo demás → Unavailable con un texto claro.
 * 4. Sin internet y sin modelo → Unavailable que sugiere descargarlo.
 *
 * [onStatus] avisa al overlay mientras se carga o piensa el modelo local («Pensando sin internet…»).
 * Nunca lanza salvo CancellationException.
 */
interface GoalRoutePolicy {
    suspend fun route(goal: String, onStatus: (String) -> Unit = {}): GoalRoute
}
