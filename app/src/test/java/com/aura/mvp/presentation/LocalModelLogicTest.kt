package com.aura.mvp.presentation

import com.aura.mvp.engine.contracts.LocalBackend
import com.aura.mvp.engine.contracts.LocalModelStatus
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class LocalModelLogicTest {
    private val total = 2_588_147_712L

    private fun ui(s: LocalModelStatus) = LocalModelLogic.ui(s, total)

    @Test fun `formato de bytes en GB con un decimal y punto`() {
        assertEquals("2.6 GB", LocalModelLogic.formatSize(total))
        assertEquals("1.3", LocalModelLogic.formatGb(1_300_000_000L))
        assertEquals("0.0", LocalModelLogic.formatGb(-5L))
    }

    @Test fun `no descargado ofrece descargar`() {
        val u = ui(LocalModelStatus.NotDownloaded)
        assertTrue(u.canDownload); assertFalse(u.canCancel); assertFalse(u.canDelete)
        assertNull(u.progress)
    }

    @Test fun `descargando muestra X de total con porcentaje y permite cancelar`() {
        val u = ui(LocalModelStatus.Downloading(1_300_000_000L, total))
        assertEquals("1.3 de 2.6 GB (50 %)", u.detail)
        assertEquals(0.50f, u.progress!!, 0.01f)
        assertTrue(u.canCancel); assertFalse(u.canDownload)
    }

    @Test fun `la etiqueta viva solo cambia cada 10 por ciento`() {
        val a = ui(LocalModelStatus.Downloading(total * 41 / 100, total))
        val b = ui(LocalModelStatus.Downloading(total * 49 / 100, total))
        val c = ui(LocalModelStatus.Downloading(total * 51 / 100, total))
        assertEquals(a.label, b.label)
        assertNotEquals(b.label, c.label)
        assertEquals(0.4f, a.progressStep!!, 0.001f)
        assertEquals("Descargando el ayudante… 40 %", a.label)
    }

    @Test fun `total cero usa el tamano esperado y no divide entre cero`() {
        val u = ui(LocalModelStatus.Downloading(0L, 0L))
        assertEquals(0f, u.progress!!, 0f)
        assertTrue(u.detail!!.contains("2.6 GB"))
    }

    @Test fun `verificando sin botones`() {
        val u = ui(LocalModelStatus.Verifying)
        assertEquals("Comprobando el archivo…", u.label)
        assertFalse(u.canDownload || u.canCancel || u.canDelete || u.canRetry)
    }

    @Test fun `descargado cargando y listo se muestran como listo y permiten borrar`() {
        listOf(LocalModelStatus.Downloaded, LocalModelStatus.Loading, LocalModelStatus.Ready(LocalBackend.GPU)).forEach {
            val u = ui(it)
            assertEquals(LocalModelTexts.READY, u.label)
            assertTrue(u.canDelete); assertTrue(u.isInstalled)
        }
    }

    @Test fun `error reintentable ofrece reintentar y el que no lo es no`() {
        val a = ui(LocalModelStatus.Failed("código 503", retryable = true))
        assertTrue(a.canRetry); assertFalse(a.canDownload)
        assertFalse(a.label.contains("503")); assertFalse(a.label.contains("Wi-Fi"))
        assertTrue(LocalModelLogic.ui(LocalModelStatus.Failed("x", true), total, wifiOnly = true).label.contains("Solo con Wi-Fi"))
    }

    @Test fun `error no reintentable siempre ofrece descargar de nuevo`() {
        val u = ui(LocalModelStatus.Failed("hash modelo", retryable = false))
        assertTrue(u.canDownload); assertFalse(u.canRetry)
        assertEquals(LocalModelTexts.FAILED_FINAL, u.label)
    }

    @Test fun `vuelve a nube solo cuando el ayudante ya no esta`() {
        val f = LocalModelStatus.Failed("x", false)
        assertTrue(LocalModelLogic.shouldRevertToCloud(true, f, false))
        assertTrue(LocalModelLogic.shouldRevertToCloud(true, LocalModelStatus.NotDownloaded, true))
        assertFalse(LocalModelLogic.shouldRevertToCloud(true, LocalModelStatus.NotDownloaded, false))
        assertFalse(LocalModelLogic.shouldRevertToCloud(true, LocalModelStatus.Downloading(1, 2), true))
        assertFalse(LocalModelLogic.shouldRevertToCloud(true, LocalModelStatus.Verifying, true))
        assertFalse(LocalModelLogic.shouldRevertToCloud(false, f, true))
    }

    @Test fun `solo en el telefono se habilita con el ayudante en el telefono`() {
        assertFalse(LocalModelLogic.canChooseLocalOnly(LocalModelStatus.NotDownloaded))
        assertFalse(LocalModelLogic.canChooseLocalOnly(LocalModelStatus.Downloading(1, 2)))
        assertFalse(LocalModelLogic.canChooseLocalOnly(LocalModelStatus.Failed("x", true)))
        assertTrue(LocalModelLogic.canChooseLocalOnly(LocalModelStatus.Verifying))
        assertTrue(LocalModelLogic.canChooseLocalOnly(LocalModelStatus.Downloaded))
        assertTrue(LocalModelLogic.canChooseLocalOnly(LocalModelStatus.Loading))
        assertTrue(LocalModelLogic.canChooseLocalOnly(LocalModelStatus.Ready(LocalBackend.CPU)))
    }

    @Test fun `espacio suficiente`() {
        assertTrue(LocalModelLogic.hasEnoughSpace(total, total))
        assertFalse(LocalModelLogic.hasEnoughSpace(total - 1, total))
    }

    @Test fun `los textos no usan tecnicismos`() {
        val all = listOf(LocalModelTexts.explanation("2.6 GB"), LocalModelTexts.FAILED_RETRYABLE, LocalModelTexts.FAILED_FINAL, LocalModelTexts.PHONE_ONLY_HELP, LocalModelTexts.DELETE_TITLE,
            LocalModelTexts.deleteBody("2.6 GB"), LocalModelTexts.READY)
        all.forEach { t -> listOf("modelo", "LLM", "GPU", "hash", "SHA").forEach { assertFalse(t.contains(it, ignoreCase = true), t) } }
    }
}
