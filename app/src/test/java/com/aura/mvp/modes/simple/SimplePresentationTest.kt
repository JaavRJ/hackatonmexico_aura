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
        assertEquals(SimpleWindowKind.FULL_SCREEN, SimplePresentation.windowKind(SimpleScreenState.Working("x", cover = true)))
    }

    @Test fun `en Ligero preparando y no se pudo son la barra, nunca pantalla completa`() {
        assertEquals(SimpleWindowKind.BOTTOM_BAR, SimplePresentation.windowKind(SimpleScreenState.Preparing("Banco", SimplifyLevel.LIGHT)))
        assertEquals(SimpleWindowKind.BOTTOM_BAR, SimplePresentation.windowKind(SimpleScreenState.Preparing("Banco", SimplifyLevel.LIGHT, five)))
        assertEquals(SimpleWindowKind.BOTTOM_BAR, SimplePresentation.windowKind(SimpleScreenState.Unavailable("x", SimplifyLevel.LIGHT)))
        for (level in listOf(SimplifyLevel.CARDS, SimplifyLevel.GUIDED)) {
            assertEquals(SimpleWindowKind.FULL_SCREEN, SimplePresentation.windowKind(SimpleScreenState.Preparing("Banco", level)))
            assertEquals(SimpleWindowKind.FULL_SCREEN, SimplePresentation.windowKind(SimpleScreenState.Unavailable("x", level)))
        }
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

    private fun opts(vararg t: String) = t.map { SimpleOption(it, nodeId = it) }
    private fun withOptions(n: Int) = five.copy(
        options = (1..n).map { SimpleOption("Opción $it", nodeId = "n$it") },
        data = listOf(SimpleDatum("A", "1"), SimpleDatum("B", "2"), SimpleDatum("C", "3"))
    )

    @Test fun `solo Tarjetas muestra datos y el tope baja con las opciones`() {
        val table = mapOf(3 to 2, 4 to 1, 5 to 0)
        table.forEach { (n, expected) ->
            assertEquals(expected, SimplePresentation.visibleData(withOptions(n), SimplifyLevel.CARDS).size, "opciones=$n")
        }
        assertTrue(SimplePresentation.visibleData(withOptions(3), SimplifyLevel.LIGHT).isEmpty())
        assertTrue(SimplePresentation.visibleData(withOptions(3), SimplifyLevel.GUIDED).isEmpty())
    }

    @Test fun `presupuesto de alto de Tarjetas cabe en 411 x 914 con titulo de 2 lineas`() {
        for (n in 3..5) {
            val data = SimplePresentation.maxData(n)
            val h = SimplePresentation.cardsBodyHeightDp(n, data)
            assertTrue(h <= SimplePresentation.BODY_BUDGET_DP, "opciones=$n alto=$h")
        }
        // Sin el tope, 5 opciones con 2 datos se pasarian del presupuesto con margen real de tarjetas altas.
        assertTrue(SimplePresentation.cardsBodyHeightDp(5, 2) > SimplePresentation.cardsBodyHeightDp(5, 0))
    }

    @Test fun `Ligero elige columnas segun ancho y letra`() {
        val short = opts("Chats", "Citas", "Ver")
        val mid = opts("Mensajes", "Llamadas", "Estados")
        val long = opts("Chats", "Notificaciones", "Comentarios")
        assertEquals(3, SimplePresentation.lightColumns(short, 360f, 1f))
        assertEquals(2, SimplePresentation.lightColumns(mid, 360f, 1f))
        assertEquals(3, SimplePresentation.lightColumns(mid, 411f, 1f))
        assertEquals(2, SimplePresentation.lightColumns(mid, 411f, 1.15f))
        assertEquals(1, SimplePresentation.lightColumns(long, 360f, 1.3f))
        assertEquals(2, SimplePresentation.lightColumns(long, 411f, 1f))
        assertEquals(3, SimplePresentation.lightColumns(short, 411f, 1.3f))
        assertEquals(1, SimplePresentation.lightColumns(short, 411f, 1.31f))
    }

    @Test fun `Ligero con listas raras y palabras de 10 u 11 letras`() {
        assertEquals(1, SimplePresentation.lightColumns(emptyList(), 411f, 1f))
        assertEquals(1, SimplePresentation.lightColumns(opts("Pagar"), 411f, 1f).coerceAtMost(1))
        assertEquals(2, SimplePresentation.lightColumns(opts("Pagar", "Ver"), 411f, 1f))
        // En 2 columnas a 360 dp caben 12 letras: 10 y 11 sí, 14 no.
        assertEquals(2, SimplePresentation.lightColumns(opts("Comentario", "Ver"), 360f, 1f))
        assertEquals(2, SimplePresentation.lightColumns(opts("Comentarios", "Ver"), 360f, 1f))
        assertEquals(1, SimplePresentation.lightColumns(opts("Notificaciones", "Ver"), 360f, 1f))
        assertEquals(1, SimplePresentation.lightColumns(opts("Notificaciones", "Ver", "Ir"), 360f, 1f))
    }

    @Test fun `detecta palabras partidas entre lineas`() {
        assertTrue(SimplePresentation.splitsWord("Notificaciones", listOf(9)))
        assertFalse(SimplePresentation.splitsWord("Ver mensajes", listOf(4)))
        assertFalse(SimplePresentation.splitsWord("Ver mensajes", emptyList()))
        assertFalse(SimplePresentation.splitsWord("", listOf(0)))
        assertFalse(SimplePresentation.splitsWord("Co-mentarios", listOf(3)))
        assertTrue(SimplePresentation.splitsWord("Canción pequeña", listOf(4)))
        assertFalse(SimplePresentation.splitsWord("Canción pequeña", listOf(8)))
        assertFalse(SimplePresentation.splitsWord("Ver  mensajes", listOf(4)))
        assertTrue(SimplePresentation.splitsWord("Supercalifragilistico", listOf(10)))
        assertTrue(SimplePresentation.splitsWord("Ver Notificaciones", listOf(4, 9)))
    }
}
