package com.aura.mvp.engine.local

import com.aura.mvp.engine.contracts.GoalRoute
import com.aura.mvp.engine.contracts.IntentKind
import com.aura.mvp.engine.contracts.IntentParser
import com.aura.mvp.engine.contracts.LocalBackend
import com.aura.mvp.engine.contracts.LocalModelStatus
import com.aura.mvp.engine.contracts.ModelPreference
import com.aura.mvp.engine.contracts.ParsedIntent
import com.aura.mvp.engine.fakes.FakeIntentParser
import com.aura.mvp.engine.fakes.FakeNetworkMonitor
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.presentation.AuraTexts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class DefaultGoalRoutePolicyTest {

    private val ready = LocalModelStatus.Ready(LocalBackend.CPU)

    private class H(
        online: Boolean = false,
        var pref: ModelPreference = ModelPreference.LOCAL_AND_CLOUD,
        var status: LocalModelStatus = LocalModelStatus.Downloaded,
        result: ParsedIntent? = null,
        rule: AgentAction? = null,
        parser: IntentParser? = null
    ) {
        val net = FakeNetworkMonitor(online)
        val fake = FakeIntentParser(result)
        val statuses = mutableListOf<String>()
        val policy = DefaultGoalRoutePolicy(
            rules = { rule },
            network = net,
            preference = { pref },
            modelStatus = { status },
            parser = parser ?: fake
        )
        suspend fun route(goal: String = "hola") = policy.route(goal) { statuses += it }
    }

    @Test fun `las reglas ganan online sin llamar al parser`() = runTest {
        val h = H(online = true, rule = AgentAction.GoHome)
        assertEquals(GoalRoute.Local(AgentAction.GoHome, GoalRoute.Source.RULES), h.route())
        assertTrue(h.fake.calls.isEmpty())
    }

    @Test fun `las reglas ganan offline y LOCAL_ONLY sin llamar al parser`() = runTest {
        val h = H(online = false, pref = ModelPreference.LOCAL_ONLY, rule = AgentAction.GoBack)
        assertEquals(GoalRoute.Local(AgentAction.GoBack, GoalRoute.Source.RULES), h.route())
        assertTrue(h.fake.calls.isEmpty())
        assertTrue(h.statuses.isEmpty())
    }

    @Test fun `online con LOCAL_AND_CLOUD va a la nube sin tocar el parser`() = runTest {
        val h = H(online = true, status = ready)
        assertEquals(GoalRoute.Cloud, h.route())
        assertTrue(h.fake.calls.isEmpty())
        assertTrue(h.statuses.isEmpty())
    }

    @Test fun `offline con modelo y OPEN_APP abre la app`() = runTest {
        for (st in listOf(LocalModelStatus.Downloaded, LocalModelStatus.Verifying, ready, LocalModelStatus.Loading)) {
            val h = H(status = st, result = ParsedIntent(IntentKind.OPEN_APP, app = "  WhatsApp "))
            assertEquals(
                GoalRoute.Local(AgentAction.DiagnoseAndLaunchApp("WhatsApp"), GoalRoute.Source.LOCAL_MODEL),
                h.route("abre whats")
            )
            assertEquals(listOf("abre whats"), h.fake.calls)
        }
    }

    @Test fun `OPEN_APP sin app es no disponible`() = runTest {
        for (app in listOf(null, "  ")) {
            val h = H(result = ParsedIntent(IntentKind.OPEN_APP, app = app))
            assertEquals(GoalRoute.Unavailable(AuraTexts.offlineNotUnderstood(true)), h.route())
        }
    }

    @Test fun `SEND_MESSAGE con y sin contacto`() = runTest {
        val con = H(result = ParsedIntent(IntentKind.SEND_MESSAGE, params = mapOf("contacto" to "Mamá"))).route()
        assertEquals(GoalRoute.Unavailable(AuraTexts.offlineCannotSendMessage(true, "Mamá")), con)
        assertTrue((con as GoalRoute.Unavailable).message.contains("Mamá"))
        val sin = H(result = ParsedIntent(IntentKind.SEND_MESSAGE)).route() as GoalRoute.Unavailable
        assertEquals(AuraTexts.offlineCannotSendMessage(true, null), sin.message)
        assertFalse(sin.message.contains(" a "))
    }

    @Test fun `SEARCH OTHER y null son no disponibles`() = runTest {
        assertEquals(GoalRoute.Unavailable(AuraTexts.offlineCannotSearch(true)),
            H(result = ParsedIntent(IntentKind.SEARCH, params = mapOf("consulta" to "x"))).route())
        assertEquals(GoalRoute.Unavailable(AuraTexts.offlineNotUnderstood(true)),
            H(result = ParsedIntent(IntentKind.OTHER)).route())
        assertEquals(GoalRoute.Unavailable(AuraTexts.offlineNotUnderstood(true)), H(result = null).route())
    }

    @Test fun `un parser que lanza se trata como null`() = runTest {
        val boom = object : IntentParser {
            override suspend fun parseIntent(transcript: String): ParsedIntent? = error("falla")
        }
        assertEquals(GoalRoute.Unavailable(AuraTexts.offlineNotUnderstood(true)), H(parser = boom).route())
    }

    @Test fun `la cancelacion se propaga`() = runTest {
        val cancel = object : IntentParser {
            override suspend fun parseIntent(transcript: String): ParsedIntent? = throw CancellationException("x")
        }
        assertThrows<CancellationException> { H(parser = cancel).route() }
    }

    @Test fun `offline sin modelo sugiere activar el modo sin internet y no llama al parser`() = runTest {
        val estados = listOf(
            LocalModelStatus.NotDownloaded, LocalModelStatus.Downloading(1, 2), LocalModelStatus.Failed("x", true)
        )
        for (st in estados) {
            val h = H(status = st, result = ParsedIntent(IntentKind.OPEN_APP, app = "x"))
            val r = h.route() as GoalRoute.Unavailable
            assertEquals(AuraTexts.offlineSimpleOnly(true), r.message)
            assertTrue(r.message.contains("Usar AURA sin internet"))
            assertTrue(h.fake.calls.isEmpty())
            assertTrue(h.statuses.isEmpty())
        }
    }

    @Test fun `LOCAL_ONLY online se comporta como offline y no dice sin internet`() = runTest {
        val sinModelo = H(online = true, pref = ModelPreference.LOCAL_ONLY, status = LocalModelStatus.NotDownloaded)
        val msg = (sinModelo.route() as GoalRoute.Unavailable).message
        assertFalse(msg.contains("sin internet", ignoreCase = true))
        assertTrue(msg.contains("Solo en el teléfono"))

        val conModelo = H(online = true, pref = ModelPreference.LOCAL_ONLY, status = ready,
            result = ParsedIntent(IntentKind.OPEN_APP, app = "Chrome"))
        assertEquals(GoalRoute.Local(AgentAction.DiagnoseAndLaunchApp("Chrome"), GoalRoute.Source.LOCAL_MODEL),
            conModelo.route())
        assertEquals(listOf(AuraTexts.THINKING_LOCAL_ONLY), conModelo.statuses)

        val otros = listOf(
            ParsedIntent(IntentKind.SEARCH), ParsedIntent(IntentKind.OTHER), ParsedIntent(IntentKind.SEND_MESSAGE), null
        )
        for (p in otros) {
            val m = (H(online = true, pref = ModelPreference.LOCAL_ONLY, result = p).route() as GoalRoute.Unavailable).message
            assertFalse(m.contains("sin internet", ignoreCase = true))
        }
    }

    @Test fun `onStatus recibe pensando solo cuando se llama al parser`() = runTest {
        val h = H(result = ParsedIntent(IntentKind.OTHER))
        h.route()
        assertEquals(listOf(AuraTexts.THINKING_OFFLINE), h.statuses)
        assertEquals(1, h.fake.calls.size)
    }

    @Test fun `reglas que lanzan dan no disponible`() = runTest {
        val policy = DefaultGoalRoutePolicy({ error("falla") }, FakeNetworkMonitor(true), { ModelPreference.LOCAL_AND_CLOUD },
            { ready }, FakeIntentParser())
        assertEquals(GoalRoute.Unavailable(AuraTexts.offlineNotUnderstood(true)), policy.route("x"))
    }

    @Test fun `LOCAL_ONLY sin internet con modelo`() = runTest {
        val ok = H(online = false, pref = ModelPreference.LOCAL_ONLY, status = ready,
            result = ParsedIntent(IntentKind.OPEN_APP, app = "Chrome"))
        assertEquals(GoalRoute.Local(AgentAction.DiagnoseAndLaunchApp("Chrome"), GoalRoute.Source.LOCAL_MODEL), ok.route())
        assertEquals(listOf(AuraTexts.THINKING_OFFLINE), ok.statuses)
        val no = H(online = false, pref = ModelPreference.LOCAL_ONLY, status = ready, result = ParsedIntent(IntentKind.SEARCH))
        assertTrue((no.route() as GoalRoute.Unavailable).message.contains("internet"))
    }

    @Test fun `onStatus se llama antes del parser`() = runTest {
        val orden = mutableListOf<String>()
        val parser = object : IntentParser {
            override suspend fun parseIntent(transcript: String): ParsedIntent? { orden += "parser"; return null }
        }
        H(parser = parser).policy.route("x") { orden += "status" }
        assertEquals(listOf("status", "parser"), orden)
    }
}
