package com.aura.mvp.orchestration

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TypedNumbersTest {

    @Test fun `no escribe una hora que nadie dijo`() {
        // En el emulador: «Añadir una alarma» sin hora → el modelo escribió 7 y 30 y guardó.
        val goal = "Añadir una alarma (empieza por «Add alarm»)"
        assertFalse(TypedNumbers.fromGoal(goal, "7"))
        assertFalse(TypedNumbers.fromGoal(goal, "30"))
    }

    @Test fun `escribe la hora que la persona dio`() {
        val goal = "Crear una nueva alarma. El usuario aclara: a las 5:45 de la mañana"
        assertTrue(TypedNumbers.fromGoal(goal, "05"), "05 vale lo mismo que 5")
        assertTrue(TypedNumbers.fromGoal(goal, "45"))
        assertFalse(TypedNumbers.fromGoal(goal, "46"))
    }

    @Test fun `texto sin numeros y numeros en palabras pasan`() {
        assertTrue(TypedNumbers.fromGoal("mándale a Laura que ya llegué", "ya llegué"))
        assertTrue(TypedNumbers.fromGoal("pon una alarma a las siete y media", "7"), "en palabras no se puede comparar")
        assertTrue(TypedNumbers.fromGoal("transfiere 1,500 a Juan", "1500".let { "1,500" }))
        assertFalse(TypedNumbers.fromGoal("busca recetas", "receta 2024"))
    }
}
