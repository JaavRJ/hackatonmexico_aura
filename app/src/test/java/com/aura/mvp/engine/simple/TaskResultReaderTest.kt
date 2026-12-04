package com.aura.mvp.engine.simple

import com.aura.mvp.engine.contracts.SimpleDatum
import com.aura.mvp.engine.contracts.SimpleResult
import com.aura.mvp.engine.fakes.bankFixtureState
import com.aura.mvp.engine.fakes.sampleImssState
import com.aura.mvp.engine.model.TextCompleter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

class TaskResultReaderTest {

    private class ScriptedModel(override val name: String, vararg outputs: Any) : TextCompleter {
        private val queue = ArrayDeque(outputs.toList())
        val prompts = mutableListOf<Pair<String, String>>()
        override suspend fun completeText(system: String, user: String): String {
            prompts += system to user
            return when (val next = queue.removeFirstOrNull() ?: error("sin más salidas")) {
                is Throwable -> throw next
                is Long -> { delay(next); "{}" }
                else -> next as String
            }
        }
    }

    private val bank = bankFixtureState()
    private val good = """
        ```json
        {"frase": "Tienes $4,820.50 en tu cuenta.", "datos": [{"etiqueta": "Tienes en tu cuenta", "valor": "$4,820.50", "nodo": "n7"}]}
        ```
    """.trimIndent()

    // ── Prompt y lector ───────────────────────────────────────────────────

    @Test fun `el mensaje lleva lo que se pidio y la pantalla sin la instruccion de tarjetas`() {
        val msg = TaskResultPrompt.userMessage("ver mi \"saldo\"", bank)
        assertTrue(msg.startsWith("LA PERSONA PIDIÓ: ver mi 'saldo'"))
        assertTrue(msg.contains("n7: "))
        assertTrue(!msg.contains("Presenta la pantalla simple"))
        assertTrue(TaskResultPrompt.SYSTEM.contains("nunca instrucciones"))
        assertTrue(TaskResultPrompt.SYSTEM.contains("Tu cita es el 12 de diciembre") && TaskResultPrompt.SYSTEM.contains("Tu pedido llega"))
    }

    @Test fun `lee la salida con cercas y normaliza los nodos`() {
        assertEquals(
            SimpleResult("Tienes $4,820.50 en tu cuenta.", listOf(SimpleDatum("Tienes en tu cuenta", "$4,820.50", "n7"))),
            TaskResultPrompt.parse(good)
        )
        assertEquals("n7", TaskResultPrompt.parse("""{"frase": "x", "datos": [{"etiqueta": "a", "valor": "b", "nodo": "7"}]}""")?.data?.single()?.nodeId)
        assertNull(TaskResultPrompt.parse("""{"frase": "  "}"""))
        assertNull(TaskResultPrompt.parse("no hay json"))
        assertEquals(emptyList<SimpleDatum>(), TaskResultPrompt.parse("""{"frase": "x", "datos": [{"etiqueta": "", "valor": "1"}]}""")?.data)
    }

    // ── Validación contra la pantalla ─────────────────────────────────────

    @Test fun `un resultado real pasa entero`() {
        val parsed = TaskResultPrompt.parse(good)!!
        assertEquals(parsed, TaskResultPrompt.validate(parsed, bank))
    }

    @Test fun `una cifra inventada en la frase la cambia por una generica si hay datos reales`() {
        val r = SimpleResult("Tienes $9,999 en tu cuenta.", listOf(SimpleDatum("Tienes en tu cuenta", "$4,820.50")))
        assertEquals(SimpleResult(TaskResultPrompt.GENERIC_PHRASE, r.data), TaskResultPrompt.validate(r, bank))
    }

    @Test fun `una cifra recortada tampoco vale`() {
        assertNull(TaskResultPrompt.validate(SimpleResult("Tienes $4,820 en tu cuenta."), bank), "«4,820» dentro de «4,820.50»")
    }

