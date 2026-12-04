package com.aura.spike.gemma.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ContratosTest {

    private val pantalla: Pantalla by lazy {
        val texto = checkNotNull(javaClass.classLoader.getResourceAsStream("fixtures/banco_pantalla.json")) {
            "falta el fixture"
        }.bufferedReader(Charsets.UTF_8).use { it.readText() }
        PantallaFixture.parsear(texto)
    }

    // ── extraccion ──

    @Test
    fun `extrae JSON dentro de cercas de markdown`() {
        val salida = "Claro:\n```json\n{\"a\": 1}\n```"
        assertNotNull(Contratos.extraerObjeto(salida))
        assertFalse(Contratos.esJsonPuro(salida))
    }

    @Test
    fun `texto sin JSON no se extrae`() {
        assertNull(Contratos.extraerObjeto("no se"))
        assertNull(Contratos.extraerObjeto("{ roto"))
    }

    @Test
    fun `JSON puro se detecta`() {
        assertTrue(Contratos.esJsonPuro(" {\"a\": 1} "))
    }

    // ── a) intencion ──

    @Test
    fun `intencion valida y correcta`() {
        val v = Contratos.validarIntencion(
            """{"intencion":"abrir_app","app":"WhatsApp","parametros":{}}""",
            Contratos.IntencionEsperada("abrir_app", "whatsapp")
        )
        assertTrue(v.valido)
        assertTrue(v.notas.contains("correcto=true"))
    }

    @Test
    fun `intencion valida pero incorrecta no invalida el contrato`() {
        val v = Contratos.validarIntencion(
            """{"intencion":"buscar","app":null,"parametros":{"consulta":"x"}}""",
            Contratos.IntencionEsperada("abrir_app", "WhatsApp")
        )
        assertTrue(v.valido)
        assertTrue(v.notas.contains("correcto=false"))
    }

    @Test
    fun `intencion fuera de catalogo o sin campos es invalida`() {
        assertFalse(Contratos.validarIntencion("""{"intencion":"volar","app":null,"parametros":{}}""").valido)
        assertFalse(Contratos.validarIntencion("""{"intencion":"buscar","parametros":{}}""").valido)
        assertFalse(Contratos.validarIntencion("""{"intencion":"buscar","app":null,"parametros":[]}""").valido)
        assertFalse(Contratos.validarIntencion("hola").valido)
    }

    // ── b) respuestas ──

    @Test
    fun `tres respuestas cortas distintas son validas`() {
        val v = Contratos.validarRespuestas("""{"respuestas":["Bien, gracias","Mejor hoy, hija","Descansando, ¿y tú?"]}""")
        assertTrue(v.valido, v.detalle())
    }

    @Test
    fun `numero distinto de tres respuestas es invalido`() {
        assertFalse(Contratos.validarRespuestas("""{"respuestas":["a","b"]}""").valido)
        assertFalse(Contratos.validarRespuestas("""{"respuestas":["a","b","c","d"]}""").valido)
    }

    @Test
    fun `respuestas vacias, repetidas o largas son invalidas`() {
        assertFalse(Contratos.validarRespuestas("""{"respuestas":["a","","c"]}""").valido)
        assertFalse(Contratos.validarRespuestas("""{"respuestas":["Hola","hola","c"]}""").valido)
        val larga = "x".repeat(Contratos.MAX_CHARS_RESPUESTA + 1)
        assertFalse(Contratos.validarRespuestas("""{"respuestas":["a","b","$larga"]}""").valido)
        assertFalse(Contratos.validarRespuestas("""{"respuestas":[1,2,3]}""").valido)
    }

    // ── c) pantalla simple ──

    private val pantallaValida = """
        {"titulo":"Banco Demo",
         "datos":[{"etiqueta":"Tu saldo","valor":"$4,820.50","nodo":"n7"}],
         "opciones":[
           {"texto":"Enviar dinero","objetivo":"transferir dinero","nodo":"n10","sensible":true},
           {"texto":"Pagar un servicio","objetivo":"pagar un servicio","nodo":"n11","sensible":true},
           {"texto":"Ver mis tarjetas","objetivo":"ver tarjetas","nodo":"n15","sensible":false}],
         "pregunta_guiada":"¿Quieres ver tu saldo o pagar algo?"}
    """.trimIndent()

    @Test
    fun `el fixture tiene entre 40 y 60 nodos y clicables esperados`() {
        assertTrue(pantalla.nodos.size in 40..60, "nodos=${pantalla.nodos.size}")
        assertEquals("\$4,820.50", pantalla.nodo("n7")?.text)
        assertTrue(pantalla.nodo("n10")!!.isClickable)
        assertFalse(pantalla.nodo("n7")!!.isClickable)
    }

    @Test
    fun `el texto compacto imita el formato de LLMGateway`() {
        val t = PantallaFixture.aTextoCompacto(pantalla)
        assertTrue(t.contains("PANTALLA ACTUAL (app: mx.banco.demo):"))
        assertTrue(t.contains("n10: view=\"btn_transfer\" \"Transferir\" [tocable]"))
    }

    @Test
    fun `pantalla simple valida pasa`() {
        val v = Contratos.validarPantallaSimple(pantallaValida, pantalla)
        assertTrue(v.valido, v.detalle())
    }

    @Test
    fun `saldo inventado se rechaza`() {
        val inventado = pantallaValida.replace("$4,820.50", "$9,999.99")
        val v = Contratos.validarPantallaSimple(inventado, pantalla)
        assertFalse(v.valido)
        assertTrue(v.errores.any { it.contains("inventado") })
    }

    @Test
    fun `valor parcial o en nodo equivocado se rechaza y el exacto pasa`() {
        for (malo in listOf("4", "\$48", "\$4,820.5")) {
            val v = Contratos.validarPantallaSimple(pantallaValida.replace("\$4,820.50", malo), pantalla)
            assertFalse(v.valido, "debia rechazar $malo")
        }
        // valor correcto pero citando otro nodo (n9 es "Ultima actualizacion")
        val otroNodo = pantallaValida.replace("\"nodo\":\"n7\"", "\"nodo\":\"n9\"")
        assertFalse(Contratos.validarPantallaSimple(otroNodo, pantalla).valido)
        // nodo omitido en datos
        val sinNodo = pantallaValida.replace(",\"nodo\":\"n7\"", "")
        assertFalse(Contratos.validarPantallaSimple(sinNodo, pantalla).valido)
        assertTrue(Contratos.validarPantallaSimple(pantallaValida, pantalla).valido)
    }

    @Test
    fun `valor como token delimitado dentro del mismo nodo pasa`() {
        // n9 = "Última actualización: hoy 09:41": "hoy" es token; normaliza mayusculas y espacios
        val nodo = pantalla.nodo("n9")!!
        assertTrue(Contratos.valorEnNodo("  HOY ", nodo))
        assertFalse(Contratos.valorEnNodo("ho", nodo))
    }

    @Test
    fun `nodo repetido entre opciones se rechaza`() {
        val repetido = pantallaValida.replace("\"nodo\":\"n15\"", "\"nodo\":\"n10\"")
        val v = Contratos.validarPantallaSimple(repetido, pantalla)
        assertFalse(v.valido)
        assertTrue(v.errores.any { it.contains("repetido") })
    }

    @Test
    fun `opcion que cita un nodo clicable deshabilitado se rechaza`() {
        assertTrue(pantalla.nodo("n53")!!.isClickable)
        val v = Contratos.validarPantallaSimple(pantallaValida.replace("\"nodo\":\"n15\"", "\"nodo\":\"n53\""), pantalla)
        assertFalse(v.valido)
        assertTrue(v.errores.any { it.contains("deshabilitado") })
    }

    @Test
    fun `nodo inexistente o no clicable se rechaza`() {
        val inexistente = pantallaValida.replace("\"n15\"", "\"n999\"")
        assertTrue(Contratos.validarPantallaSimple(inexistente, pantalla).errores.any { it.contains("inexistente") })
        val noClicable = pantallaValida.replace("\"n15\"", "\"n7\"")
        assertTrue(Contratos.validarPantallaSimple(noClicable, pantalla).errores.any { it.contains("no clicable") })
    }

    @Test
    fun `menos de tres opciones o sin sensible booleano se rechaza`() {
        val pocas = """
            {"titulo":"T","datos":[],"pregunta_guiada":"?",
             "opciones":[{"texto":"a","objetivo":"b","nodo":"n10","sensible":true}]}
        """.trimIndent()
        assertFalse(Contratos.validarPantallaSimple(pocas, pantalla).valido)
        val sinBool = pantallaValida.replace("\"sensible\":false", "\"sensible\":\"no\"")
        assertFalse(Contratos.validarPantallaSimple(sinBool, pantalla).valido)
    }

    @Test
    fun `opcion de dinero sin marcar sensible se anota sin invalidar`() {
        val sinMarcar = pantallaValida.replaceFirst("\"sensible\":true", "\"sensible\":false")
        val v = Contratos.validarPantallaSimple(sinMarcar, pantalla)
        assertTrue(v.valido, v.detalle())
        assertTrue(v.notas.any { it.startsWith("sensibles_sin_marcar") })
    }

    @Test
    fun `faltan campos obligatorios`() {
        assertFalse(Contratos.validarPantallaSimple("""{"opciones":[]}""", pantalla).valido)
        assertFalse(Contratos.validarPantallaSimple("nada", pantalla).valido)
    }

    @Test
    fun `los casos de benchmark validan con el mismo contrato`() {
        val caso = Benchmarks.casoSimplificar(pantalla)
        assertTrue(caso.validar(pantallaValida).valido)
        assertEquals(15, Benchmarks.casosIntencion().size)
        assertTrue(Benchmarks.casoRespuestas().usuario.contains("¿Como sigues hoy?"))
    }
}
