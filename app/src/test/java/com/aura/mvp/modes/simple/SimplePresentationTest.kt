package com.aura.mvp.modes.simple

import com.aura.mvp.engine.contracts.ModelPreference
import com.aura.mvp.engine.contracts.SimpleDatum
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleResult
import com.aura.mvp.engine.contracts.SimpleScreenState
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.fakes.sampleBankScreen
import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SimplePresentationTest {

    private val five = sampleBankScreen().copy(
        options = sampleBankScreen().options + SimpleOption("Ver tarjetas", nodeId = "n6") + SimpleOption("Menú", nodeId = "n7")
    )

    @Test fun `cada grado muestra sus tarjetas y en Ligero la de ayuda ocupa un lugar`() {
        assertEquals(3, SimplePresentation.visibleOptions(five, SimplifyLevel.LIGHT).size)
        assertEquals(2, SimplePresentation.visibleOptions(five, SimplifyLevel.LIGHT, hasHelp = true).size)
        assertEquals(3, SimplePresentation.visibleOptions(five, SimplifyLevel.GUIDED, hasHelp = true).size)
        assertEquals(4, SimplePresentation.visibleOptions(five, SimplifyLevel.CARDS, hasHelp = true).size)
        assertEquals(five.options.take(2), SimplePresentation.visibleOptions(SimpleScreenState.Showing(five, SimplifyLevel.LIGHT, helpName = "Laura")))
    }

    @Test fun `pregunta guiada del modelo o armada con las tarjetas`() {
        assertEquals("¿Quieres ver tu saldo o pagar algo?", SimplePresentation.guidedQuestion(five))
        assertEquals(
            "¿Quieres pagar un servicio, enviar dinero o hablar con el banco?",
            SimplePresentation.guidedQuestion(five.copy(guidedQuestion = null))
        )
    }

    @Test fun `la pregunta armada respeta siglas y casos cortos`() {
        assertEquals("¿Quieres IMSS citas o ver recetas?", SimpleTexts.guidedFallback(listOf("IMSS citas", "Ver recetas")))
        assertEquals("¿Quieres pagar?", SimpleTexts.guidedFallback(listOf("Pagar")))
        assertEquals(SimpleTexts.WHAT_TO_DO, SimpleTexts.guidedFallback(emptyList()))
    }

    @Test fun `el globo dice el saludo del modelo y en Guiado la pregunta`() {
        assertEquals(SimpleTexts.WHAT_TO_DO, SimplePresentation.greeting(five, SimplifyLevel.CARDS))
        val greeted = five.copy(greeting = "Estás en tu banco. ¿Qué quieres hacer?")
        assertEquals("Estás en tu banco. ¿Qué quieres hacer?", SimplePresentation.greeting(greeted, SimplifyLevel.CARDS))
        assertEquals(five.guidedQuestion, SimplePresentation.greeting(greeted, SimplifyLevel.GUIDED))
    }

    @Test fun `ventana por estado`() {
        assertEquals(SimpleWindowKind.BOTTOM_BAR, SimplePresentation.windowKind(SimpleScreenState.Showing(five, SimplifyLevel.LIGHT)))
        assertEquals(SimpleWindowKind.FULL_SCREEN, SimplePresentation.windowKind(SimpleScreenState.Showing(five, SimplifyLevel.CARDS)))
        assertEquals(SimpleWindowKind.FULL_SCREEN, SimplePresentation.windowKind(SimpleScreenState.Showing(five, SimplifyLevel.GUIDED)))
        assertEquals(SimpleWindowKind.FULL_SCREEN, SimplePresentation.windowKind(SimpleScreenState.Preparing("Banco")))
        assertEquals(SimpleWindowKind.FULL_SCREEN, SimplePresentation.windowKind(result()))
        assertEquals(SimpleWindowKind.FULL_SCREEN, SimplePresentation.windowKind(SimpleScreenState.Unavailable("x")))
        assertEquals(SimpleWindowKind.NONE, SimplePresentation.windowKind(SimpleScreenState.Working("x")))
    }

    @Test fun `anuncios de TalkBack`() {
        assertEquals("Banco. ${SimpleTexts.PREPARING}", SimplePresentation.announcement(SimpleScreenState.Preparing("Banco")))
        assertEquals("Mi Banco. ${SimpleTexts.WHAT_TO_DO}", SimplePresentation.announcement(SimpleScreenState.Showing(five, SimplifyLevel.CARDS)))
        assertEquals("Mi Banco. ${five.guidedQuestion}", SimplePresentation.announcement(SimpleScreenState.Showing(five, SimplifyLevel.GUIDED)))
        assertEquals(
            "Esto mueve tu dinero. Vas a «Enviar dinero». ¿Quieres continuar?",
            SimplePresentation.announcement(SimpleScreenState.Showing(five, SimplifyLevel.CARDS, confirming = five.options[1]))
        )
        assertEquals("Tienes en tu cuenta: $4,820. Tienes $4,820.", SimplePresentation.announcement(result()))
    }

    @Test fun `que se dice en voz alta`() {
        assertEquals(SimpleTexts.WHAT_TO_DO, SimplePresentation.spokenText(SimpleScreenState.Showing(five, SimplifyLevel.CARDS)))
        assertEquals(five.guidedQuestion, SimplePresentation.spokenText(SimpleScreenState.Showing(five, SimplifyLevel.GUIDED)))
        assertNull(SimplePresentation.spokenText(SimpleScreenState.Showing(five, SimplifyLevel.LIGHT)), "en Ligero la app sigue a la vista")
        assertEquals(
            SimplePresentation.confirmationText(five.options[1]),
            SimplePresentation.spokenText(SimpleScreenState.Showing(five, SimplifyLevel.LIGHT, confirming = five.options[1]))
        )
        assertEquals("Tienes en tu cuenta: $4,820. Tienes $4,820.", SimplePresentation.spokenText(result()))
        assertNull(SimplePresentation.spokenText(SimpleScreenState.Preparing("x")))
        assertTrue(SimplePresentation.speaksAlways(SimplifyLevel.GUIDED))
        assertFalse(SimplePresentation.speaksAlways(SimplifyLevel.CARDS))
    }

    @Test fun `una tarjeta sensible avisa en su descripcion`() {
        assertEquals("Enviar dinero. Te pido confirmar.", SimplePresentation.optionDescription(five.options[1]))
        assertEquals("Pagar un servicio", SimplePresentation.optionDescription(five.options[0].copy(sensitive = false)))
    }

    @Test fun `el titulo de la confirmacion dice si mueve dinero`() {
        assertEquals(SimpleTexts.CONFIRM_MONEY_TITLE, SimplePresentation.confirmTitle(SimpleOption("Mandar dinero", nodeId = "n1", sensitive = true)))
        assertEquals(SimpleTexts.CONFIRM_MONEY_TITLE, SimplePresentation.confirmTitle(SimpleOption("Pagar la luz", nodeId = "n1", sensitive = true)))
        assertEquals(SimpleTexts.CONFIRM_TITLE, SimplePresentation.confirmTitle(SimpleOption("Cerrar sesión", nodeId = "n1", sensitive = true)))
        assertEquals(SimpleTexts.CONFIRM_TITLE, SimplePresentation.confirmTitle(SimpleOption("Borrar el chat", nodeId = "n1", sensitive = true)))
    }

    @Test fun `la peticion al motor lleva la tarea y el boton por donde empieza`() {
        val option = SimpleOption("Ver cuánto dinero tengo", goal = "ver el saldo de mi cuenta", nodeId = "n3")
        val node = ScreenNode("n3", text = "Mis   productos", isClickable = true)
        assertEquals("ver el saldo de mi cuenta (empieza por «Mis productos»)", SimplePresentation.engineGoal(option, node))
        assertEquals("ver el saldo de mi cuenta", SimplePresentation.engineGoal(option, null))
        assertEquals(
            "Ayuda",
            SimplePresentation.engineGoal(SimpleOption("Ayuda", nodeId = "n5"), ScreenNode("n5", text = "ayuda", isClickable = true)),
            "si el botón dice lo mismo no se repite"
        )
        assertEquals(
            "llamar a Laura (empieza por «Llamada de voz»)",
            SimplePresentation.engineGoal(SimpleOption("Llamar", goal = "llamar a Laura", nodeId = "n2"), ScreenNode("n2", contentDescription = "Llamada de voz"))
        )
    }

    @Test fun `razones para no simplificar en orden`() {
        val p = SimplePresentation
        assertEquals(SimpleTexts.NO_SERVICE, p.blockedReason(false, ModelPreference.LOCAL_ONLY, false))
        assertEquals(SimpleTexts.LOCAL_ONLY, p.blockedReason(true, ModelPreference.LOCAL_ONLY, true))
        assertEquals(SimpleTexts.OFFLINE, p.blockedReason(true, ModelPreference.LOCAL_AND_CLOUD, false))
        assertNull(p.blockedReason(true, ModelPreference.LOCAL_AND_CLOUD, true))
    }

    @Test fun `en apps protegidas el globo avisa que solo lee y las sensibles no piden confirmar`() {
        val showing = SimpleScreenState.Showing(five, SimplifyLevel.CARDS, readOnly = true)
        assertEquals("${SimpleTexts.WHAT_TO_DO} ${SimpleTexts.READ_ONLY_NOTE}", SimplePresentation.spokenText(showing))
        assertEquals("Mi Banco. ${SimpleTexts.WHAT_TO_DO} ${SimpleTexts.READ_ONLY_NOTE}", SimplePresentation.announcement(showing))
        assertEquals("Enviar dinero", SimplePresentation.optionDescription(five.options[1], readOnly = true))
    }

    @Test fun `donde tocar sale del texto del boton y su lugar en la pantalla`() {
        val state = ScreenState(
            activePackage = "x",
            nodes = listOf(
                ScreenNode("n0", text = "Fondo", bounds = listOf(0, 0, 1080, 2400)),
                ScreenNode("n1", text = "Movimientos", isClickable = true, bounds = listOf(0, 2200, 300, 2400)),
                ScreenNode("n2", contentDescription = "Menú", isClickable = true, bounds = listOf(960, 60, 1080, 180)),
                ScreenNode("n3", isClickable = true, bounds = listOf(400, 1100, 680, 1300)),
                ScreenNode("n4", text = "Sin lugar", isClickable = true)
            )
        )
        val p = SimplePresentation
        assertEquals("En la app, toca «Movimientos», abajo a la izquierda.", p.whereToTap(state.nodes[1], state))
        assertEquals("En la app, toca «Menú», arriba a la derecha.", p.whereToTap(state.nodes[2], state))
        assertEquals("En la app, toca el botón que está en medio.", p.whereToTap(state.nodes[3], state))
        assertEquals("En la app, toca «Sin lugar».", p.whereToTap(state.nodes[4], state))
        assertEquals("Búscalo en la app; yo no puedo tocar aquí.", p.whereToTap(null, state))
    }

    private fun result() = SimpleScreenState.Result(
        "Tu banco", "banco", SimpleResult("Tienes $4,820.", listOf(SimpleDatum("Tienes en tu cuenta", "$4,820"))), success = true
    )
}
