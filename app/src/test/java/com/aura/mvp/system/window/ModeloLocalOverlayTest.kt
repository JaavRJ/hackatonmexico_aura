package com.aura.mvp.system.window

import android.content.ComponentCallbacks2
import com.aura.mvp.engine.contracts.EngineState
import com.aura.mvp.engine.contracts.LocalModelStatus
import com.aura.mvp.engine.contracts.ModelPreference
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest

class ModeloLocalOverlayTest {
    private val statuses = listOf(
        LocalModelStatus.NotDownloaded, LocalModelStatus.Downloading(1, 2), LocalModelStatus.Verifying,
        LocalModelStatus.Downloaded, LocalModelStatus.Loading,
    )

    @Test fun `con internet y nube no se consulta el estado ni se precarga`() {
        var consultas = 0
        val r = shouldPreloadLocalModel(true, ModelPreference.LOCAL_AND_CLOUD) { consultas++; LocalModelStatus.Downloaded }
        assertFalse(r)
        assertEquals(0, consultas)
    }

    @Test fun `sin internet precarga solo con el modelo en disco`() {
        for (st in statuses) {
            val esperado = st == LocalModelStatus.Downloaded || st == LocalModelStatus.Verifying
            assertEquals(esperado, shouldPreloadLocalModel(false, ModelPreference.LOCAL_AND_CLOUD) { st }, "$st")
        }
    }

    @Test fun `solo en el telefono precarga aunque haya internet`() {
        assertTrue(shouldPreloadLocalModel(true, ModelPreference.LOCAL_ONLY) { LocalModelStatus.Downloaded })
        assertTrue(shouldPreloadLocalModel(false, ModelPreference.LOCAL_ONLY) { LocalModelStatus.Verifying })
        assertFalse(shouldPreloadLocalModel(true, ModelPreference.LOCAL_ONLY) { LocalModelStatus.NotDownloaded })
    }

    @Test fun `el motor ocupado impide liberar`() {
        assertTrue(isEngineBusy(EngineState.Thinking("a", "b")))
        assertTrue(isEngineBusy(EngineState.Acting("a", "b")))
        assertTrue(isEngineBusy(EngineState.NeedsConfirmation("1", "q")))
        assertFalse(isEngineBusy(EngineState.Idle))
        assertFalse(isEngineBusy(EngineState.Cancelled))
        assertFalse(isEngineBusy(EngineState.Failed("x")))
        assertFalse(isEngineBusy(EngineState.Done("ok", true)))
    }

    @Test fun `onTrimMemory libera segun el nivel y la visibilidad`() {
        assertTrue(shouldReleaseOnTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, true))
        assertTrue(shouldReleaseOnTrim(ComponentCallbacks2.TRIM_MEMORY_COMPLETE, true))
        assertFalse(shouldReleaseOnTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, false))
        assertTrue(shouldReleaseOnTrim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, false))
        assertFalse(shouldReleaseOnTrim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, true))
    }

    @Test fun `no se libera con el motor ocupado ni con el modelo cargando`() {
        assertFalse(canReleaseModel(EngineState.Thinking("a", "b"), LocalModelStatus.Downloaded))
        assertFalse(canReleaseModel(EngineState.Idle, LocalModelStatus.Loading))
        assertTrue(canReleaseModel(EngineState.Idle, null))
        assertTrue(canReleaseModel(EngineState.Done("ok", true), LocalModelStatus.Downloaded))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `el temporizador libera tras la inactividad y se puede cancelar`() = runTest {
        var liberado = 0
        val t = IdleReleaseTimer(this, 1000, { true }) { liberado++ }
        t.schedule()
        advanceTimeBy(999); assertEquals(0, liberado)
        advanceTimeBy(2); assertEquals(1, liberado)
        t.schedule(); advanceTimeBy(500); t.cancel(); advanceTimeBy(5000)
        assertEquals(1, liberado)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `el temporizador se reprograma mientras no se pueda liberar`() = runTest {
        var puede = false
        var liberado = 0
        val t = IdleReleaseTimer(this, 1000, { puede }) { liberado++ }
        t.schedule()
        advanceTimeBy(2500); assertEquals(0, liberado)
        puede = true
        advanceTimeBy(1000); assertEquals(1, liberado)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `reprogramar reinicia la cuenta`() = runTest {
        var liberado = 0
        val t = IdleReleaseTimer(this, 1000, { true }) { liberado++ }
        t.schedule(); advanceTimeBy(800)
        t.schedule(); advanceTimeBy(800); assertEquals(0, liberado)
        advanceTimeBy(300); assertEquals(1, liberado)
    }
}
