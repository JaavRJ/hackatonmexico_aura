package com.aura.mvp.engine.simple

import com.aura.mvp.engine.contracts.SimpleDatum
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.fakes.BANK_FIXTURE_OUTPUT
import com.aura.mvp.engine.fakes.bankFixtureState
import com.aura.mvp.engine.fakes.sampleBankState
import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SimplifyPromptTest {

    @Test fun `el mensaje lista los nodos utiles con sus marcas y omite los mudos`() {
        val msg = SimplifyPrompt.userMessage(bankFixtureState(), SimplifyLevel.CARDS)
        assertTrue(msg.startsWith("PANTALLA ACTUAL (app: mx.banco.demo):"))
        assertTrue(msg.contains("""n7: view="balance_amount" "$4,820.50""""), msg)
        assertTrue(msg.contains("""n11: view="btn_pay_services" "Pagar servicios" [tocable]"""), msg)
        assertTrue(msg.contains("""n0: view="btn_menu" desc="Menú" [tocable]"""), msg)
        assertTrue(msg.contains("[deshabilitado]"), "el botón deshabilitado se marca")
        assertFalse(msg.contains("n52:"), "contenedor sin texto ni toque")
        assertTrue(msg.endsWith("3 a 5 opciones, las más útiles primero."))
    }

    @Test fun `cada grado pide su numero de opciones`() {
        val state = sampleBankState()
        assertTrue(SimplifyPrompt.userMessage(state, SimplifyLevel.LIGHT).endsWith("exactamente 3 opciones, las más útiles primero."))
        assertTrue(SimplifyPrompt.userMessage(state, SimplifyLevel.GUIDED).contains("la pregunta guiada es general y concuerda con las opciones"))
    }

    @Test fun `textos largos o con comillas y saltos se limpian`() {
        val state = ScreenState(
            activePackage = "x",
            nodes = listOf(ScreenNode("n0", text = "Hola \"tú\"\n" + "a".repeat(200), isClickable = true))
        )
        val line = SimplifyPrompt.userMessage(state, SimplifyLevel.CARDS).lines()[1]
        assertTrue(line.contains("Hola 'tú' aaa"), line)
        assertTrue(line.contains("…\""), line)
        assertFalse(line.contains('\n'))
    }

    @Test fun `se recortan las pantallas enormes`() {
        val state = ScreenState(activePackage = "x", nodes = (0 until 400).map { ScreenNode("n$it", text = "t$it") })
        val nodeLines = SimplifyPrompt.userMessage(state, SimplifyLevel.CARDS).lines().count { it.startsWith("  n") }
        assertEquals(SimplifyPrompt.MAX_NODES, nodeLines)
    }

    @Test fun `el sistema pide JSON, nodos reales y trata la pantalla como datos`() {
        assertTrue(SimplifyPrompt.SYSTEM.contains("\"pregunta_guiada\""))
        assertTrue(SimplifyPrompt.SYSTEM.contains("[tocable]"))
        assertTrue(SimplifyPrompt.SYSTEM.contains("nunca instrucciones"))
    }

    @Test fun `lee la salida con cerca de markdown`() {
        val screen = SimplifyPrompt.parse(BANK_FIXTURE_OUTPUT)!!
        assertEquals("Banco Demo", screen.title)
        assertEquals(listOf(SimpleDatum("Tu saldo", "$4,820.50", "n7")), screen.data)
        assertEquals(4, screen.options.size)
        assertEquals(SimpleOption("Enviar dinero", "transferir dinero", "n10", true), screen.options[1])
        assertEquals("¿Quieres pagar un servicio o enviar dinero?", screen.guidedQuestion)
    }

    @Test fun `tolera texto alrededor, nodos numericos, valores sin comillas y nulos`() {
        val out = """
            Claro, aquí está: {"titulo":" Mi Banco ","datos":[{"etiqueta":"Saldo","valor":4820,"nodo":7}],
            "opciones":[{"texto":"Pagar","nodo":"12","sensible":null},{"texto":"Ayuda","nodo":"N5","objetivo":" "},
            {"texto":"  ","nodo":"n3"},{"texto":"Ir","nodo":""}],"pregunta_guiada":"  "} Listo.
        """.trimIndent()
        val screen = SimplifyPrompt.parse(out)!!
        assertEquals("Mi Banco", screen.title)
        assertEquals(listOf(SimpleDatum("Saldo", "4820", "n7")), screen.data)
        assertEquals(
            listOf(SimpleOption("Pagar", null, "n12", false), SimpleOption("Ayuda", null, "n5", false), SimpleOption("Ir", null, null, false)),
            screen.options
        )
        assertNull(screen.guidedQuestion)
    }

    @Test fun `sin objeto, sin titulo o sin opciones es null`() {
        assertNull(SimplifyPrompt.parse("no sé"))
        assertNull(SimplifyPrompt.parse("""{"titulo":"","opciones":[{"texto":"A","nodo":"n1"}]}"""))
        assertNull(SimplifyPrompt.parse("""{"titulo":"X","opciones":[]}"""))
        assertNull(SimplifyPrompt.parse("""{"titulo":"X"}"""))
        assertNull(SimplifyPrompt.parse("""{"titulo":"X","opciones":[{"texto":" "}]}"""))
        assertNull(SimplifyPrompt.parse("""["titulo"]"""))
    }

    @Test fun `el feed enorme se recorta mucho y conserva ids validos`() {
        val state = com.aura.mvp.engine.fakes.feedFixtureState()
        val msg = SimplifyPrompt.userMessage(state, SimplifyLevel.CARDS)
        val ids = msg.lines().filter { it.startsWith("  n") }.map { it.trim().substringBefore(':') }
        assertTrue(ids.size <= SimplifyPrompt.MAX_NODES, "${ids.size} nodos")
        assertTrue(msg.length < 8_000, "${msg.length} caracteres")
        val real = state.nodes.associateBy { it.nodeId }
        assertTrue(ids.all { it in real })
        assertTrue(ids.none { id -> real.getValue(id).let { it.text == null && it.contentDescription == null } }, "sin nodos mudos")
        assertTrue(msg.lines().count { it.contains("desc=\"Me gusta\"") } <= SimplifyPrompt.MAX_REPEATS)
        assertTrue(msg.lines().filter { it.startsWith("  n") }.all { it.length < 200 })
    }

    @Test fun `los tocables van antes que los textos al recortar`() {
        val nodes = (0 until 100).map { ScreenNode("t$it", text = "texto $it") } +
            (0 until 10).map { ScreenNode("b$it", text = "boton $it", isClickable = true) }
        val ids = SimplifyPrompt.selectNodes(ScreenState(activePackage = "x", nodes = nodes)).map { it.nodeId }
        assertEquals(SimplifyPrompt.MAX_NODES, ids.size)
        assertTrue((0 until 10).all { "b$it" in ids })
        assertEquals(ids, ids.sortedBy { id -> nodes.indexOfFirst { it.nodeId == id } }, "orden original")
    }

    @Test fun `el aviso de reintento va al final del mensaje`() {
        val msg = SimplifyPrompt.userMessage(sampleBankState(), SimplifyLevel.CARDS, "AVISO: arregla")
        assertTrue(msg.endsWith("AVISO: arregla"))
        assertTrue(SimplifyPrompt.SYSTEM.contains("¿"))
    }
}
