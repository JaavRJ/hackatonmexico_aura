package com.aura.mvp.orchestration

import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SteadyScreenTest {

    private fun state(hash: String, nodes: Int = 1) =
        ScreenState(activePackage = "app", nodes = List(nodes) { ScreenNode("n$it", text = "x") }, stateHash = hash)

    @Test fun `pantalla quieta, una lectura mas y listo`() = runTest {
        var reads = 0
        val result = SteadyScreen.await(state("a")) { reads++; state("a") }
        assertEquals("a", result.stateHash)
        assertEquals(1, reads)
        assertEquals(SteadyScreen.INTERVAL_MS, currentTime)
    }

    @Test fun `una ventana que entra con animacion se espera hasta que deja de moverse`() = runTest {
        // Selector de hora del Reloj: dos lecturas con el botón OK en otra posición y luego quieto.
        val frames = ArrayDeque(listOf(state("mueve1"), state("quieto"), state("quieto")))
        var reads = 0
        val result = SteadyScreen.await(state("entrando")) { reads++; frames.removeFirst() }
        assertEquals("quieto", result.stateHash)
        assertEquals(3, reads)
    }

    @Test fun `con video que nunca se queda quieto devuelve la ultima lectura al tope`() = runTest {
        var n = 0
        val result = SteadyScreen.await(state("f0")) { state("f${++n}") }
        assertEquals("f${SteadyScreen.MAX_MS / SteadyScreen.INTERVAL_MS}", result.stateHash)
        assertEquals(SteadyScreen.MAX_MS, currentTime)
    }

    @Test fun `sin huella no se espera`() = runTest {
        val handmade = state("")
        assertSame(handmade, SteadyScreen.await(handmade) { error("no debe leer") })
    }

    @Test fun `una lectura vacia no cuenta como pantalla quieta`() = runTest {
        // Una lectura vacía (ventana cambiando) no puede tomarse como pantalla quieta.
        val frames = ArrayDeque(listOf(state("vacia", nodes = 0), state("dialogo"), state("dialogo")))
        assertEquals("dialogo", SteadyScreen.await(state("entrando")) { frames.removeFirst() }.stateHash)
        val first = state("a")
        assertSame(first, SteadyScreen.await(first) { state("b", nodes = 0) }, "si nunca se ve, queda la última buena")
    }
}