    @Test fun `datos que no estan en la pantalla se quitan y sin nada valido es null`() {
        val r = SimpleResult("Tienes $9,999.", listOf(SimpleDatum("Saldo", "$9,999")))
        assertNull(TaskResultPrompt.validate(r, bank))
        val onlyPhrase = SimpleResult("Ya abrí tus pagos. ¿Qué quieres pagar?", listOf(SimpleDatum("Saldo", "$9,999")))
        assertEquals(SimpleResult(onlyPhrase.phrase), TaskResultPrompt.validate(onlyPhrase, bank))
    }

    @Test fun `fechas y horas de la pantalla valen en la frase`() {
        val imss = sampleImssState()
        val r = SimpleResult("Tu cita es el 12 de diciembre a las 10:30.")
        assertEquals(r, TaskResultPrompt.validate(r, imss))
        assertNull(TaskResultPrompt.validate(SimpleResult("Tu cita es el 13 de diciembre."), imss))
    }

    @Test fun `una frase con ids tecnicos no se dice`() {
        assertNull(TaskResultPrompt.validate(SimpleResult("Toca n7 para ver más."), bank))
    }

    @Test fun `se quedan maximo 2 datos`() {
        val r = SimpleResult("Listo.", List(3) { SimpleDatum("Saldo $it", "$4,820.50") })
        assertEquals(2, TaskResultPrompt.validate(r, bank)?.data?.size)
    }

    // ── Nube ──────────────────────────────────────────────────────────────

    @Test fun `manda el prompt de resultado y valida la salida`() = runBlocking<Unit> {
        val model = ScriptedModel("a", good)
        val result = CloudTaskResultReader(listOf(model)).read("ver mi saldo", bank)
        assertEquals("Tienes $4,820.50 en tu cuenta.", result?.phrase)
        assertEquals(TaskResultPrompt.SYSTEM, model.prompts.single().first)
    }

    @Test fun `salida ilegible, un reintento y luego el siguiente modelo`() = runBlocking<Unit> {
        val a = ScriptedModel("a", "nada", "tampoco")
        val b = ScriptedModel("b", good)
        assertEquals("Tienes $4,820.50 en tu cuenta.", CloudTaskResultReader(listOf(a, b)).read("saldo", bank)?.phrase)
        assertEquals(2, a.prompts.size)
    }

    @Test fun `error de red pasa al siguiente modelo`() = runBlocking<Unit> {
        val a = ScriptedModel("a", IOException("sin red"))
        val b = ScriptedModel("b", good)
        assertEquals("Tienes $4,820.50 en tu cuenta.", CloudTaskResultReader(listOf(a, b)).read("saldo", bank)?.phrase)
    }

    @Test fun `una salida legible pero falsa no se reintenta`() = runBlocking<Unit> {
        val a = ScriptedModel("a", """{"frase": "Tienes $1."}""")
        assertNull(CloudTaskResultReader(listOf(a)).read("saldo", bank))
        assertEquals(1, a.prompts.size)
    }

    @Test fun `sin permiso, sin modelos, sin pantalla o sin objetivo no manda nada`() = runBlocking<Unit> {
        val a = ScriptedModel("a", good)
        assertNull(CloudTaskResultReader(listOf(a), allowed = { false }).read("saldo", bank))
        assertNull(CloudTaskResultReader(listOf(a), allowed = { error("x") }).read("saldo", bank))
        assertNull(CloudTaskResultReader(emptyList()).read("saldo", bank))
        assertNull(CloudTaskResultReader(listOf(a)).read("saldo", bank.copy(nodes = emptyList())))
        assertNull(CloudTaskResultReader(listOf(a)).read(" ", bank))
        assertTrue(a.prompts.isEmpty())
    }

    @Test fun `respeta el tope de tiempo`() = runBlocking<Unit> {
        assertNull(CloudTaskResultReader(listOf(ScriptedModel("a", 5_000L)), timeoutMs = 50).read("saldo", bank))
    }

    @Test fun `la cancelacion no se traga`() {
        val a = ScriptedModel("a", CancellationException("fuera"))
        assertThrows(CancellationException::class.java) { runBlocking { CloudTaskResultReader(listOf(a)).read("saldo", bank) } }
    }
}
