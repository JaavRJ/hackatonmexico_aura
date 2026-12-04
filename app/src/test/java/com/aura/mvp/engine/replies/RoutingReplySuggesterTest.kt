package com.aura.mvp.engine.replies

import org.junit.jupiter.api.Assertions.assertThrows
import kotlinx.coroutines.CancellationException
import com.aura.mvp.engine.contracts.LocalBackend
import com.aura.mvp.engine.contracts.LocalModelStatus
import com.aura.mvp.engine.contracts.ModelPreference
import com.aura.mvp.engine.fakes.FakeNetworkMonitor
import com.aura.mvp.engine.fakes.FakeReplySuggester
import com.aura.mvp.engine.fakes.sampleChat
import com.aura.mvp.engine.contracts.IncomingChat
import com.aura.mvp.engine.contracts.ReplySuggester
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@kotlinx.coroutines.ExperimentalCoroutinesApi
class RoutingReplySuggesterTest {

    private val localReplies = listOf("l1", "l2", "l3")
    private val cloudReplies = listOf("c1", "c2", "c3")

    private class Setup(
        status: LocalModelStatus,
        pref: ModelPreference,
        online: Boolean,
        localResult: List<String>?
    ) {
        val local = FakeReplySuggester(localResult, isLocal = true)
        val cloud = FakeReplySuggester(listOf("c1", "c2", "c3"), isLocal = false)
        val router = RoutingReplySuggester(local, cloud, { pref }, { status }, FakeNetworkMonitor(online))
        fun run() = runBlocking { router.suggest(sampleChat()) }
    }

    private val available = listOf(
        LocalModelStatus.Downloaded, LocalModelStatus.Verifying, LocalModelStatus.Loading, LocalModelStatus.Ready(LocalBackend.GPU)
    )
    private val unavailable = listOf(
        LocalModelStatus.NotDownloaded, LocalModelStatus.Downloading(1, 2), LocalModelStatus.Failed("x", true)
    )

    private val ready = LocalModelStatus.Ready(LocalBackend.GPU)
    private val availableNotReady = available.filter { it !is LocalModelStatus.Ready }

    @Test fun `modelo Ready y responde usa solo local`() {
        for (pref in ModelPreference.values()) for (online in listOf(true, false)) {
            val s = Setup(ready, pref, online, localReplies)
            assertEquals(localReplies, s.run())
            assertEquals(0, s.cloud.calls.size)
            assertTrue(s.router.isLocal)
        }
    }

    @Test fun `ayudante no Ready con LOCAL_AND_CLOUD e internet va primero a la nube`() {
        for (st in availableNotReady) {
            val s = Setup(st, ModelPreference.LOCAL_AND_CLOUD, true, localReplies)
            assertEquals(cloudReplies, s.run())
            assertEquals(1, s.cloud.calls.size)
            assertEquals(0, s.local.calls.size)
        }
    }

    @Test fun `nube primero cae al local si la nube da null`() {
        for (st in availableNotReady) {
            val s = Setup(st, ModelPreference.LOCAL_AND_CLOUD, true, localReplies)
            val cloudNull = FakeReplySuggester(null, isLocal = false)
            val r = RoutingReplySuggester(s.local, cloudNull, { ModelPreference.LOCAL_AND_CLOUD }, { st }, FakeNetworkMonitor(true))
            assertEquals(localReplies, runBlocking { r.suggest(sampleChat()) })
            assertEquals(1, cloudNull.calls.size)
            assertEquals(1, s.local.calls.size)
        }
    }

    @Test fun `ayudante no Ready sin internet o LOCAL_ONLY usa solo local`() {
        for (st in availableNotReady) for ((pref, online) in listOf(
            ModelPreference.LOCAL_AND_CLOUD to false, ModelPreference.LOCAL_ONLY to true, ModelPreference.LOCAL_ONLY to false
        )) {
            val s = Setup(st, pref, online, localReplies)
            assertEquals(localReplies, s.run())
            assertEquals(0, s.cloud.calls.size)
        }
    }

    @Test fun `replyCloudFirst solo con LOCAL_AND_CLOUD, internet y modelo no Ready`() {
        for (st in available + unavailable) for (pref in ModelPreference.values()) for (online in listOf(true, false)) {
            val expected = pref == ModelPreference.LOCAL_AND_CLOUD && online && st !is LocalModelStatus.Ready
            assertEquals(expected, replyCloudFirst(pref, online, st))
        }
    }

