package com.aura.mvp.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ClarificationContextTest {

    @Test fun `combina la peticion con la respuesta`() {
        assertEquals("crear una alarma. El usuario aclara: a las 7", ClarificationContext.combine("crear una alarma", "a las 7"))
        assertEquals("a las 7", ClarificationContext.combine(null, "a las 7"))
        assertEquals("a las 7", ClarificationContext.combine("  ", "a las 7"))
    }

    @Test fun `tras la aclaracion se quita la pista de por donde empezar`() {
        // En el emulador: con la pista, después de guardar la alarma el agente volvía a tocar «Add alarm».
        val goal = "Crear una nueva alarma" + ClarificationContext.startHint("Add alarm")
        assertEquals("Crear una nueva alarma (empieza por «Add alarm»)", goal)
        assertEquals("Crear una nueva alarma. El usuario aclara: a las 5:45", ClarificationContext.combine(goal, "a las 5:45"))
        assertEquals("ver (empieza) mi saldo. El usuario aclara: sí", ClarificationContext.combine("ver (empieza) mi saldo", "sí"), "solo la pista exacta")
    }
}
