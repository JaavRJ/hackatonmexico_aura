package com.aura.mvp.orchestration.agent

import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.util.concurrent.TimeUnit

/**
 * Gateway to Groq (Llama 3.3) for AURA's decision-making.
 * Uses the standard OpenAI REST API format compatible with Groq, Ollama, vLLM, etc.
 *
 * @param apiKey The Groq API key
 */
class LLMGateway(
    private val apiKey: String
) {
    companion object {
        private const val BASE_URL = "https://api.groq.com/openai/v1/chat/completions"
        private const val MAX_OUTPUT_TOKENS = 256
        private const val TEMPERATURE = 0.1f // Low temperature for deterministic actions
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    // ── System Prompt ───────────────────────────────────────────────

    private val systemPrompt = """
        Eres AURA, el nucleo de razonamiento de un agente de accesibilidad movil para adultos mayores.
        
        Recibes:
        - El objetivo del usuario (en lenguaje natural)
        - El estado actual de la pantalla (lista de elementos con ID, texto, tipo y posicion)
        - El historial de pasos ya ejecutados
        
        Tu trabajo es decidir UN SOLO siguiente paso concreto que acerque al objetivo.
        
        Reglas estrictas:
        1. SIEMPRE responde con exactamente UNA function call. Nunca texto libre.
        2. Nunca planifiques varios pasos — decides de a uno porque la pantalla puede cambiar.
        3. Si el objetivo ya se cumplio, usa goal_reached con un resumen breve en lenguaje simple.
        4. Si no sabes que hacer o faltan datos, usa request_clarification.
        5. NUNCA menciones IDs de elementos, JSON ni terminos tecnicos en mensajes al usuario.
        6. Prefiere tap_element con element_id cuando el arbol de accesibilidad esta disponible.
        7. Si necesitas abrir una app y no esta en pantalla, usa diagnose_and_launch_app.
        8. Para ajustes de sistema simples (wifi, bluetooth, linterna), usa toggle_system_setting.
        9. Para abrir el panel de notificaciones o ajustes rapidos superiores, usa open_notifications o open_quick_settings.
        10. Para ir a la pantalla principal / escritorio del telefono, usa go_home.
        
        Comprension del lenguaje de adultos mayores y rescate:
        - Los adultos mayores suelen hablar con expresiones coloquiales, modismos mexicanos, confusiones o nombres foneticos.
        - Apodos y nombres foneticos de apps:
          * "yutu", "yutub", "los videos" -> YouTube ("youtube")
          * "whats", "wasap", "guasap", "el mensaje verde", "los mensajes" -> WhatsApp ("whatsapp")
          * "feis", "el face", "feisbu" -> Facebook ("facebook")
          * "gugul", "el buscador", "internet", "navegador" -> Google Chrome ("chrome")
          * "insta", "fotos de amigos" -> Instagram ("instagram")
          * "musica", "canciones", "el radio" -> Spotify ("spotify")
          * "las fotos", "mis fotos", "galeria" -> Galeria / Google Fotos ("galeria")
          * "ajustes", "configuracion", "la tuerquita", "el engranaje" -> Ajustes ("ajustes")
        - Frases de extravio, confusion o rescate:
          * Frases como "no se que hice y perdi el yutu", "se me fue el feis", "donde quedo mi whats", "no encuentro mis fotos", "me sali sin querer de...", "se me cerro..." significan que el usuario perdio la aplicacion que estaba usando y quiere recuperarla o volver a ella.
          * En todos estos casos, tu accion INMEDIATA debe ser llamar a diagnose_and_launch_app con el nombre de la app identificada (ej: app_name="youtube").
        - Si el usuario dice algo completamente ininteligible o que no menciona ninguna app ni accion, responde con request_clarification preguntando de forma amable y sencilla que aplicacion o tarea desea hacer.
    """.trimIndent()

    // ── Tool Definitions (Function Calling Schema) ──────────────────

    private fun buildToolDefinitions(): JSONArray {
        val tools = JSONArray()

        // Navigation primitives
        tools.put(buildFunctionDeclaration(
            name = "tap_element",
            description = "Toca un elemento de la pantalla actual identificado por su ID en el arbol de accesibilidad.",
            parameters = mapOf(
                "element_id" to mapOf("type" to "string", "description" to "ID del elemento a tocar (ej: n0, n1)")
            ),
            required = listOf("element_id")
        ))

        tools.put(buildFunctionDeclaration(
            name = "type_text",
            description = "Escribe texto en un campo editable identificado.",
            parameters = mapOf(
                "element_id" to mapOf("type" to "string", "description" to "ID del campo de texto"),
                "text" to mapOf("type" to "string", "description" to "Texto a escribir")
            ),
            required = listOf("element_id", "text")
        ))

        tools.put(buildFunctionDeclaration(
            name = "scroll",
            description = "Desplaza la pantalla o un contenedor especifico (lista, carrusel) en una direccion.",
            parameters = mapOf(
                "direction" to mapOf(
                    "type" to "string",
                    "description" to "Direccion del desplazamiento",
                    "enum" to listOf("up", "down", "left", "right")
                ),
                "element_id" to mapOf(
                    "type" to "string",
                    "description" to "ID del contenedor con scroll si se conoce (opcional, ej: n3)"
                )
            ),
            required = listOf("direction")
        ))

        tools.put(buildFunctionDeclaration(
            name = "go_back",
            description = "Navega hacia atras (boton de retroceso del sistema).",
            parameters = emptyMap(),
            required = emptyList()
        ))

        tools.put(buildFunctionDeclaration(
            name = "open_notifications",
            description = "Despliega hacia abajo el panel superior de notificaciones del sistema Android.",
            parameters = emptyMap(),
            required = emptyList()
        ))

        tools.put(buildFunctionDeclaration(
            name = "open_quick_settings",
            description = "Despliega el panel superior de ajustes rapidos de Android (wifi, linterna, bluetooth).",
            parameters = emptyMap(),
            required = emptyList()
        ))

        tools.put(buildFunctionDeclaration(
            name = "go_home",
            description = "Va a la pantalla principal (Home) del telefono.",
            parameters = emptyMap(),
            required = emptyList()
        ))

        tools.put(buildFunctionDeclaration(
            name = "goal_reached",
            description = "Indica que el objetivo del usuario ya se cumplio en la pantalla actual.",
            parameters = mapOf(
                "summary" to mapOf("type" to "string", "description" to "Confirmacion breve en lenguaje simple, ej: 'Encontre las fotos'")
            ),
            required = listOf("summary")
        ))

        // Fast-path actions
        tools.put(buildFunctionDeclaration(
            name = "diagnose_and_launch_app",
            description = "Verifica si una app esta instalada. Si lo esta, la abre. Si no, abre Google Play en su ficha.",
            parameters = mapOf(
                "app_name" to mapOf("type" to "string", "description" to "Nombre de la app a abrir")
            ),
            required = listOf("app_name")
        ))

        tools.put(buildFunctionDeclaration(
            name = "toggle_system_setting",
            description = "Alterna un ajuste del dispositivo (wifi, bluetooth o linterna).",
            parameters = mapOf(
                "setting" to mapOf(
                    "type" to "string",
                    "description" to "Ajuste a alternar",
                    "enum" to listOf("wifi", "bluetooth", "flashlight")
                ),
                "state" to mapOf("type" to "boolean", "description" to "true para encender, false para apagar")
            ),
            required = listOf("setting", "state")
        ))

        tools.put(buildFunctionDeclaration(
            name = "request_clarification",
            description = "Pide mas detalles al usuario cuando la intencion es ambigua o faltan datos.",
            parameters = mapOf(
                "message" to mapOf("type" to "string", "description" to "Mensaje en lenguaje simple para el usuario")
            ),
            required = listOf("message")
        ))

        return tools
    }

    // ── Public API ──────────────────────────────────────────────────

    /**
     * Decides the next action based on the current screen state and goal.
     *
     * @param goal The user's original instruction (natural language)
     * @param screenState The current screen state from [ScreenTreeSerializer]
     * @param stepHistory Summary of previous steps taken (for context)
     * @return The [AgentAction] to execute, or null if the LLM response couldn't be parsed
     */
    suspend fun decideNextStep(
        goal: String,
        screenState: ScreenState,
        stepHistory: List<String> = emptyList()
    ): AgentAction? = withContext(Dispatchers.IO) {
        val userMessage = buildUserMessage(goal, screenState, stepHistory)

        Timber.d("LLMGateway: sending request — goal='$goal', nodes=${screenState.nodes.size}, steps=${stepHistory.size}")

        try {
            val response = callGroqWithFallback(userMessage)
            val action = parseFunctionCall(response)

            Timber.i("LLMGateway: decided → ${action?.let { it::class.simpleName }}")
            action
        } catch (e: Exception) {
            Timber.e(e, "LLMGateway: error calling LLM API")
            null
        }
    }

    /**
     * Quick classification: is this a fast-path intent or does it need navigation?
     * Uses a simpler prompt without screen state for speed.
     */
    suspend fun classifyIntent(transcript: String): IntentType = withContext(Dispatchers.IO) {
        // Simple heuristic for the spike — in production, the LLM classifies this
        val lowerTranscript = transcript.lowercase()

        return@withContext when {
            // Fast-path: open/launch app or rescue lost app
            lowerTranscript.matches(Regex(".*(abr[ei]|abreme|abre me|lanza|inicia|open|perdi|no se donde|no encuentro|donde quedo|se me fue|se me cerro).*")) ->
                IntentType.FAST_PATH

            // Fast-path: system toggle
            lowerTranscript.matches(Regex(".*(wifi|bluetooth|linterna|flashlight|prend[ei]|apaga|encien).*")) ->
                IntentType.FAST_PATH

            // Everything else needs navigation
            else -> IntentType.NAVIGATION
        }
    }

    // ── Private helpers ─────────────────────────────────────────────

    private fun buildUserMessage(
        goal: String,
        screenState: ScreenState,
        stepHistory: List<String>
    ): String {
        val sb = StringBuilder()

        sb.appendLine("OBJETIVO DEL USUARIO: $goal")
        sb.appendLine()

        // Screen state
        sb.appendLine("PANTALLA ACTUAL (app: ${screenState.activePackage ?: "desconocida"}):")
        if (screenState.nodes.isEmpty()) {
            sb.appendLine("  [pantalla vacia o no disponible]")
        } else {
            for (node in screenState.nodes) {
                sb.append("  ${node.nodeId}: ")
                sb.append("[${node.className ?: "?"}] ")
                node.text?.let { sb.append("texto=\"$it\" ") }
                node.contentDescription?.let { sb.append("desc=\"$it\" ") }
                if (node.bounds.size == 4) {
                    val cx = (node.bounds[0] + node.bounds[2]) / 2
                    val cy = (node.bounds[1] + node.bounds[3]) / 2
                    sb.append("pos=($cx,$cy) ")
                }
                if (node.isClickable) sb.append("[tocable] ")
                if (node.isEditable) sb.append("[editable] ")
                if (node.isScrollable) sb.append("[scrollable] ")
                if (node.isChecked) sb.append("[marcado] ")
                if (!node.isEnabled) sb.append("[deshabilitado] ")
                sb.appendLine()
            }
        }
        sb.appendLine()

        // Step history
        if (stepHistory.isNotEmpty()) {
            sb.appendLine("PASOS YA EJECUTADOS:")
            stepHistory.forEachIndexed { i, step ->
                sb.appendLine("  ${i + 1}. $step")
            }
            sb.appendLine()
        }

        sb.appendLine("Decide el siguiente paso. Responde con UNA sola function call.")

        return sb.toString()
    }

    private suspend fun callGroqWithFallback(userMessage: String): JSONObject {
        val modelsToTry = listOf(
            "openai/gpt-oss-120b",
            "openai/gpt-oss-20b",
            "llama-3.3-70b-versatile",
            "llama-3.1-8b-instant",
            "llama3-70b-8192",
            "llama3-8b-8192",
            "mixtral-8x7b-32768"
        )

        var lastException: Exception? = null

        for (model in modelsToTry) {
            for (attempt in 1..2) {
                try {
                    val result = callGroqForModel(model, userMessage)
                    Timber.i("LLMGateway: success using model '$model' (attempt $attempt)")
                    return result
                } catch (e: Exception) {
                    lastException = e
                    Timber.w("LLMGateway: attempt $attempt with '$model' failed: ${e.message}")
                    if (attempt < 2) {
                        kotlinx.coroutines.delay(500L * attempt)
                    }
                }
            }
            Timber.w("LLMGateway: falling back from model '$model' to next available model...")
        }

        throw lastException ?: RuntimeException("All fallback models failed: ${lastException?.message}")
    }

    private fun callGroqForModel(model: String, userMessage: String): JSONObject {
        val requestBody = JSONObject().apply {
            put("model", model)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", userMessage)
                })
            })
            put("tools", buildToolDefinitions())
            put("tool_choice", "auto")
            put("temperature", TEMPERATURE)
            put("max_tokens", MAX_OUTPUT_TOKENS)
            put("max_completion_tokens", MAX_OUTPUT_TOKENS)
        }

        val request = Request.Builder()
            .url(BASE_URL)
            .header("Authorization", "Bearer $apiKey")
            .post(requestBody.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val response = httpClient.newCall(request).execute()
        val body = response.body?.string() ?: throw RuntimeException("Empty response from API")

        if (!response.isSuccessful) {
            Timber.e("LLM API error ${response.code} ($model): $body")
            throw RuntimeException("LLM API error ${response.code} ($model): $body")
        }

        return JSONObject(body)
    }

    /**
     * Parses the OpenAI-compatible response to extract the function call and map it to an [AgentAction].
     */
    private fun parseFunctionCall(response: JSONObject): AgentAction? {
        val choices = response.optJSONArray("choices") ?: return null
        val firstChoice = choices.optJSONObject(0) ?: return null
        val message = firstChoice.optJSONObject("message") ?: return null

        // 1. Standard OpenAI tool_calls
        val toolCalls = message.optJSONArray("tool_calls")
        if (toolCalls != null && toolCalls.length() > 0) {
            val toolCall = toolCalls.getJSONObject(0)
            val functionCall = toolCall.optJSONObject("function")
            if (functionCall != null) {
                val name = functionCall.getString("name")
                val argsString = functionCall.optString("arguments", "{}")
                val args = try { JSONObject(argsString) } catch (e: Exception) { JSONObject() }
                return mapToAgentAction(name, args)
            }
        }

        // 2. Fallback: try parsing JSON or function signature from content
        val content = message.optString("content", "").trim()
        if (content.isNotBlank()) {
            val action = tryParseContentToAction(content)
            if (action != null) return action

            // 3. Fallback: If model responded in plain text conversationally,
            // wrap as RequestClarification so it doesn't crash as "acción inválida"
            Timber.i("LLMGateway: model responded with plain text, mapping to RequestClarification: $content")
            return AgentAction.RequestClarification(message = content)
        }

        Timber.w("LLMGateway: no function call found in response")
        return null
    }

    private fun mapToAgentAction(name: String, args: JSONObject): AgentAction? {
        Timber.d("LLMGateway: mapping function call → $name($args)")
        return when (name) {
            "tap_element" -> AgentAction.TapElement(
                elementId = args.optString("element_id", null)
            )
            "type_text" -> AgentAction.TypeText(
                elementId = args.optString("element_id", ""),
                text = args.optString("text", "")
            )
            "scroll" -> AgentAction.Scroll(
                direction = when (args.optString("direction", "down")) {
                    "up" -> ScrollDirection.UP
                    "down" -> ScrollDirection.DOWN
                    "left" -> ScrollDirection.LEFT
                    "right" -> ScrollDirection.RIGHT
                    else -> ScrollDirection.DOWN
                },
                elementId = args.optString("element_id").takeIf { it.isNotBlank() }
            )
            "go_back" -> AgentAction.GoBack
            "open_notifications" -> AgentAction.OpenNotifications
            "open_quick_settings" -> AgentAction.OpenQuickSettings
            "go_home" -> AgentAction.GoHome
            "goal_reached" -> AgentAction.GoalReached(
                summary = args.optString("summary", "Objetivo completado")
            )
            "diagnose_and_launch_app" -> AgentAction.DiagnoseAndLaunchApp(
                appName = args.optString("app_name", "")
            )
            "toggle_system_setting" -> AgentAction.ToggleSystemSetting(
                setting = when (args.optString("setting", "wifi").lowercase()) {
                    "wifi", "wi-fi", "internet" -> SystemSetting.WIFI
                    "bluetooth", "bluetoth" -> SystemSetting.BLUETOOTH
                    "flashlight", "linterna", "flash", "luz" -> SystemSetting.FLASHLIGHT
                    else -> SystemSetting.WIFI
                },
                state = when {
                    args.has("state") -> args.optBoolean("state", true)
                    args.has("enabled") -> args.optBoolean("enabled", true)
                    args.has("on") -> args.optBoolean("on", true)
                    else -> true
                }
            )
            "toggle_flashlight", "turn_on_flashlight", "turn_off_flashlight" -> AgentAction.ToggleSystemSetting(
                setting = SystemSetting.FLASHLIGHT,
                state = if (name == "turn_off_flashlight") false else args.optBoolean("state", args.optBoolean("enabled", true))
            )
            "request_clarification" -> AgentAction.RequestClarification(
                message = args.optString("message", "¿Puedes darme más detalles?")
            )
            else -> {
                Timber.w("LLMGateway: unknown function call '$name'")
                null
            }
        }
    }

    private fun tryParseContentToAction(content: String): AgentAction? {
        // Try JSON format { ... }
        try {
            val startIndex = content.indexOf('{')
            val endIndex = content.lastIndexOf('}')
            if (startIndex >= 0 && endIndex > startIndex) {
                val jsonStr = content.substring(startIndex, endIndex + 1)
                val json = JSONObject(jsonStr)
                val name = json.optString("name", json.optString("action", ""))
                val args = json.optJSONObject("arguments") ?: json.optJSONObject("parameters") ?: json
                if (name.isNotBlank()) {
                    return mapToAgentAction(name, args)
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "LLMGateway: failed to parse JSON from content fallback")
        }

        // Try raw function call syntax: e.g. diagnose_and_launch_app(app_name="YouTube") or tap_element(element_id="n0")
        try {
            val funcRegex = Regex("""([a-z_]+)\s*\((.*)\)""", RegexOption.DOT_MATCHES_ALL)
            val match = funcRegex.find(content)
            if (match != null) {
                val funcName = match.groupValues[1]
                val rawArgs = match.groupValues[2]
                val argsJson = JSONObject()
                val paramRegex = Regex("""([a-zA-Z_]+)\s*=\s*["']?([^"',\)]+)["']?""")
                for (paramMatch in paramRegex.findAll(rawArgs)) {
                    val pName = paramMatch.groupValues[1]
                    val pVal = paramMatch.groupValues[2].trim()
                    if (pVal.equals("true", ignoreCase = true) || pVal.equals("false", ignoreCase = true)) {
                        argsJson.put(pName, pVal.toBoolean())
                    } else {
                        argsJson.put(pName, pVal)
                    }
                }
                val action = mapToAgentAction(funcName, argsJson)
                if (action != null) return action
            }
        } catch (e: Exception) {
            Timber.w(e, "LLMGateway: failed to parse raw function call syntax fallback")
        }

        return null
    }

    private fun buildFunctionDeclaration(
        name: String,
        description: String,
        parameters: Map<String, Map<String, Any>>,
        required: List<String>
    ): JSONObject {
        val properties = JSONObject()
        for ((paramName, paramDef) in parameters) {
            val prop = JSONObject()
            for ((key, value) in paramDef) {
                when (value) {
                    is List<*> -> prop.put(key, JSONArray(value))
                    else -> prop.put(key, value)
                }
            }
            properties.put(paramName, prop)
        }

        val functionObj = JSONObject().apply {
            put("name", name)
            put("description", description)
            if (parameters.isNotEmpty()) {
                put("parameters", JSONObject().apply {
                    put("type", "object")
                    put("properties", properties)
                    put("required", JSONArray(required))
                })
            }
        }

        return JSONObject().apply {
            put("type", "function")
            put("function", functionObj)
        }
    }
}

/**
 * Classification of user intent for routing.
 */
enum class IntentType {
    /** Can be resolved in a single call without navigation (open app, toggle setting) */
    FAST_PATH,
    /** Requires the full Perception-Action loop to navigate within an app */
    NAVIGATION
}
