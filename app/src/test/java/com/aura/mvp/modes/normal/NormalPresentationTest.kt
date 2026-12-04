package com.aura.mvp.modes.normal

import com.aura.mvp.engine.contracts.BannerKind
import com.aura.mvp.engine.contracts.EngineState
import com.aura.mvp.engine.contracts.ResultBanner
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.presentation.AuraTexts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NormalPresentationTest {

    @Test fun `idle no cambia nada`() {
        assertEquals(NormalPresentation.Nothing, presentationFor(EngineState.Idle))
    }

    @Test fun `thinking bloquea con el texto de estado`() {
        assertEquals(
            NormalPresentation.Busy("g", AuraTexts.PREPARING, acting = false),
            presentationFor(EngineState.Thinking("g", AuraTexts.PREPARING))
        )
    }

    @Test fun `acting bloquea con la descripcion`() {
        assertEquals(
            NormalPresentation.Busy("g", AuraTexts.WORKING, acting = true),
            presentationFor(EngineState.Acting("g", AuraTexts.WORKING))
        )
    }

    @Test fun `confirmacion conserva id y pregunta`() {
        assertEquals(
            NormalPresentation.Confirmation("7", "¿Enviar?"),
            presentationFor(EngineState.NeedsConfirmation("7", "¿Enviar?"))
        )
    }

    @Test fun `aclaracion va a la hoja`() {
        assertEquals(
            NormalPresentation.Clarification("¿A quién?"),
            presentationFor(EngineState.NeedsClarification("g", "¿A quién?"))
        )
    }

    @Test fun `done con exito es banner de exito`() {
        assertEquals(
            NormalPresentation.Result(ResultBanner("Hecho", BannerKind.SUCCESS), success = true),
            presentationFor(EngineState.Done("Hecho", true, AgentAction.GoBack))
        )
    }

    @Test fun `done sin exito es banner de error`() {
        assertEquals(
            NormalPresentation.Result(ResultBanner(AuraTexts.TASK_FAILED, BannerKind.ERROR), success = false),
            presentationFor(EngineState.Done(AuraTexts.TASK_FAILED, false))
        )
    }

    @Test fun `failed es banner de error con el motivo`() {
        assertEquals(
            NormalPresentation.Result(ResultBanner("Sin conexión", BannerKind.ERROR), success = false),
            presentationFor(EngineState.Failed("Sin conexión"))
        )
    }

    @Test fun `cancelled es banner neutral con el texto de siempre`() {
        assertEquals(
            NormalPresentation.Result(ResultBanner(AuraTexts.TASK_CANCELLED, BannerKind.NEUTRAL), success = false),
            presentationFor(EngineState.Cancelled)
        )
    }

    @Test fun `estados terminales`() {
        assertTrue(EngineState.Done("x", true).isTerminal())
        assertTrue(EngineState.Failed("x").isTerminal())
        assertTrue(EngineState.Cancelled.isTerminal())
        assertTrue(EngineState.NeedsClarification("g", "q").isTerminal())
        assertFalse(EngineState.Idle.isTerminal())
        assertFalse(EngineState.Thinking("g", "s").isTerminal())
        assertFalse(EngineState.Acting("g", "d").isTerminal())
        assertFalse(EngineState.NeedsConfirmation("1", "q").isTerminal())
    }
}
