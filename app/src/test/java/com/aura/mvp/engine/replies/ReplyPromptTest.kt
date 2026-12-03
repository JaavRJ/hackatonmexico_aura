package com.aura.mvp.engine.replies

import com.aura.mvp.engine.fakes.sampleChat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReplyPromptTest {

    @Test fun `tres validas`() {
        assertEquals(listOf("a", "b", "c"), ReplyPrompt.parse("""{"respuestas":["a","b","c"]}"""))
    }

    @Test fun `con cercas y texto alrededor`() {
        val out = "Claro:\n```json\n{\"respuestas\":[\"Sí\",\"¿Y tú?\",\"Luego\"]}\n```\nListo."
        assertEquals(listOf("Sí", "¿Y tú?", "Luego"), ReplyPrompt.parse(out))
    }

    @Test fun `recorta espacios y comillas`() {
        assertEquals(listOf("a", "b", "c"), ReplyPrompt.parse("""{"respuestas":[" \"a\" ","“b”"," c "]}"""))
    }

    @Test fun `dos o cuatro es null`() {
        assertNull(ReplyPrompt.parse("""{"respuestas":["a","b"]}"""))
        assertNull(ReplyPrompt.parse("""{"respuestas":["a","b","c","d"]}"""))
    }

    @Test fun `duplicadas es null`() {
        assertNull(ReplyPrompt.parse("""{"respuestas":["Hola","hola ","c"]}"""))
    }

    @Test fun `vacia o no cadena es null`() {
        assertNull(ReplyPrompt.parse("""{"respuestas":["a","  ","c"]}"""))
        assertNull(ReplyPrompt.parse("""{"respuestas":["a",2,"c"]}"""))
        assertNull(ReplyPrompt.parse("no es json"))
    }

    @Test fun `mas de 100 caracteres es null`() {
        val largo = "x".repeat(101)
        assertNull(ReplyPrompt.parse("""{"respuestas":["a","b","$largo"]}"""))
        assertEquals(3, ReplyPrompt.parse("""{"respuestas":["a","b","${"x".repeat(100)}"]}""")?.size)
    }

    @Test fun `userMessage marca propios y ultimo entrante`() {
        val text = ReplyPrompt.userMessage(sampleChat())
        val lines = text.lines()
        assertEquals("CHAT CON: Laura (hija)", lines[0])
        assertEquals("Laura: Buenos días mamá, ya llegué a la oficina.", lines[1])
        assertEquals("Tú: Qué bueno hija, avísame cuando salgas.", lines[2])
        assertEquals("Laura: ¿Cómo sigues hoy? (ULTIMO MENSAJE ENTRANTE)", lines[3])
        assertTrue(!lines[1].contains("ULTIMO"))
    }

    @Test fun `comillas emparejadas se recortan`() {
        val out = ReplyPrompt.parse("""{"respuestas":["\"a\"","“b”","«c»"]}""")
        assertEquals(listOf("a", "b", "c"), out)
        assertEquals(listOf("a", "b", "c"), ReplyPrompt.parse("""{"respuestas":["'a'","b","c"]}"""))
    }

    @Test fun `apostrofe o comilla suelta no se toca`() {
        assertEquals(
            listOf("Voy a l'", "\"Sí", "Ya está'"),
            ReplyPrompt.parse("""{"respuestas":["Voy a l'","\"Sí","Ya está'"]}""")
        )
    }

    @Test fun `comillas de pares distintos no se recortan`() {
        assertEquals(listOf("“a\"", "b", "c"), ReplyPrompt.parse("""{"respuestas":["“a\"","b","c"]}"""))
    }
}
