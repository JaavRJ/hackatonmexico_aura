package com.aura.mvp.orchestration.agent

import org.json.JSONObject

/** Only a single, complete tool call can authorize an action. */
internal object ActionResponseParser {
    fun parse(response: JSONObject): AgentAction? = runCatching {
        val choice = response.getJSONArray("choices").getJSONObject(0)
        if (choice.optString("finish_reason") in listOf("length", "content_filter")) return null
        val calls = choice.getJSONObject("message").getJSONArray("tool_calls")
        if (calls.length() != 1) return null
        val function = calls.getJSONObject(0).getJSONObject("function")
        val args = JSONObject(function.getString("arguments"))
        fun text(key: String): String = (args.get(key) as String).also { require(it.isNotBlank()) }
        when (function.getString("name")) {
            "tap_element" -> AgentAction.TapElement(elementId = text("element_id"))
            "type_text" -> AgentAction.TypeText(text("element_id"), args.get("text") as String)
            "scroll" -> AgentAction.Scroll(
                ScrollDirection.valueOf(text("direction").uppercase()),
                args.optString("element_id").takeIf { it.isNotBlank() && it != "null" }
            )
            "go_back" -> AgentAction.GoBack
            "go_home" -> AgentAction.GoHome
            "open_notifications" -> AgentAction.OpenNotifications
            "open_quick_settings" -> AgentAction.OpenQuickSettings
            "goal_reached" -> AgentAction.GoalReached(text("summary"))
            "diagnose_and_launch_app" -> AgentAction.DiagnoseAndLaunchApp(text("app_name"))
            "toggle_system_setting" -> AgentAction.ToggleSystemSetting(
                SystemSetting.valueOf(text("setting").uppercase()), args.get("state") as Boolean
            )
            "request_clarification" -> AgentAction.RequestClarification(text("message"))
            else -> null
        }
    }.getOrNull()
}
