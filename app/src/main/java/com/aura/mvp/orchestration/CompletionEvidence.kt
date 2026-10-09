package com.aura.mvp.orchestration

import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.SystemSetting
import com.aura.mvp.system.accessibility.ScreenState

/** Opening the settings panel does not prove its requested state was applied. */
internal object CompletionEvidence {
    fun supportsCompletion(lastAction: AgentAction?, screen: ScreenState): Boolean {
        if (lastAction !is AgentAction.ToggleSystemSetting || lastAction.setting == SystemSetting.FLASHLIGHT) return true
        val setting = lastAction.setting.name.lowercase()
        return screen.nodes.any {
            val label = "${it.text.orEmpty()} ${it.contentDescription.orEmpty()} ${it.viewIdResourceName.orEmpty()}"
                .lowercase().replace("wi-fi", "wifi").replace("wi fi", "wifi")
            val toggle = it.className.orEmpty().contains("Switch", true) || it.className.orEmpty().contains("CheckBox", true)
            toggle && label.contains(setting) && it.isEnabled && it.isChecked == lastAction.state
        }
    }
}
