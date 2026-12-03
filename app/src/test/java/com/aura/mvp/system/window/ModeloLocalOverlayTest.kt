package com.aura.mvp.system.window

import android.content.ComponentCallbacks2
import com.aura.mvp.engine.contracts.EngineState
import com.aura.mvp.engine.contracts.LocalModelStatus
import com.aura.mvp.engine.contracts.ModelPreference
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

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
}
