package com.aura.mvp.engine.contracts

import com.aura.mvp.engine.fakes.FakeRoutineMatcher
import com.aura.mvp.engine.fakes.FakeRoutineStore
import com.aura.mvp.engine.fakes.sampleSendIntent
import com.aura.mvp.engine.fakes.sampleWhatsAppRoutine
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RoutinesContractTest {

    @Test fun `la plantilla sustituye parametros conocidos y deja los demas`() {
        val args = mapOf("contacto" to "Laura", "mensaje" to "ya llegué")
        assertEquals("Laura: ya llegué", "{contacto}: {mensaje}".fillTemplate(args))
        assertEquals("{consulta}", "{consulta}".fillTemplate(args))
        assertEquals("sin parámetros", "sin parámetros".fillTemplate(args))
    }

    @Test fun `faltan los parametros ausentes o vacios`() {
        val r = sampleWhatsAppRoutine()
        assertEquals(emptyList<String>(), r.missingParameters(mapOf("contacto" to "Laura", "mensaje" to "hola")))
        assertEquals(listOf("mensaje"), r.missingParameters(mapOf("contacto" to "Laura", "mensaje" to " ")))
    }

    @Test fun `la rutina de ejemplo sobrevive ida y vuelta en JSON`() {
        val r = sampleWhatsAppRoutine()
        val text = RoutineJson.encodeToString(Routine.serializer(), r)
        assertTrue(text.contains("\"tipo\": \"tocar\""), text)
        assertEquals(r, RoutineJson.decodeFromString(Routine.serializer(), text))
    }

    @Test fun `una semilla escrita a mano se lee con claves de mas`() {
        val seed = """
            {
              "id": "youtube.buscar",
              "intent": "SEARCH",
              "appPackage": "com.google.android.youtube",
              "parameters": ["consulta"],
              "comentario": "clave que el formato no conoce",
              "steps": [
                {"tipo": "abrir_app", "packageName": "com.google.android.youtube"},
                {"tipo": "tocar", "target": {"contentDescription": "Buscar"}},
                {"tipo": "escribir", "target": {"className": "android.widget.EditText"}, "value": "{consulta}"},
                {"tipo": "atras"}
              ],
              "seed": true
            }
        """.trimIndent()
        val r = RoutineJson.decodeFromString(Routine.serializer(), seed)
        assertEquals(4, r.steps.size)
        assertTrue(r.steps[2] is RoutineStep.Type)
        assertEquals(Routine.FORMAT_VERSION, r.version)
    }

    @Test fun `dos fallos seguidos desactivan la rutina`() = runTest {
        val store = FakeRoutineStore(listOf(sampleWhatsAppRoutine()))
        val id = "whatsapp.enviar_mensaje"
        assertTrue(store.recordResult(id, success = false)!!.enabled)
        assertFalse(store.recordResult(id, success = false)!!.enabled)
        assertNull(store.find(IntentKind.SEND_MESSAGE, "com.whatsapp"))
    }

    @Test fun `el matcher exige todos los parametros`() = runTest {
        val matcher = FakeRoutineMatcher(FakeRoutineStore(listOf(sampleWhatsAppRoutine())))
        assertNotNull(matcher.match(sampleSendIntent(), "com.whatsapp"))
        assertNull(matcher.match(sampleSendIntent(message = ""), "com.whatsapp"))
        assertNull(matcher.match(sampleSendIntent(), "org.telegram.messenger"))
    }
}
