package com.aura.mvp.modes.simple

import com.aura.mvp.engine.contracts.ModelPreference
import com.aura.mvp.engine.contracts.SimpleDatum
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleScreenState
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.fakes.sampleBankScreen
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SimplePresentationTest {

    private val five = sampleBankScreen().copy(
        options = sampleBankScreen().options + SimpleOption("Ver tarjetas", nodeId = "n6") + SimpleOption("Menú", nodeId = "n7")
    )

    @Test fun `cada grado muestra sus tarjetas`() {
        assertEquals(3, SimplePresentation.visibleOptions(five, SimplifyLevel.LIGHT).size)
        assertEquals(3, SimplePresentation.visibleOptions(five, SimplifyLevel.GUIDED).size)
        assertEquals(5, SimplePresentation.visibleOptions(five, SimplifyLevel.CARDS).size)
        assertEquals(five.options.take(3), SimplePresentation.visibleOptions(five, SimplifyLevel.LIGHT))
    }

    @Test fun `pregunta guiada del modelo o armada con las tarjetas`() {
        assertEquals("¿Quieres ver tu saldo o pagar algo?", SimplePresentation.guidedQuestion(five))
        assertEquals(
            "¿Quieres pagar un servicio, enviar dinero o hablar con el banco?",
            SimplePresentation.guidedQuestion(five.copy(guidedQuestion = null))
        )
    }

    @Test fun `la pregunta armada respeta siglas y casos cortos`() {
        assertEquals("¿Quieres IMSS citas o ver recetas?", SimpleTexts.guidedFallback(listOf("IMSS citas", "Ver recetas")))
        assertEquals("¿Quieres pagar?", SimpleTexts.guidedFallback(listOf("Pagar")))
        assertEquals(SimpleTexts.WHAT_TO_DO, SimpleTexts.guidedFallback(emptyList()))
    }

    @Test fun `ventana por estado`() {
        assertEquals(SimpleWindowKind.BOTTOM_BAR, SimplePresentation.windowKind(SimpleScreenState.Showing(five, SimplifyLevel.LIGHT)))
        assertEquals(SimpleWindowKind.FULL_SCREEN, SimplePresentation.windowKind(SimpleScreenState.Showing(five, SimplifyLevel.CARDS)))
        assertEquals(SimpleWindowKind.FULL_SCREEN, SimplePresentation.windowKind(SimpleScreenState.Showing(five, SimplifyLevel.GUIDED)))
        assertEquals(SimpleWindowKind.FULL_SCREEN, SimplePresentation.windowKind(SimpleScreenState.Preparing("Banco")))
        assertEquals(SimpleWindowKind.FULL_SCREEN, SimplePresentation.windowKind(SimpleScreenState.Unavailable("x")))
        assertEquals(SimpleWindowKind.NONE, SimplePresentation.windowKind(SimpleScreenState.Working("x")))
    }

    @Test fun `anuncios y voz`() {
        assertEquals("Banco. Preparando tu pantalla…", SimplePresentation.announcement(SimpleScreenState.Preparing("Banco")))
        assertEquals("Mi Banco. Hay 5 opciones.", SimplePresentation.announcement(SimpleScreenState.Showing(five, SimplifyLevel.CARDS)))
        assertEquals("Mi Banco. Hay 3 opciones.", SimplePresentation.announcement(SimpleScreenState.Showing(five, SimplifyLevel.LIGHT)))
        assertEquals(five.guidedQuestion, SimplePresentation.announcement(SimpleScreenState.Showing(five, SimplifyLevel.GUIDED)))
        assertEquals(five.guidedQuestion, SimplePresentation.spokenPrompt(SimpleScreenState.Showing(five, SimplifyLevel.GUIDED)))
        assertNull(SimplePresentation.spokenPrompt(SimpleScreenState.Showing(five, SimplifyLevel.CARDS)))
        assertNull(SimplePresentation.spokenPrompt(SimpleScreenState.Preparing("x")))
    }

    @Test fun `una tarjeta sensible avisa en su descripcion`() {
        assertEquals("Enviar dinero. Te pido confirmar.", SimplePresentation.optionDescription(five.options[1]))
        assertEquals("Pagar un servicio", SimplePresentation.optionDescription(five.options[0].copy(sensitive = false)))
    }

    @Test fun `razones para no simplificar en orden`() {
        val p = SimplePresentation
        assertEquals(SimpleTexts.NO_SERVICE, p.blockedReason(false, true, ModelPreference.LOCAL_ONLY, false))
        assertEquals(SimpleTexts.SUSPENDED, p.blockedReason(true, true, ModelPreference.LOCAL_ONLY, false))
        assertEquals(SimpleTexts.LOCAL_ONLY, p.blockedReason(true, false, ModelPreference.LOCAL_ONLY, true))
        assertEquals(SimpleTexts.OFFLINE, p.blockedReason(true, false, ModelPreference.LOCAL_AND_CLOUD, false))
        assertNull(p.blockedReason(true, false, ModelPreference.LOCAL_AND_CLOUD, true))
    }

    @Test fun `confirmar sensible siempre, acciones finales salvo turbo`() {
        val plain = SimpleOption("Ayuda", nodeId = "n1")
        val p = SimplePresentation
        assertTrue(p.needsConfirmation(plain.copy(sensitive = true), false, false, turbo = true))
        assertTrue(p.needsConfirmation(plain, sandboxAsksConfirmation = true, isCommit = false, turbo = true))
        assertTrue(p.needsConfirmation(plain, false, isCommit = true, turbo = false))
        assertFalse(p.needsConfirmation(plain, false, isCommit = true, turbo = true))
        assertFalse(p.needsConfirmation(plain, false, false, false))
    }

    @Test fun `solo Tarjetas muestra datos y con tope de 2`() {
        val many = five.copy(data = listOf(SimpleDatum("A", "1"), SimpleDatum("B", "2"), SimpleDatum("C", "3")))
        assertEquals(2, SimplePresentation.visibleData(many, SimplifyLevel.CARDS).size)
        assertTrue(SimplePresentation.visibleData(many, SimplifyLevel.LIGHT).isEmpty())
        assertTrue(SimplePresentation.visibleData(many, SimplifyLevel.GUIDED).isEmpty())
    }

    @Test fun `Ligero pasa a 2 columnas con palabras largas y a 1 con letra grande`() {
        val short = listOf("Mensajes", "Llamadas", "Estados").map { SimpleOption(it, nodeId = it) }
        val long = listOf("Chats", "Notificaciones", "Comentarios").map { SimpleOption(it, nodeId = it) }
        assertEquals(3, SimplePresentation.lightColumns(short, 1f))
        assertEquals(2, SimplePresentation.lightColumns(long, 1f))
        assertEquals(1, SimplePresentation.lightColumns(short, 1.5f))
    }

    @Test fun `detecta palabras partidas entre lineas`() {
        assertTrue(SimplePresentation.splitsWord("Notificaciones", listOf(9)))
        assertFalse(SimplePresentation.splitsWord("Ver mensajes", listOf(4)))
        assertFalse(SimplePresentation.splitsWord("Ver mensajes", emptyList()))
    }
}
