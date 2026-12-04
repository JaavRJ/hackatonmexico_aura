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

    private fun chatState() = com.aura.mvp.system.accessibility.ScreenState(
        activePackage = "chat",
        nodes = listOf(
            com.aura.mvp.system.accessibility.ScreenNode("n0", text = "Ana", className = "TextView"),
            com.aura.mvp.system.accessibility.ScreenNode("n1", text = null, contentDescription = "Mensaje", className = "EditText", isEditable = true, isClickable = true),
            com.aura.mvp.system.accessibility.ScreenNode("n2", text = null, contentDescription = "Enviar", className = "ImageButton", isClickable = true, viewIdResourceName = "chat:id/send"),
            com.aura.mvp.system.accessibility.ScreenNode("n3", text = "Atras", className = "Button", isClickable = true),
            com.aura.mvp.system.accessibility.ScreenNode("n4", text = "Llamar", className = "Button", isClickable = true),
            com.aura.mvp.system.accessibility.ScreenNode("n5", text = "Info", className = "Button", isClickable = true)
        )
    )

    @Test fun `un boton de enviar o un campo editable con objetivo pierde el nodo y va por objetivo`() {
        val v = validator.validate(
            screen(listOf(
                SimpleOption("Enviar mensaje", goal = "mandarle un mensaje a Ana", nodeId = "n2"),
                SimpleOption("Escribir", goal = "escribirle a Ana", nodeId = "n1"),
                SimpleOption("Volver", nodeId = "n3"),
                SimpleOption("Llamar a Ana", nodeId = "n4")
            )),
            chatState()
        )
        val options = v.screen!!.options
        assertEquals(4, options.size)
        assertNull(options[0].nodeId); assertEquals("mandarle un mensaje a Ana", options[0].goal)
        assertNull(options[1].nodeId); assertEquals("escribirle a Ana", options[1].goal)
        assertEquals("n3", options[2].nodeId)
        assertEquals("n4", options[3].nodeId, "otras acciones finales no cambian")
    }

    @Test fun `una fila de chat que dice manda o send no es un boton de enviar`() {
        val state = com.aura.mvp.system.accessibility.ScreenState(
            activePackage = "chat",
            nodes = listOf(
                com.aura.mvp.system.accessibility.ScreenNode("n0", text = "Ana, te manda saludos y un abrazo grande", className = "TextView", isClickable = true),
                com.aura.mvp.system.accessibility.ScreenNode("n1", text = "Please send me the photos", className = "TextView", isClickable = true),
                com.aura.mvp.system.accessibility.ScreenNode("n2", text = "Beto", className = "TextView", isClickable = true, viewIdResourceName = "chat:id/conversations_row_contact_name"),
                com.aura.mvp.system.accessibility.ScreenNode("n3", contentDescription = "Enviar", className = "ImageButton", isClickable = true, viewIdResourceName = "chat:id/send_button")
            )
        )
        val v = validator.validate(
            screen(listOf(
                SimpleOption("Abrir chat con Ana", goal = "hablar con Ana", nodeId = "n0"),
                SimpleOption("Abrir chat de fotos", nodeId = "n1"),
                SimpleOption("Abrir chat con Beto", nodeId = "n2"),
                SimpleOption("Mandar", goal = "mandar mensaje", nodeId = "n3")
            )),
            state
        )
        val o = v.screen!!.options
        assertEquals(listOf("n0", "n1", "n2", null), o.map { it.nodeId })
    }

    @Test fun `un boton sensible de enviar dinero conserva el nodo para pasar por la confirmacion`() {
        val state = com.aura.mvp.system.accessibility.ScreenState(
            activePackage = "banco",
            nodes = listOf(
                com.aura.mvp.system.accessibility.ScreenNode("n0", text = "Enviar dinero", className = "Button", isClickable = true),
                com.aura.mvp.system.accessibility.ScreenNode("n1", text = "Send money", className = "Button", isClickable = true),
                com.aura.mvp.system.accessibility.ScreenNode("n2", text = "Ayuda", className = "Button", isClickable = true),
                com.aura.mvp.system.accessibility.ScreenNode("n3", text = "Inicio", className = "Button", isClickable = true)
            )
        )
        val v = validator.validate(
            screen(listOf(
                SimpleOption("Enviar dinero", goal = "enviar dinero", nodeId = "n0"),
                SimpleOption("Send money", goal = "send money", nodeId = "n1"),
                SimpleOption("Ayuda", nodeId = "n2"),
                SimpleOption("Inicio", nodeId = "n3")
            )),
            state
        )
        val o = v.screen!!.options
        assertEquals("n0", o[0].nodeId); assertTrue(o[0].sensitive)
        assertEquals("n1", o[1].nodeId); assertTrue(o[1].sensitive)
    }

    @Test fun `un boton de enviar o un campo editable sin objetivo se descarta`() {
        val v = validator.validate(
            screen(listOf(
                SimpleOption("Enviar", nodeId = "n2"),
                SimpleOption("Escribir", nodeId = "n1"),
                SimpleOption("Volver", nodeId = "n3"),
                SimpleOption("Información", nodeId = "n5")
            )),
            chatState()
        )
        assertEquals(listOf("Volver", "Información"), v.screen!!.options.map { it.text })
        assertEquals(2, v.droppedOptions)
    }

    @Test fun `opcion solo con objetivo se queda`() {
        val v = validator.validate(screen(good.take(2) + SimpleOption("Ver mis tarjetas", goal = "ver mis tarjetas")), sampleBankState())
        assertEquals(3, v.screen!!.options.size)
        assertNull(v.screen!!.options[2].nodeId)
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

    @Test fun `con 2 opciones validas se acepta y con 1 no se dibuja`() {
        val two = validator.validate(screen(good.take(2) + SimpleOption("Fantasma", nodeId = "n99")), sampleBankState())
        assertEquals(2, two.screen!!.options.size)
        assertEquals(1, two.droppedOptions)
        val one = validator.validate(screen(good.take(1) + SimpleOption("Fantasma", nodeId = "n99")), sampleBankState())
        assertNull(one.screen)
    }

    private fun waState() = com.aura.mvp.system.accessibility.ScreenState(
        activePackage = "com.whatsapp",
        nodes = listOf(
            com.aura.mvp.system.accessibility.ScreenNode("n0", text = "Sofia, ~ _ _••, ~ ., ~ Carlos, Ana, Luis"),
            com.aura.mvp.system.accessibility.ScreenNode("n1", text = "Pinned message Día de la presentación"),
            com.aura.mvp.system.accessibility.ScreenNode("n2", text = "Saldo $4,820"),
            com.aura.mvp.system.accessibility.ScreenNode("n3", text = "Sofia, Carlos, Ana, Luis"),
            com.aura.mvp.system.accessibility.ScreenNode("n4", text = "~ _ _ •• ., ~ ."),
            com.aura.mvp.system.accessibility.ScreenNode("n5", text = "A", isClickable = true),
            com.aura.mvp.system.accessibility.ScreenNode("n6", text = "B", isClickable = true),
            com.aura.mvp.system.accessibility.ScreenNode("n7", text = "C", isClickable = true)
        )
    )

    private fun waScreen(vararg data: SimpleDatum, question: String? = "¿Qué hacemos?") = SimpleScreen(
        "Grupo", data.toList(),
        listOf(SimpleOption("A", nodeId = "n5"), SimpleOption("B", nodeId = "n6"), SimpleOption("C", nodeId = "n7")),
        question
    )

    @Test fun `datos de puros simbolos o listas de integrantes se quitan`() {
        val v = validator.validate(
            waScreen(
                SimpleDatum("Grupo", "Sofia, ~ _ _••, ~ ., ~ Carlos, Ana, Luis", "n0"),
                SimpleDatum("Integrantes", "Sofia, Carlos, Ana, Luis", "n3"),
                SimpleDatum("Otra", "Sofia, ~ _ _••, ~ ., ~ Carlos, Ana, Luis", "n0"),
                SimpleDatum("Ruido", "~ _ _ •• ., ~ .", "n4"),
                SimpleDatum("Saldo", "$4,820", "n2")
            ),
            waState()
        )
        assertEquals(listOf("Saldo"), v.screen!!.data.map { it.label })
        assertEquals(4, v.droppedData)
    }

    private fun junk(label: String, value: String, viewId: String? = null) =
        DefaultSimpleScreenValidator.isJunkValue(label, value, viewId)

    @Test fun `cantidades negativas y porcentajes no son basura`() {
        listOf("-$5", "-$9.5", "-5%", "$4,820.50", "+12%").forEach { assertFalse(junk("Cambio", it), it) }
        assertTrue(junk("X", "~ _ •• ."))
        assertTrue(junk("X", "• ~ a _ . ~"))
    }

    @Test fun `direcciones y listas de compras no se descartan, integrantes si`() {
        assertFalse(junk("Dirección", "Calle Juárez, Colonia Centro, Puebla"))
        assertFalse(junk("Súper", "huevo, leche, harina, pan"))
        assertTrue(junk("Integrantes", "Sofia, Carlos, Ana"))
        assertTrue(junk("Quiénes", "Sofia, Carlos, Ana", "wa:id/group_members_list"))
        assertTrue(junk("Grupo", "Sofia, ~ Carlos, Ana ~, Luis •"))
    }

    @Test fun `el guion de una cantidad no se toma como separador de etiqueta`() {
        assertEquals("-$5", DefaultSimpleScreenValidator.stripLabelPrefix("Cambio", "Cambio -$5"))
        assertEquals("-5%", DefaultSimpleScreenValidator.stripLabelPrefix("Cambio", "Cambio - -5%").removePrefix("- "))
        assertEquals("hola", DefaultSimpleScreenValidator.stripLabelPrefix("Aviso", "Aviso - hola"))
    }

    @Test fun `el prefijo de etiqueta en ingles se quita del valor`() {
        val v = validator.validate(
            waScreen(SimpleDatum("Mensaje fijado", "Pinned message Día de la presentación", "n1")), waState()
        )
        assertEquals("Día de la presentación", v.screen!!.data.single().value)
    }

    @Test fun `la etiqueta repetida al inicio del valor se quita`() {
        val v = validator.validate(waScreen(SimpleDatum("Saldo", "Saldo: $4,820", "n2")), waState())
        assertEquals("$4,820", v.screen!!.data.single().value)
    }

    @Test fun `la pregunta guiada siempre lleva signos y cae a una general si no sirve`() {
        fun q(raw: String?) = validator.validate(waScreen(question = raw), waState()).screen!!.guidedQuestion
        val general = DefaultSimpleScreenValidator.GENERAL_QUESTION
        assertEquals("¿Deseas hablar con Ana o con Luis?", q("Deseas hablar con Ana o con Luis"))
        assertEquals("¿Con quién quieres hablar?", q(" ¿Con quién quieres hablar? "))
        assertEquals("¿Qué quieres hacer?", q("Qué quieres hacer."))
        assertEquals("¿Qué hacemos?", q("¿¿Qué hacemos??"))
        assertEquals("¿Qué quieres hacer?", q("¡Hola! ¿Qué quieres hacer?"))
        assertEquals("¿Cuál prefieres?", q("Veo tres opciones. ¿Cuál prefieres? ¡Dime!"))
        assertEquals(general, q(null))
        assertEquals(general, q("  "))
        assertEquals(general, q("¿?"))
        assertEquals(general, q("¡Hola! ¡Vamos!"))
        assertEquals(general, q("¿Quieres abrir n3 o n4?"))
        assertEquals(general, q("¿" + "Quieres hacer algo muy largo ".repeat(5) + "?"))
        assertEquals("¿Qué quieres hacer?", general)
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

    @Test fun `el valor debe estar completo dentro del texto, no a medias`() {
        val state = bankFixtureState()
        fun kept(value: String, node: String? = "n7") =
            validator.validate(screen(good.map { it.copy(nodeId = null, goal = it.text) }, listOf(SimpleDatum("Saldo", value, node))), state)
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
        assertEquals(DefaultSimpleScreenValidator.GENERAL_QUESTION, s.guidedQuestion)
    }

    @Test fun `WhatsApp de prueba sin datos inventados`() {
        val state = sampleWhatsAppChatState()
        val v = validator.validate(
            SimpleScreen(
                "Laura",
                listOf(SimpleDatum("Último mensaje", "¿Ya llegaste?", "n4")),
                listOf(
                    SimpleOption("Escribir un mensaje", goal = "mandarle un mensaje a Laura", nodeId = "n5"),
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
        assertNull(v.screen!!.options.first { it.text == "Escribir un mensaje" }.nodeId, "el campo editable va por objetivo")
    }

    @Test fun `titulo y pregunta se recortan y una pregunta vacia queda null`() {
        val v = validator.validate(sampleBankScreen().copy(title = "  Mi Banco ", guidedQuestion = "  "), sampleBankState())
        assertEquals("Mi Banco", v.screen!!.title)
        assertEquals(DefaultSimpleScreenValidator.GENERAL_QUESTION, v.screen!!.guidedQuestion)
    }
}
