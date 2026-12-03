package com.aura.mvp.engine.replies

import org.junit.jupiter.api.Assertions.assertThrows
import kotlinx.coroutines.CancellationException
import com.aura.mvp.engine.contracts.LocalBackend
import com.aura.mvp.engine.contracts.LocalModelStatus
import com.aura.mvp.engine.contracts.ModelPreference
import com.aura.mvp.engine.fakes.FakeNetworkMonitor
import com.aura.mvp.engine.fakes.FakeReplySuggester
import com.aura.mvp.engine.fakes.sampleChat
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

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

    @Test fun `ayudante disponible y responde usa solo local`() {
        for (st in available) for (pref in ModelPreference.values()) for (online in listOf(true, false)) {
            val s = Setup(st, pref, online, localReplies)
            assertEquals(localReplies, s.run())
            assertEquals(0, s.cloud.calls.size)
            assertTrue(s.router.isLocal)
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
