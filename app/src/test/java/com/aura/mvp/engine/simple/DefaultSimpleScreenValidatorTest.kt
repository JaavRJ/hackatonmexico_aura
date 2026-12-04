package com.aura.mvp.engine.simple

import com.aura.mvp.engine.contracts.SimpleDatum
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleScreen
import com.aura.mvp.engine.fakes.BANK_FIXTURE_OUTPUT
import com.aura.mvp.engine.fakes.bankFixtureState
import com.aura.mvp.engine.fakes.sampleBankScreen
import com.aura.mvp.engine.fakes.sampleBankState
import com.aura.mvp.engine.fakes.sampleImssState
import com.aura.mvp.engine.fakes.sampleWhatsAppChatState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DefaultSimpleScreenValidatorTest {

    private val validator = DefaultSimpleScreenValidator()

    private fun screen(options: List<SimpleOption>, data: List<SimpleDatum> = emptyList()) =
        SimpleScreen("Mi Banco", data, options, "¿Qué hacemos?")

    private val good = listOf(
        SimpleOption("Pagar un servicio", "pagar un servicio", "n3"),
        SimpleOption("Enviar dinero", "transferir dinero", "n4", sensitive = true),
        SimpleOption("Hablar con el banco", nodeId = "n5")
    )

    @Test fun `una buena simplificacion pasa entera`() {
        val v = validator.validate(sampleBankScreen(), sampleBankState())
        assertEquals(0, v.droppedOptions)
        assertEquals(0, v.droppedData)
        val s = v.screen!!
        assertEquals(sampleBankScreen().data, s.data)
        assertEquals(sampleBankScreen().options.map { it.nodeId }, s.options.map { it.nodeId })
    }

    @Test fun `opcion con nodo inexistente, no clicable o sin destino se quita`() {
        val v = validator.validate(
            screen(good + listOf(
                SimpleOption("Fantasma", nodeId = "n99"),
                SimpleOption("Promociones", nodeId = "n6"),
                SimpleOption("Nada")
            )),
            sampleBankState()
        )
        assertEquals(3, v.droppedOptions)
        assertEquals(good.map { it.text }, v.screen!!.options.map { it.text })
    }

    @Test fun `opcion sin boton real se descarta aunque tenga objetivo`() {
        val v = validator.validate(screen(good + SimpleOption("Ver mis tarjetas", goal = "ver mis tarjetas")), sampleBankState())
        assertEquals(good.map { it.text }, v.screen!!.options.map { it.text })
        assertEquals(1, v.droppedOptions)
        assertNull(validator.validate(screen(good.take(2) + SimpleOption("Ver mis tarjetas", goal = "ver mis tarjetas")), sampleBankState()).screen)
    }

    @Test fun `iconos fuera del catalogo se quitan y el saludo se recorta`() {
        val v = validator.validate(
            screen(listOf(good[0].copy(icon = "Dinero"), good[1].copy(icon = "cohete"), good[2])).copy(icon = "banco", greeting = "  Hola.  "),
            sampleBankState()
        ).screen!!
        assertEquals(listOf("dinero", null, null), v.options.map { it.icon })
        assertEquals("banco", v.icon)
        assertEquals("Hola.", v.greeting)
    }

    @Test fun `un nodo deshabilitado no sirve`() {
        val state = bankFixtureState()
        val v = validator.validate(
            screen(listOf(
                SimpleOption("Ahorro", nodeId = "n53"),
                SimpleOption("Pagar", nodeId = "n11"),
                SimpleOption("Transferir", nodeId = "n10"),
                SimpleOption("Movimientos", nodeId = "n24")
            )),
            state
        )
        assertEquals(1, v.droppedOptions)
        assertFalse(v.screen!!.options.any { it.nodeId == "n53" })
    }

    @Test fun `menos de 3 opciones validas no se dibuja`() {
        val v = validator.validate(screen(good.take(2) + SimpleOption("Fantasma", nodeId = "n99")), sampleBankState())
        assertNull(v.screen)
        assertEquals(1, v.droppedOptions)
    }

    @Test fun `textos y nodos repetidos se quedan con la primera`() {
        val v = validator.validate(
            screen(good + listOf(
                SimpleOption("  pagar UN servicio ", nodeId = "n7"),
                SimpleOption("Otra vez enviar", nodeId = "n4")
            )),
            sampleBankState()
        )
        assertEquals(2, v.droppedOptions)
        assertEquals(3, v.screen!!.options.size)
    }

    @Test fun `se recortan a 5 opciones y 3 datos`() {
        val state = bankFixtureState()
        val ids = listOf("n10", "n11", "n12", "n13", "n14", "n15", "n16")
        val data = listOf(
            SimpleDatum("Saldo", "$4,820.50", "n7"), SimpleDatum("Cuenta", "****4821", "n5"),
            SimpleDatum("Saludo", "Roberto", "n4"), SimpleDatum("Actualizado", "09:41", "n9")
        )
        val v = validator.validate(screen(ids.map { SimpleOption("Opción $it", nodeId = it) }, data), state)
        assertEquals(SimpleScreen.MAX_OPTIONS, v.screen!!.options.size)
        assertEquals(2, v.droppedOptions)
        assertEquals(SimpleScreen.MAX_DATA, v.screen!!.data.size)
        assertEquals(1, v.droppedData)
    }

    @Test fun `un dato que no aparece en la pantalla se quita`() {
        val v = validator.validate(
            screen(good, listOf(SimpleDatum("Tu saldo", "$9,999"), SimpleDatum("Tu saldo real", "$4,820", "n2"))),
            sampleBankState()
        )
        assertEquals(1, v.droppedData)
        assertEquals(listOf("$4,820"), v.screen!!.data.map { it.value })
    }

    private val fixtureOptions = listOf(
        SimpleOption("Pagar", nodeId = "n11"), SimpleOption("Transferir", nodeId = "n10"), SimpleOption("Movimientos", nodeId = "n24")
    )

    @Test fun `el valor debe estar completo dentro del texto, no a medias`() {
        val state = bankFixtureState()
        fun kept(value: String, node: String? = "n7") =
            validator.validate(screen(fixtureOptions, listOf(SimpleDatum("Saldo", value, node))), state)
                .screen!!.data.isNotEmpty()
        assertTrue(kept("$4,820.50"))
        assertTrue(kept("$4,820.50", node = null))
        assertFalse(kept("$4,820"), "le falta .50: no es un token completo")
        assertFalse(kept("4,8"))
        assertFalse(kept("$4"), "la coma pegada a un dígito no es borde")
        assertFalse(kept("820.50"), "tampoco al principio")
        assertFalse(kept("$612.30", node = "n26"), "sin el signo menos cambia el sentido")
        assertTrue(kept("-$612.30", node = "n26"))
        assertTrue(kept("09:41", node = "n9"))
        assertTrue(kept("4821", node = "n5"), "token final de «Cuenta de nómina ****4821»")
        assertTrue(kept("roberto", node = "n4"), "sin distinguir mayúsculas")
        assertFalse(kept("$4,820.50", node = "n26"), "con nodo válido se busca en ese nodo")
        assertTrue(kept("$4,820.50", node = "n999"), "con nodo inexistente se busca en cualquiera")
    }

    @Test fun `un dato con nodo inexistente pero valor real queda sin nodo`() {
        val v = validator.validate(screen(good, listOf(SimpleDatum("Saldo", "$4,820", "n77"))), sampleBankState())
        assertNull(v.screen!!.data.single().nodeId)
    }

    @Test fun `las opciones de dinero o borrado se marcan sensibles aunque el modelo no lo diga`() {
        val v = validator.validate(
            screen(listOf(
                SimpleOption("Pagar un servicio", nodeId = "n3"),
                SimpleOption("Mandar dinero", nodeId = "n4"),
                SimpleOption("Ayuda", nodeId = "n5"),
                SimpleOption("Abrir menú", nodeId = "n7")
            )),
            sampleBankState()
        )
        assertEquals(listOf(true, true, false, false), v.screen!!.options.map { it.sensitive })
    }

    @Test fun `palabras parecidas que no son sensibles no se marcan`() {
        listOf("Ver la página principal", "Descargar comprobante", "Abrir borrador", "Mis recetas").forEach {
            assertFalse(DefaultSimpleScreenValidator.looksSensitive(it, null, null), it)
        }
        listOf("Cerrar sesión", "Eliminar cuenta", "Comprar boletos", "Retirar sin tarjeta", "Transferencia").forEach {
            assertTrue(DefaultSimpleScreenValidator.looksSensitive(it, null, null), it)
        }
    }

    @Test fun `el banco del spike con la salida esperada da 4 tarjetas validas`() {
        val parsed = SimplifyPrompt.parse(BANK_FIXTURE_OUTPUT)!!
        val v = validator.validate(parsed, bankFixtureState())
        val s = v.screen!!
        assertEquals(0, v.droppedOptions)
        assertEquals(4, s.options.size)
        assertEquals(listOf(true, true, false, false), s.options.map { it.sensitive })
        assertEquals("$4,820.50", s.data.single().value)
    }

    @Test fun `IMSS de prueba con un dato inventado y cancelar cita sensible por nodo`() {
        val state = sampleImssState()
        val v = validator.validate(
            SimpleScreen(
                "Mi Salud",
                listOf(SimpleDatum("Tu cita", "12 de diciembre, 10:30", "n1"), SimpleDatum("Doctor", "Dra. López")),
                listOf(
                    SimpleOption("Sacar una cita", nodeId = "n3"),
                    SimpleOption("Ver mis recetas", nodeId = "n5"),
                    SimpleOption("Quitar mi cita", nodeId = "n4"),
                    SimpleOption("Salir", nodeId = "n7")
                ),
                null
            ),
            state
        )
        val s = v.screen!!
        assertEquals(listOf("Tu cita"), s.data.map { it.label })
        assertEquals(1, v.droppedData)
        assertFalse(s.options[2].sensitive, "cancelar cita no es dinero ni borrado")
        assertTrue(s.options[3].sensitive, "el nodo dice «Cerrar sesión»")
        assertNull(s.guidedQuestion)
    }

    @Test fun `WhatsApp de prueba sin datos inventados`() {
        val state = sampleWhatsAppChatState()
        val v = validator.validate(
            SimpleScreen(
                "Laura",
                listOf(SimpleDatum("Último mensaje", "¿Ya llegaste?", "n4")),
                listOf(
                    SimpleOption("Escribir un mensaje", nodeId = "n5"),
                    SimpleOption("Llamar a Laura", nodeId = "n2"),
                    SimpleOption("Videollamada", nodeId = "n3"),
                    SimpleOption("Volver", nodeId = "n0")
                ),
                "¿Quieres escribirle o llamarle?"
            ),
            state
        )
        assertNotNull(v.screen)
        assertEquals(4, v.screen!!.options.size)
        assertEquals(1, v.screen!!.data.size)
    }

    @Test fun `titulo y pregunta se recortan y una pregunta vacia queda null`() {
        val v = validator.validate(sampleBankScreen().copy(title = "  Mi Banco ", guidedQuestion = "  "), sampleBankState())
        assertEquals("Mi Banco", v.screen!!.title)
        assertNull(v.screen!!.guidedQuestion)
    }
}
