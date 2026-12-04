package com.aura.mvp.engine.simple

import com.aura.mvp.engine.contracts.ScreenSignature
import com.aura.mvp.engine.contracts.SimpleDatum
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleScreen
import com.aura.mvp.engine.fakes.bankFixtureState
import com.aura.mvp.engine.fakes.sampleBankScreen
import com.aura.mvp.engine.fakes.sampleBankState
import com.aura.mvp.engine.routines.StructuralScreenSigner
import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LruSimpleScreenCacheTest {

    private var now = 1_000L
    private var version: String? = "1"
    private val cache = LruSimpleScreenCache(appVersion = { version }, clock = { now })
    private val signer = StructuralScreenSigner()
    private val sig = ScreenSignature("mx.banco.demo", "h1")

    /** Misma pantalla leída otra vez: ids corridos, saldo nuevo y un nodo extra al principio. */
    private fun rereadBank(balance: String): ScreenState {
        val s = sampleBankState(balance)
        return s.copy(nodes = listOf(ScreenNode("n0", text = "Hola", className = "android.widget.TextView")) +
            s.nodes.map { it.copy(nodeId = "n" + (it.nodeId.drop(1).toInt() + 1)) })
    }

    @Test fun `sin entrada es null`() { assertNull(cache.get(sig, sampleBankState())) }

    @Test fun `misma pantalla devuelve lo guardado`() {
        cache.put(sig, sampleBankScreen(), sampleBankState())
        assertEquals(sampleBankScreen(), cache.get(sig, sampleBankState()))
    }

    @Test fun `con otros ids reubica las opciones y refresca el saldo`() {
        cache.put(sig, sampleBankScreen(), sampleBankState("$4,820"))
        val again = rereadBank("$5,100")
        val s = cache.get(sig, again)!!
        assertEquals(listOf("n4", "n5", "n6"), s.options.map { it.nodeId })
        assertEquals(sampleBankScreen().options.map { it.text }, s.options.map { it.text })
        assertEquals(SimpleDatum("Tu saldo", "$5,100", "n3"), s.data.single())
        assertEquals(sampleBankScreen().title, s.title)
        assertEquals(sampleBankScreen().guidedQuestion, s.guidedQuestion)
    }

    @Test fun `un dato que era parte del texto conserva su valor`() {
        val state = bankFixtureState()
        val screen = SimpleScreen("Banco", listOf(SimpleDatum("Cuenta", "****4821", "n5")),
            listOf(SimpleOption("A", nodeId = "n10"), SimpleOption("B", nodeId = "n11"), SimpleOption("C", nodeId = "n24")))
        cache.put(sig, screen, state)
        val changed = state.copy(nodes = state.nodes.map { if (it.nodeId == "n5") it.copy(text = "Cuenta de nómina ****9999") else it })
        assertEquals("****4821", cache.get(sig, changed)!!.data.single().value)
    }

    @Test fun `si una opcion ya no esta es un fallo de cache`() {
        cache.put(sig, sampleBankScreen(), sampleBankState())
        val noHelp = sampleBankState().let { s -> s.copy(nodes = s.nodes.filterNot { it.nodeId == "n5" }) }
        assertNull(cache.get(sig, noHelp))
        assertNotNull(cache.get(sig, sampleBankState()), "la entrada sigue para la próxima visita")
    }

    @Test fun `dos candidatos con el mismo id y texto es un fallo, no se adivina`() {
        val state = bankFixtureState()
        val screen = SimpleScreen("Banco", emptyList(),
            listOf(SimpleOption("Ayer", nodeId = "n28"), SimpleOption("B", nodeId = "n11"), SimpleOption("C", nodeId = "n24")))
        cache.put(sig, screen, state)
        assertEquals("n28", cache.get(sig, state)!!.options[0].nodeId, "Depósito de nómina es único por texto")
        val twice = state.copy(nodes = state.nodes + state.nodes.first { it.nodeId == "n28" }.copy(nodeId = "n60"))
        assertNull(cache.get(sig, twice))
    }

    @Test fun `nodos sin id se reconocen por clase y texto`() {
        val state = ScreenState(activePackage = "mx.app", nodes = listOf(
            ScreenNode("n0", text = "Pagar", className = "android.view.View", isClickable = true),
            ScreenNode("n1", text = "Ajustes", className = "android.view.View", isClickable = true),
            ScreenNode("n2", text = "Ayuda", className = "android.view.View", isClickable = true)
        ))
        val screen = SimpleScreen("App", emptyList(), state.nodes.map { SimpleOption(it.text!!, nodeId = it.nodeId) })
        cache.put(sig, screen, state)
        val moved = state.copy(nodes = state.nodes.reversed().mapIndexed { i, n -> n.copy(nodeId = "n${i + 7}") })
        assertEquals(listOf("n9", "n8", "n7"), cache.get(sig, moved)!!.options.map { it.nodeId })
    }

    @Test fun `opciones solo con objetivo pasan tal cual`() {
        val screen = sampleBankScreen().copy(options = sampleBankScreen().options + SimpleOption("Tarjetas", goal = "ver tarjetas"))
        cache.put(sig, screen, sampleBankState())
        assertEquals("ver tarjetas", cache.get(sig, rereadBank("$1"))!!.options.last().goal)
    }

    @Test fun `una pantalla que cita nodos de otra no se guarda`() {
        cache.put(sig, sampleBankScreen().copy(options = listOf(SimpleOption("X", nodeId = "n99"))), sampleBankState())
        assertNull(cache.get(sig, sampleBankState()))
    }

    @Test fun `caduca por tiempo`() {
        cache.put(sig, sampleBankScreen(), sampleBankState())
        now += LruSimpleScreenCache.TTL_MS + 1
        assertNull(cache.get(sig, sampleBankState()))
        assertEquals(0, cache.size())
    }

    @Test fun `caduca cuando la app se actualiza y borra todo lo de esa app`() {
        val other = ScreenSignature("mx.banco.demo", "h2")
        val foreign = ScreenSignature("com.otra", "h1")
        cache.put(sig, sampleBankScreen(), sampleBankState())
        cache.put(other, sampleBankScreen(), sampleBankState())
        cache.put(foreign, sampleBankScreen(), sampleBankState())
        version = "2"
        assertNull(cache.get(sig, sampleBankState()))
        assertEquals(1, cache.size())
    }

    @Test fun `si leer la version falla cuenta como desconocida`() {
        val broken = LruSimpleScreenCache(appVersion = { error("sin permiso") }, clock = { now })
        broken.put(sig, sampleBankScreen(), sampleBankState())
        assertNotNull(broken.get(sig, sampleBankState()))
    }

    @Test fun `invalidate borra solo esa app`() {
        cache.put(sig, sampleBankScreen(), sampleBankState())
        cache.put(ScreenSignature("com.otra", "h"), sampleBankScreen(), sampleBankState())
        cache.invalidate("mx.banco.demo")
        assertEquals(1, cache.size())
    }

    @Test fun `guarda solo las ultimas pantallas usadas`() {
        val small = LruSimpleScreenCache(appVersion = { "1" }, clock = { now }, maxEntries = 2)
        val a = ScreenSignature("p", "a"); val b = ScreenSignature("p", "b"); val c = ScreenSignature("p", "c")
        small.put(a, sampleBankScreen(), sampleBankState())
        small.put(b, sampleBankScreen(), sampleBankState())
        small.get(a, sampleBankState())
        small.put(c, sampleBankScreen(), sampleBankState())
        assertNotNull(small.get(a, sampleBankState()))
        assertNull(small.get(b, sampleBankState()))
        assertNotNull(small.get(c, sampleBankState()))
    }

    @Test fun `con la firma real el saldo nuevo cae en la misma entrada`() {
        val first = sampleBankState("$4,820")
        cache.put(signer.signatureOf(first), sampleBankScreen(), first)
        val second = rereadBank("$9,000")
        val hit = cache.get(signer.signatureOf(second), second)
        // El nodo «Hola» extra no es tocable y su clase ya existía: misma firma.
        assertEquals("$9,000", hit!!.data.single().value)
    }
}