    @Test fun `local null pasa a la nube solo si se permite`() {
        for (st in available) for (pref in ModelPreference.values()) for (online in listOf(true, false)) {
            val s = Setup(st, pref, online, null)
            val allowed = pref == ModelPreference.LOCAL_AND_CLOUD && online
            assertEquals(if (allowed) cloudReplies else null, s.run())
            assertEquals(if (allowed) 1 else 0, s.cloud.calls.size)
        }
    }

    @Test fun `timeout del local sigue a la nube de respaldo con modelo Ready`() = runTest {
        val cloud = FakeReplySuggester(cloudReplies, isLocal = false)
        val r = RoutingReplySuggester(object : ReplySuggester {
            override val isLocal = true
            override suspend fun suggest(chat: IncomingChat): List<String>? { delay(1_000_000); return localReplies }
        }, cloud, { ModelPreference.LOCAL_AND_CLOUD }, { ready }, FakeNetworkMonitor(true), 45_000)
        assertEquals(cloudReplies, r.suggest(sampleChat()))
        assertEquals(45_000L, currentTime)
        assertEquals(1, cloud.calls.size)
    }

    @Test fun `timeout del local con LOCAL_ONLY da null sin nube`() = runTest {
        val cloud = FakeReplySuggester(cloudReplies, isLocal = false)
        val r = RoutingReplySuggester(object : ReplySuggester {
            override val isLocal = true
            override suspend fun suggest(chat: IncomingChat): List<String>? { delay(1_000_000); return localReplies }
        }, cloud, { ModelPreference.LOCAL_ONLY }, { ready }, FakeNetworkMonitor(true), 45_000)
        assertNull(r.suggest(sampleChat()))
        assertEquals(0, cloud.calls.size)
    }

    @Test fun `sin ayudante usa la nube solo con LOCAL_AND_CLOUD y red`() {
        for (st in unavailable) for (pref in ModelPreference.values()) for (online in listOf(true, false)) {
            val s = Setup(st, pref, online, localReplies)
            val allowed = pref == ModelPreference.LOCAL_AND_CLOUD && online
            assertEquals(if (allowed) cloudReplies else null, s.run())
            assertEquals(0, s.local.calls.size)
            assertEquals(if (allowed) 1 else 0, s.cloud.calls.size)
            assertFalse(s.router.isLocal)
        }
    }

    @Test fun `LOCAL_ONLY nunca llama a la nube`() {
        for (st in available + unavailable) for (online in listOf(true, false)) for (res in listOf(localReplies, null)) {
            val s = Setup(st, ModelPreference.LOCAL_ONLY, online, res)
            s.run()
            assertEquals(0, s.cloud.calls.size)
        }
    }

    @Test fun `excepcion del sugeridor es null`() {
        val boom = object : com.aura.mvp.engine.contracts.ReplySuggester {
            override val isLocal = true
            override suspend fun suggest(chat: com.aura.mvp.engine.contracts.IncomingChat): List<String>? = error("x")
        }
        val r = RoutingReplySuggester(boom, FakeReplySuggester(), { ModelPreference.LOCAL_ONLY }, { LocalModelStatus.Downloaded }, FakeNetworkMonitor())
        assertNull(runBlocking { r.suggest(sampleChat()) })
    }

    @Test fun `cancelacion se propaga`() {
        val boom = object : com.aura.mvp.engine.contracts.ReplySuggester {
            override val isLocal = true
            override suspend fun suggest(chat: com.aura.mvp.engine.contracts.IncomingChat): List<String>? = throw CancellationException("x")
        }
        val r = RoutingReplySuggester(boom, FakeReplySuggester(), { ModelPreference.LOCAL_AND_CLOUD }, { LocalModelStatus.Ready(LocalBackend.CPU) }, FakeNetworkMonitor())
        assertThrows(CancellationException::class.java) { runBlocking { r.suggest(sampleChat()) } }
    }

    @Test fun `estado Failed no usa el local y respeta la preferencia`() {
        val failed = LocalModelStatus.Failed("x", false)
        val cloudOk = Setup(failed, ModelPreference.LOCAL_AND_CLOUD, true, localReplies)
        assertEquals(cloudReplies, cloudOk.run())
        assertEquals(0, cloudOk.local.calls.size)
        val localOnly = Setup(failed, ModelPreference.LOCAL_ONLY, true, localReplies)
        assertNull(localOnly.run())
        assertEquals(0, localOnly.cloud.calls.size)
    }
}
