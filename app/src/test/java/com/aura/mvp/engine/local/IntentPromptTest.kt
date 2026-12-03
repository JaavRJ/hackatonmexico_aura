package com.aura.mvp.engine.local

import com.aura.mvp.engine.contracts.IntentKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class IntentPromptTest {

    @Test fun `abrir_app con app vacia o null da null`() {
        assertNull(IntentPrompt.parse("""{"intencion":"abrir_app","app":"","parametros":{}}"""))
        assertNull(IntentPrompt.parse("""{"intencion":"abrir_app","app":null,"parametros":{}}"""))
        assertNull(IntentPrompt.parse("""{"intencion":"abrir_app","parametros":{}}"""))
    }

    @Test fun `parametros que no es objeto da null`() {
        assertNull(IntentPrompt.parse("""{"intencion":"buscar","app":null,"parametros":"recetas"}"""))
        assertNull(IntentPrompt.parse("""{"intencion":"buscar","app":null}"""))
    }

    @Test fun `falta intencion da null`() {
        assertNull(IntentPrompt.parse("""{"app":"WhatsApp","parametros":{}}"""))
    }

    @Test fun `params conserva primitivos no nulos como texto y descarta vacios y nulos`() {
        val r = IntentPrompt.parse(
            """{"intencion":"enviar_mensaje","app":"WhatsApp","parametros":{"contacto":"Laura","mensaje":"","extra":3,"n":null}}"""
        )
        assertEquals(mapOf("contacto" to "Laura", "extra" to "3"), r?.params)
    }

    @Test fun `app con texto null none o n-a se trata como ausente`() {
        assertNull(IntentPrompt.parse("""{"intencion":"abrir_app","app":"null","parametros":{}}"""))
        assertNull(IntentPrompt.parse("""{"intencion":"abrir_app","app":"None","parametros":{}}"""))
        assertNull(IntentPrompt.parse("""{"intencion":"buscar","app":"N/A","parametros":{"consulta":"x"}}""")?.app)
    }

    @Test fun `intencion en mayusculas se acepta`() {
        assertEquals(IntentKind.OPEN_APP, IntentPrompt.parse("""{"intencion":"ABRIR_APP","app":"YouTube","parametros":{}}""")?.kind)
    }

    @Test fun `mapea el catalogo completo`() {
        assertEquals(IntentKind.SEARCH, IntentPrompt.parse("""{"intencion":"buscar","app":null,"parametros":{"consulta":"mole"}}""")?.kind)
        val other = IntentPrompt.parse("""{"intencion":"otro","app":null,"parametros":{}}""")
        assertEquals(IntentKind.OTHER, other?.kind)
        assertNull(other?.app)
    }

    @Test fun `basura da null`() {
        assertNull(IntentPrompt.parse(""))
        assertNull(IntentPrompt.parse("hola"))
        assertNull(IntentPrompt.parse("[1,2]"))
    }
}
