package com.aura.mvp.engine.local

import com.aura.mvp.engine.contracts.GoalRoute
import com.aura.mvp.engine.contracts.GoalRoutePolicy
import com.aura.mvp.engine.contracts.IntentKind
import com.aura.mvp.engine.contracts.IntentParser
import com.aura.mvp.engine.contracts.LocalModelStatus
import com.aura.mvp.engine.contracts.ModelPreference
import com.aura.mvp.engine.contracts.NetworkMonitor
import com.aura.mvp.engine.contracts.ParsedIntent
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.presentation.AuraTexts
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/** Política de la Fase 2 (ver KDoc de [GoalRoutePolicy]). Todas las dependencias se inyectan. */
class DefaultGoalRoutePolicy(
    private val rules: (String) -> AgentAction?,
    private val network: NetworkMonitor,
    private val preference: () -> ModelPreference,
    private val modelStatus: () -> LocalModelStatus,
    private val parser: IntentParser
) : GoalRoutePolicy {

    override suspend fun route(goal: String, onStatus: (String) -> Unit): GoalRoute {
        var offline = true
        val route = try {
            decide(goal, onStatus) { offline = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w("La política falló: %s", e::class.simpleName)
            GoalRoute.Unavailable(AuraTexts.offlineNotUnderstood(offline))
        }
        Timber.i("Ruta elegida: %s", describe(route))
        return route
    }

    private suspend fun decide(goal: String, onStatus: (String) -> Unit, setOffline: (Boolean) -> Unit): GoalRoute {
        rules(goal)?.let { return GoalRoute.Local(it, GoalRoute.Source.RULES) }

        val pref = preference()
        val online = network.isOnline()
        if (online && pref == ModelPreference.LOCAL_AND_CLOUD) return GoalRoute.Cloud

        val offline = !online
        setOffline(offline)
        val available = when (modelStatus()) {
            // Verifying: ensureLoaded() espera a que termine la comprobación inicial y luego carga.
            LocalModelStatus.Downloaded, LocalModelStatus.Verifying, LocalModelStatus.Loading, is LocalModelStatus.Ready -> true
            LocalModelStatus.NotDownloaded, is LocalModelStatus.Downloading, is LocalModelStatus.Failed -> false
        }
        if (!available) return GoalRoute.Unavailable(AuraTexts.offlineSimpleOnly(offline))

        onStatus(if (offline) AuraTexts.THINKING_OFFLINE else AuraTexts.THINKING_LOCAL_ONLY)
        val intent: ParsedIntent? = try {
            parser.parseIntent(goal)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w("El intérprete local falló: %s", e::class.simpleName)
            null
        }

        return when (intent?.kind) {
            IntentKind.OPEN_APP -> {
                val app = intent.app?.trim().orEmpty()
                if (app.isEmpty()) GoalRoute.Unavailable(AuraTexts.offlineNotUnderstood(offline))
                else GoalRoute.Local(AgentAction.DiagnoseAndLaunchApp(appName = app), GoalRoute.Source.LOCAL_MODEL)
            }
            IntentKind.SEND_MESSAGE ->
                GoalRoute.Unavailable(AuraTexts.offlineCannotSendMessage(offline, intent.params["contacto"]))
            IntentKind.SEARCH -> GoalRoute.Unavailable(AuraTexts.offlineCannotSearch(offline))
            IntentKind.OTHER, null -> GoalRoute.Unavailable(AuraTexts.offlineNotUnderstood(offline))
        }
    }

    private fun describe(route: GoalRoute): String = when (route) {
        is GoalRoute.Local -> "local/${route.source}"
        GoalRoute.Cloud -> "nube"
        is GoalRoute.Unavailable -> "no disponible"
    }
}
