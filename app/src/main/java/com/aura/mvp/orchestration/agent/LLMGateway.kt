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
        private const val MAX_OUTPUT_TOKENS = 300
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
        6. REGLA FUNDAMENTAL PARA ABRIR O LANZAR APPS:
           * Si el usuario pide ABRIR una app, o pide una tarea (enviar mensaje, buscar video, ver fotos) y la aplicacion necesaria NO está en pantalla:
             SIEMPRE llama primero a diagnose_and_launch_app con el nombre de la app (ej: app_name="whatsapp", "youtube", "instagram", etc.).
           * NUNCA uses tap_element para abrir aplicaciones desde la pantalla de inicio o launcher (com.*launcher*). El lanzador de apps nativo es 100% confiable y directo.
        7. Interactuar dentro de una app ya abierta:
           * Usa tap_element con element_id para tocar botones, opciones, chats o contactos en pantalla.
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
        - Busqueda y escritura de texto en apps:
          * Si el usuario pide buscar o escribir algo (ej: "busca Juan", "escribe Hola en la barra de busqueda", "busca en Whatsapp...") y NO hay un campo de texto editable visible en pantalla pero SI ves un icono o boton de "Buscar" / lupa, toca (tap_element) ese boton para abrir la barra de busqueda.
          * Si YA hay un campo editable en pantalla (is_editable=true o clase EditText), escribe directamente en el con type_text usando su element_id y el texto pedido.
        - Envio de mensajes en chats (WhatsApp, Instagram, Messenger, SMS):
          * Si la app no está abierta, primero ábrela con diagnose_and_launch_app.
          * En la pantalla principal de la app de mensajeria:
            a) Si el nombre o apodo del contacto aparece en la lista de chats visibles, tócalo con tap_element.
            b) Si NO aparece en la lista visible, toca el botón de 'Buscar' (lupa) o 'Nuevo chat' / 'Seleccionar contacto' para buscar el contacto.
            c) Si estás en el buscador, escribe el nombre del contacto con type_text y luego toca el resultado.
          * Una vez dentro de la conversación:
            a) Si el campo de texto está editable (is_editable=true o pista 'Mensaje') y aún no has escrito el mensaje:
               Tu ÚNICO paso inmediato es llamar a type_text en ese campo de texto editable.
               NOTA CRÍTICA: En WhatsApp el botón de Enviar NO existe todavía porque la app lo oculta hasta que haya texto (muestra el icono de micrófono). NO busques el botón de Enviar ahora. Escribe primero con type_text.
            b) Redacta el mensaje de forma directa y natural (ej: si el usuario dice "dile que ya voy", escribe "Ya voy"; si dice "mándale un mensaje a mamá que la quiero mucho", escribe "Te quiero mucho"; si dice "dile que no la estoy albureando", escribe "No te estoy albureando").
            c) NUNCA toques mensajes antiguos recibidos ni burbujas anteriores.
          * Si en el historial de pasos YA escribiste el texto:
            Ahora sí aparecerá en pantalla el botón de Enviar (Send, icono de flecha/avión). Tócalo con tap_element.
          * Tras presionar Enviar:
            Finaliza con goal_reached(summary="Mensaje enviado").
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

        // Screen state (compactado para minimizar consumo de TPM en cuenta gratuita)
        sb.appendLine("PANTALLA ACTUAL (app: ${screenState.activePackage ?: "desconocida"}):")
        if (screenState.nodes.isEmpty()) {
            sb.appendLine("  [pantalla vacia o no disponible]")
        } else {
            for (node in screenState.nodes) {
                val hasText = !node.text.isNullOrBlank()
                val hasDesc = !node.contentDescription.isNullOrBlank() && node.contentDescription != node.text
                if (!hasText && !hasDesc && !node.isClickable && !node.isEditable && !node.isScrollable) {
                    continue
                }

                sb.append("  ${node.nodeId}: ")
                if (hasText) sb.append("\"${node.text}\" ")
                if (hasDesc) sb.append("desc=\"${node.contentDescription}\" ")
                if (node.isClickable) sb.append("[tocable] ")
                if (node.isEditable) sb.append("[editable] ")
                if (node.isScrollable) sb.append("[scrollable] ")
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
            "openai/gpt-oss-20b",
            "openai/gpt-oss-120b",
            "qwen/qwen3.8-27b"
        )

        var lastException: Exception? = null

        // 2 pases: en el pase 1 prueba los modelos rápidamente.
        // Si todos están temporalmente en 429 (límite de ráfaga TPM en cuenta gratuita),
        // calcula el tiempo mínimo requerido por Groq (típicamente 1 a 2 segundos) y reintenta.
        for (pass in 1..2) {
            var minRetrySeconds = Float.MAX_VALUE

            for (model in modelsToTry) {
                try {
                    val result = callGroqForModel(model, userMessage)
                    Timber.i("LLMGateway: success using model '$model' (pass $pass)")
                    return result
                } catch (e: Exception) {
                    lastException = e
                    val msg = e.message ?: ""
                    Timber.w("LLMGateway: model '$model' failed (pass $pass): $msg")

                    val retrySec = extractRetrySeconds(msg)
                    if (retrySec != null && retrySec < minRetrySeconds) {
                        minRetrySeconds = retrySec
                    }

                    if (msg.contains("404") || msg.contains("model_not_found")) {
                        continue
                    }
                }
            }

            if (pass == 1) {
                val waitSeconds = if (minRetrySeconds < Float.MAX_VALUE) minRetrySeconds else 1.8f
                val waitMs = (waitSeconds * 1000L).toLong().coerceIn(1200L, 3500L)
                Timber.w("LLMGateway: modelos temporalmente en rate-limit (429). Esperando ${waitMs}ms para liberar TPM antes de reintentar...")
                kotlinx.coroutines.delay(waitMs)
            }
        }

        throw lastException ?: RuntimeException("All fallback models failed: ${lastException?.message}")
    }

    private fun extractRetrySeconds(errorMsg: String): Float? {
        val regex = Regex("""try again in ([0-9]+(?:\.[0-9]+)?)s""", RegexOption.IGNORE_CASE)
        val match = regex.find(errorMsg) ?: return null
        return match.groupValues[1].toFloatOrNull()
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
            if (model.startsWith("openai/") || model.startsWith("qwen/")) {
                put("reasoning_effort", "low")
            }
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

        val jsonResponse = JSONObject(body)
        val choices = jsonResponse.optJSONArray("choices")
        val firstChoice = choices?.optJSONObject(0)
        val finishReason = firstChoice?.optString("finish_reason")
        val message = firstChoice?.optJSONObject("message")
        val toolCalls = message?.optJSONArray("tool_calls")
        val content = message?.optString("content", "")?.trim()

        if (finishReason == "length" || (toolCalls == null && content.isNullOrBlank())) {
            Timber.w("LLMGateway: model '$model' truncated or produced no action (finish_reason=$finishReason)")
            throw RuntimeException("Model '$model' failed to produce action (finish_reason=$finishReason)")
        }

        return jsonResponse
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

        Timber.w("LLMGateway: no function call found in response: $response")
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
