package com.aura.mvp.orchestration

import com.aura.mvp.orchestration.agent.*
import com.aura.mvp.system.accessibility.*
import com.aura.mvp.system.intents.AppNameMatcher
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CompletionEvidenceTest {
    @Test fun `opening wifi settings is not equivalent to enabling wifi`() {
        val action = AgentAction.ToggleSystemSetting(SystemSetting.WIFI, true)
        assertFalse(CompletionEvidence.supportsCompletion(action, ScreenState(nodes = listOf(ScreenNode("n0", text = "Wi-Fi")))))
        assertFalse(CompletionEvidence.supportsCompletion(action, ScreenState(nodes = listOf(ScreenNode("n0", text = "Wi-Fi", className = "Switch", isChecked = false)))))
        assertTrue(CompletionEvidence.supportsCompletion(action, ScreenState(nodes = listOf(ScreenNode("n0", text = "Wi-Fi", className = "Switch", isChecked = true)))))
    }
    @Test fun `unrelated switch does not prove bluetooth was disabled`() {
        val action = AgentAction.ToggleSystemSetting(SystemSetting.BLUETOOTH, false)
        assertFalse(CompletionEvidence.supportsCompletion(action, ScreenState(nodes = listOf(ScreenNode("n0", text = "Wi-Fi", className = "Switch", isChecked = false)))))
        assertTrue(CompletionEvidence.supportsCompletion(action, ScreenState(nodes = listOf(ScreenNode("n0", text = "Bluetooth", className = "Switch", isChecked = false)))))
    }
    @Test fun `app aliases must match complete words`() {
        assertFalse(AppNameMatcher.containsPhrase("abre excel", "x"))
        assertFalse(AppNameMatcher.containsPhrase("interfaz", "face"))
        assertFalse(AppNameMatcher.containsPhrase("facebook", "face"))
        assertTrue(AppNameMatcher.containsPhrase("abre el face", "face"))
        assertTrue(AppNameMatcher.containsPhrase("abre google fotos", "google fotos"))
    }
}
