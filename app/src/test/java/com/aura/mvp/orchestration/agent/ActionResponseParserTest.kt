package com.aura.mvp.orchestration.agent

import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

internal fun toolResponse(name: String, args: JSONObject = JSONObject(), finish: String = "tool_calls"): JSONObject =
    JSONObject().put("choices", JSONArray().put(JSONObject().put("finish_reason", finish)
        .put("message", JSONObject().put("tool_calls", JSONArray().put(JSONObject()
            .put("function", JSONObject().put("name", name).put("arguments", args.toString())))))))

class ActionResponseParserTest {
    @Test fun `accepts explicit false without switching it on`() {
        val action = ActionResponseParser.parse(toolResponse("toggle_system_setting",
            JSONObject().put("setting", "flashlight").put("state", false)))
        assertEquals(AgentAction.ToggleSystemSetting(SystemSetting.FLASHLIGHT, false), action)
    }
    @Test fun `rejects missing setting or state instead of enabling wifi`() {
        assertNull(ActionResponseParser.parse(toolResponse("toggle_system_setting")))
        assertNull(ActionResponseParser.parse(toolResponse("toggle_system_setting", JSONObject().put("setting", "wifi"))))
        assertNull(ActionResponseParser.parse(toolResponse("toggle_system_setting", JSONObject().put("setting", "invalid").put("state", true))))
    }
    @Test fun `rejects malformed arguments and truncated output`() {
        val response = toolResponse("tap_element", JSONObject().put("element_id", "n2"))
        response.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            .getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").put("arguments", "{")
        assertNull(ActionResponseParser.parse(response))
        assertNull(ActionResponseParser.parse(toolResponse("go_home", finish = "length")))
    }
    @Test fun `rejects unknown tools empty ids invalid directions and string booleans`() {
        assertNull(ActionResponseParser.parse(toolResponse("unknown")))
        assertNull(ActionResponseParser.parse(toolResponse("tap_element", JSONObject().put("element_id", ""))))
        assertNull(ActionResponseParser.parse(toolResponse("scroll", JSONObject().put("direction", "sideways"))))
        assertNull(ActionResponseParser.parse(toolResponse("toggle_system_setting", JSONObject().put("setting", "wifi").put("state", "false"))))
    }
    @Test fun `rejects parallel tools rather than executing the first one`() {
        val response = toolResponse("go_home")
        val calls = response.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getJSONArray("tool_calls")
        calls.put(calls.getJSONObject(0))
        assertNull(ActionResponseParser.parse(response))
    }
    @Test fun `plain text is not a clarification or an action`() {
        val response = JSONObject("""{"choices":[{"message":{"content":"Listo, ya envié el mensaje"}}]}""")
        assertNull(ActionResponseParser.parse(response))
    }
    @Test fun `supports navigation tools including intentionally clearing text`() {
        assertEquals(AgentAction.TapElement("n2"), ActionResponseParser.parse(toolResponse("tap_element", JSONObject().put("element_id", "n2"))))
        assertEquals(AgentAction.TypeText("n2", ""), ActionResponseParser.parse(toolResponse("type_text", JSONObject().put("element_id", "n2").put("text", ""))))
        assertEquals(AgentAction.Scroll(ScrollDirection.UP), ActionResponseParser.parse(toolResponse("scroll", JSONObject().put("direction", "up"))))
        assertEquals(AgentAction.GoHome, ActionResponseParser.parse(toolResponse("go_home")))
    }
}
