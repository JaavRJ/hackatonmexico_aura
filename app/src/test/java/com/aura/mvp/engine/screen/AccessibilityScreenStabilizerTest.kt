package com.aura.mvp.engine.screen

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccessibilityScreenStabilizerTest {

    private fun source() = MutableSharedFlow<Long>(extraBufferCapacity = 64)

    @Test
    fun `estable tras 300 ms sin eventos`() = runTest {
        val s = AccessibilityScreenStabilizer(source())
        assertTrue(s.awaitStable(300, 3_000))
        assertEquals(300L, currentTime)
    }

    @Test
    fun `un evento a los 200 ms reinicia la ventana`() = runTest {
        val src = source()
        val s = AccessibilityScreenStabilizer(src)
        launch { delay(200); src.emit(1L) }
        assertTrue(s.awaitStable(300, 3_000))
        assertEquals(500L, currentTime)
    }

    @Test
    fun `eventos continuos devuelven false justo en el timeout`() = runTest {
        val src = source()
        val s = AccessibilityScreenStabilizer(src)
        val ticker = launch { while (true) { delay(100); src.emit(0L) } }
        assertFalse(s.awaitStable(300, 1_000))
        assertEquals(1_000L, currentTime)
        ticker.cancel()
    }

    @Test
    fun `la cancelacion se respeta`() = runTest {
        val src = source()
        val s = AccessibilityScreenStabilizer(src)
        val job = async(start = CoroutineStart.UNDISPATCHED) { s.awaitStable(300, 3_000) }
        delay(100)
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(100L, currentTime)
        assertEquals(0, src.subscriptionCount.value)
    }

    @Test
    fun `quietMs mayor o igual al timeout devuelve false`() = runTest {
        val s = AccessibilityScreenStabilizer(source())
        assertFalse(s.awaitStable(500, 300))
        assertEquals(300L, currentTime)
    }
}
