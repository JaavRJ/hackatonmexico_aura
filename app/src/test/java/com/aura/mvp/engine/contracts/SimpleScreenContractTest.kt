package com.aura.mvp.engine.contracts

import com.aura.mvp.engine.fakes.sampleBankScreen
import com.aura.mvp.engine.fakes.sampleBankState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SimpleScreenContractTest {

    /** El JSON de PLAN §3, tal cual lo pide la herramienta present_simple_screen. */
    private val planExample = """
        {
          "titulo": "Mi Banco",
          "datos": [{"etiqueta": "Tu saldo", "valor": "$4,820", "nodo": "n2"}],
          "opciones": [
            {"texto": "Pagar un servicio", "objetivo": "pagar un servicio", "nodo": "n3", "sensible": false},
            {"texto": "Enviar dinero", "objetivo": "transferir dinero", "nodo": "n4", "sensible": true},
            {"texto": "Hablar con el banco", "nodo": "n5"}
          ],
          "pregunta_guiada": "¿Quieres ver tu saldo o pagar algo?",
          "razonamiento": "clave extra que el modelo a veces agrega"
        }
    """.trimIndent()

    @Test fun `el JSON del plan se lee con las claves en espanol`() {
        val screen = SimpleScreenJson.decodeFromString(SimpleScreen.serializer(), planExample)
        assertEquals(sampleBankScreen(), screen)
    }

    @Test fun `la tarea para el motor es el objetivo o, sin objetivo, el texto`() {
        assertEquals("pagar la luz", SimpleOption("Pagar luz", goal = "pagar la luz", nodeId = "n3").task)
        assertEquals("Pagar luz", SimpleOption("Pagar luz", goal = " ", nodeId = "n3").task)
        assertEquals("Pagar luz", SimpleOption("Pagar luz", nodeId = "n3").task)
    }

    @Test fun `icono y saludo se leen con sus claves en espanol`() {
        val screen = SimpleScreenJson.decodeFromString(
            SimpleScreen.serializer(),
            """{"titulo": "Tu banco", "icono": "banco", "saludo": "Estás en tu banco.",
               "opciones": [{"texto": "Ver cuánto dinero tengo", "nodo": "n1", "icono": "dinero"}]}"""
        )
        assertEquals("banco", screen.icon)
        assertEquals("Estás en tu banco.", screen.greeting)
        assertEquals("dinero", screen.options.single().icon)
    }

    @Test fun `sin pregunta guiada queda null`() {
        val screen = SimpleScreenJson.decodeFromString(
            SimpleScreen.serializer(),
            """{"titulo": "X", "opciones": [{"texto": "A", "nodo": "n1"}]}"""
        )
        assertNull(screen.guidedQuestion)
        assertEquals(emptyList<SimpleDatum>(), screen.data)
    }

    @Test fun `la pantalla de ejemplo contiene el saldo y los nodos que cita la simplificacion`() {
        val state = sampleBankState()
        val screen = sampleBankScreen()
        val ids = state.nodes.associateBy { it.nodeId }
        screen.options.forEach { o -> assertTrue(ids[o.nodeId]?.isClickable == true, o.text) }
        screen.data.forEach { d -> assertTrue(state.nodes.any { it.text?.contains(d.value) == true }, d.label) }
    }
}
