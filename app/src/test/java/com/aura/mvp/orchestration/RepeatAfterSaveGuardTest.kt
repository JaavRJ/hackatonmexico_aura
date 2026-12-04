package com.aura.mvp.orchestration

import com.aura.mvp.orchestration.RepeatAfterSaveGuard.Verdict
import com.aura.mvp.system.accessibility.ScreenNode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RepeatAfterSaveGuardTest {
    private fun node(text: String? = null, desc: String? = null) = ScreenNode("n", text = text, contentDescription = desc, isClickable = true)
    private val add = node(desc = "Add alarm")
    private val ok = node(text = "OK")

    @Test fun `despues de guardar no se vuelve a empezar lo mismo`() {
        // Lo que pasó en el emulador: «Add alarm» → 05 → 45 → «OK» → «Add alarm» otra vez.
        val g = RepeatAfterSaveGuard()
        assertEquals(Verdict.ALLOW, g.check(add)); g.onTapped(add)
        g.onTapped(node(text = "00"))
        assertEquals(Verdict.ALLOW, g.check(ok)); g.onTapped(ok)
        assertEquals(Verdict.WARN, g.check(add), "primero se avisa al agente")
        assertEquals(Verdict.STOP, g.check(node(desc = "add  alarm")), "si insiste, la tarea ya está hecha")
    }

    @Test fun `tras la pregunta la tarea empieza de nuevo y crear otro tambien se frena`() {
        // En el emulador: «Add alarm» se tocó antes de preguntar la hora; la respuesta empezó otra tarea.
        val g = RepeatAfterSaveGuard()
        assertEquals(Verdict.ALLOW, g.check(add), "antes de guardar, crear se permite")
        g.onTapped(node(text = "10")); g.onTapped(ok)
        assertEquals(Verdict.WARN, g.check(add))
        assertEquals(Verdict.STOP, g.check(node(text = "Añadir alarma")))
        val other = RepeatAfterSaveGuard().apply { onTapped(node(text = "Guardar")) }
        assertEquals(Verdict.WARN, other.check(node(desc = "+")))
        assertEquals(Verdict.ALLOW, RepeatAfterSaveGuard().apply { onTapped(ok) }.check(node(text = "Newsletter")), "palabra completa")
    }

    @Test fun `no guarda lo que la app trae por defecto`() {
        // En el emulador: «Add alarm» → «OK» sin poner la hora dejó una alarma a la 1:00.
        val g = RepeatAfterSaveGuard()
        g.onTapped(add)
        assertEquals(Verdict.FILL_FIRST, g.check(ok), "primero se avisa al agente")
        assertEquals(Verdict.ASK, g.check(ok), "si insiste, se pregunta a la persona")
    }

    @Test fun `con un dato puesto si se puede guardar`() {
        val typed = RepeatAfterSaveGuard().apply { onTapped(add); onTyped() }
        assertEquals(Verdict.ALLOW, typed.check(ok))
        val picked = RepeatAfterSaveGuard().apply { onTapped(add); onTapped(node(text = "PM")) }
        assertEquals(Verdict.ALLOW, picked.check(ok), "tocar un valor también cuenta")
        assertEquals(Verdict.ALLOW, RepeatAfterSaveGuard().check(ok), "un OK suelto (un aviso) no es un formulario nuevo")
    }

    @Test fun `antes de guardar se puede tocar lo mismo varias veces`() {
        val g = RepeatAfterSaveGuard()
        g.onTapped(add)
        assertEquals(Verdict.ALLOW, g.check(add))
        g.onTapped(node(text = "Cancel"))
        assertEquals(Verdict.ALLOW, g.check(add), "Cancelar no es guardar")
    }

    @Test fun `botones nuevos despues de guardar si se permiten`() {
        val g = RepeatAfterSaveGuard()
        g.onTapped(add); g.onTapped(node(text = "Guardar"))
        assertEquals(Verdict.ALLOW, g.check(node(text = "Etiqueta")))
        assertEquals(Verdict.ALLOW, g.check(ok), "guardar otra vez en un paso siguiente es válido")
        assertEquals(Verdict.ALLOW, g.check(node()), "sin texto no se puede comparar")
    }

    @Test fun `con dos pasos de guardar cierra lo de antes de cada uno`() {
        val g = RepeatAfterSaveGuard()
        val name = node(text = "Nombre")
        g.onTapped(name); g.onTapped(node(text = "Siguiente"))
        assertEquals(Verdict.ALLOW, g.check(name), "Siguiente no guarda")
        g.onTapped(node(text = "Listo"))
        assertEquals(Verdict.WARN, g.check(name))
    }
}
