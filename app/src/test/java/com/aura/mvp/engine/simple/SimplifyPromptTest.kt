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
        assertTrue(SimplifyPrompt.userMessage(state, SimplifyLevel.GUIDED).contains("la pregunta guiada ofrece las primeras 2 o 3"))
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

    @Test fun `lee icono y saludo y descarta iconos fuera del catalogo`() {
        val screen = SimplifyPrompt.parse(
            """{"titulo": "Tu banco", "icono": " Banco ", "saludo": " Estás en tu banco. ",
               "opciones": [{"texto": "Ver cuánto dinero tengo", "nodo": "n7", "icono": "dinero"},
                            {"texto": "Otra", "nodo": "n8", "icono": "cohete"}]}"""
        )!!
        assertEquals("banco", screen.icon)
        assertEquals("Estás en tu banco.", screen.greeting)
        assertEquals(listOf("dinero", null), screen.options.map { it.icon })
    }

    @Test fun `el sistema pide palabras cotidianas, icono del catalogo y saludo`() {
        // Ejemplos de varias apps, no solo de banco: la interfaz es para cualquier app difícil de usar.
        for (example in listOf("Leer lo que me mandó Laura", "Ver mi próxima cita", "Ver dónde viene mi pedido", "Hacer la letra más grande", "Buscar un video"))
            assertTrue(SimplifyPrompt.SYSTEM.contains(example), example)
        assertTrue(SimplifyPrompt.SYSTEM.contains("Puede ser cualquier app"))
        assertTrue(SimplifyPrompt.SYSTEM.contains("deja la lista vacía"), "sin datos inventados en apps que no tienen")
        val examples = SimplifyPrompt.SYSTEM.replace(SimpleIcons.KEYS_FOR_PROMPT, "").lowercase()
        assertTrue(Regex("banco").findAll(examples).count() <= 2, "el banco ya no domina los ejemplos")
        assertTrue(SimplifyPrompt.SYSTEM.contains("\"saludo\""))
        assertTrue(SimplifyPrompt.SYSTEM.contains(SimpleIcons.KEYS_FOR_PROMPT))
        // Íconos para apps que no son de banco (en el emulador, el Reloj salía con 👉 repetido).
        assertEquals("⏰", SimpleIcons.optionEmoji("alarma"))
        assertEquals("🕐", SimpleIcons.screenEmoji("reloj"))
        assertTrue(SimplifyPrompt.SYSTEM.contains("no repitas la misma clave"))
        assertFalse(SimplifyPrompt.SYSTEM.contains("\${"), "la plantilla se resolvió")
    }
}
