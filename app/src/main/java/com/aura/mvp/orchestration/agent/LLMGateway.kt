package com.aura.mvp.orchestration.agent

import com.aura.mvp.BuildConfig
import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
 * Gateway to LLMs (Google Gemini as primary, Groq as fallback) for AURA's decision-making.
 * Uses OpenAI-compatible REST API endpoints for both Gemini and Groq.
 *
 * @param groqApiKey The Groq API key (defaults to BuildConfig.GROQ_API_KEY)
 * @param geminiApiKey The Gemini API key (defaults to BuildConfig.GEMINI_API_KEY)
 */
class LLMGateway(
    private val groqApiKey: String = BuildConfig.GROQ_API_KEY,
    private val geminiApiKey: String = BuildConfig.GEMINI_API_KEY
) {
    companion object {
        private const val GROQ_BASE_URL = "https://api.groq.com/openai/v1/chat/completions"
        private const val GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
        private const val MAX_OUTPUT_TOKENS = 300
        private const val TEMPERATURE = 0.1f // Low temperature for deterministic actions
    }

    private enum class Provider {
        GEMINI,
        GROQ
    }

    private data class ModelCandidate(
        val provider: Provider,
        val model: String
    )

    private val primaryGeminiModels = listOf(
        ModelCandidate(Provider.GEMINI, "gemini-3.5-flash-lite"),
        ModelCandidate(Provider.GEMINI, "gemini-3.1-flash-lite")
    )

    private val fallbackGroqModels = listOf(
        ModelCandidate(Provider.GROQ, "openai/gpt-oss-20b"),
        ModelCandidate(Provider.GROQ, "openai/gpt-oss-120b"),
        ModelCandidate(Provider.GROQ, "qwen/qwen3.8-27b")
    )

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    // ── System Prompt ───────────────────────────────────────────────

    private val systemPrompt = """
        Eres AURA, un asistente inteligente de accesibilidad en Android para adultos mayores.
        Tu trabajo es decidir UN SOLO paso concreto a la vez para cumplir el objetivo del usuario.

        REGLA FUNDAMENTAL:
        Responde SIEMPRE con exactamente UNA function call. Nunca generes texto libre.

        PRINCIPIOS DE ACCIÓN EN CUALQUIER APLICACIÓN:
        1. APERTURA DE APPS:
           - Si la app requerida no está abierta en pantalla, usa diagnose_and_launch_app con su nombre (ej: "whatsapp", "instagram", "youtube", "play store", "spotify").

        2. BÚSQUEDA DIRECTA (Personas, perfiles, videos, canales, apps, música):
           - Si el elemento ya está visible en la pantalla actual: tócalo con tap_element.
           - Si NO está visible a simple vista: NO hagas scroll continuo a ciegas en el muro o feed. Toca el botón o pestaña de búsqueda (lupa / "Buscar" / [tocable]) con tap_element.
           - En cuanto tengas un buscador o campo [editable] activo: escribe el nombre o término DIRECTAMENTE con type_text.
           - En los resultados: toca el perfil, elemento o contacto correcto con tap_element.

        3. MENSAJERÍA SEGURA (WhatsApp, SMS, etc.):
           - Antes de escribir o enviar, VERIFICA el nombre del contacto en la barra superior. Si es el chat de otra persona, sal con go_back.
           - Redacta el mensaje en primera persona de forma limpia ("Dile a X que ya voy" -> "Ya voy").
           - Tras presionar Enviar (send), el mensaje ya se envió: llama de inmediato a goal_reached.

        4. META CUMPLIDA:
           - En cuanto el resultado deseado esté en pantalla (perfil abierto, video reproduciéndose, app instalándose, mensaje enviado, ajuste cambiado): llama INMEDIATAMENTE a goal_reached(summary).

        5. ADULTOS MAYORES Y MODISMOS:
           - Los usuarios suelen usar expresiones coloquiales mexicanas ("el whats", "el face", "el yutu", "se me perdió mi app", "ponte a ver..."). Interpreta siempre la intención con empatía y sentido común.

        REGLAS DE HERRAMIENTAS:
        - Usa tap_element ÚNICAMENTE en elementos marcados como [tocable] o con texto claro (botones, pestañas, enlaces, iconos).
        - Si tras buscar algo no aparece o la instrucción es muy confusa, usa request_clarification(pregunta).
        - NUNCA menciones IDs técnicos (n0, n1) ni JSON en tus mensajes al usuario.
    """.trimIndent()

    // ── Tool Definitions (Function Calling Schema) ──────────────────

    private fun buildToolDefinitions(): JSONArray {
        val tools = JSONArray()

        tools.put(buildFunctionDeclaration(
            name = "tap_element",
            description = "Toca un elemento de pantalla por su ID.",
            parameters = mapOf(
                "element_id" to mapOf("type" to "string", "description" to "ID del nodo (ej: n0, n1, n44)")
            ),
            required = listOf("element_id")
        ))

        tools.put(buildFunctionDeclaration(
            name = "type_text",
            description = "Escribe texto en un campo editable.",
            parameters = mapOf(
                "element_id" to mapOf("type" to "string", "description" to "ID del nodo editable (ej: n0, n1, n44)"),
                "text" to mapOf("type" to "string", "description" to "Texto a escribir")
            ),
            required = listOf("element_id", "text")
        ))

        tools.put(buildFunctionDeclaration(
            name = "scroll",
            description = "Desplaza la pantalla en una direccion.",
            parameters = mapOf(
                "direction" to mapOf(
                    "type" to "string",
                    "description" to "Direccion",
                    "enum" to listOf("up", "down", "left", "right")
                ),
                "element_id" to mapOf(
                    "type" to "string",
                    "description" to "ID del contenedor opcional"
                )
            ),
            required = listOf("direction")
        ))

        tools.put(buildFunctionDeclaration(
            name = "go_back",
            description = "Presiona el boton atras del sistema.",
            parameters = emptyMap(),
            required = emptyList()
        ))

        tools.put(buildFunctionDeclaration(
            name = "open_notifications",
            description = "Abre el panel de notificaciones.",
            parameters = emptyMap(),
            required = emptyList()
        ))

        tools.put(buildFunctionDeclaration(
            name = "open_quick_settings",
            description = "Abre los ajustes rapidos.",
            parameters = emptyMap(),
            required = emptyList()
        ))

        tools.put(buildFunctionDeclaration(
            name = "go_home",
            description = "Va a la pantalla principal (Home).",
            parameters = emptyMap(),
            required = emptyList()
        ))

        tools.put(buildFunctionDeclaration(
            name = "goal_reached",
            description = "El objetivo del usuario se cumplio.",
            parameters = mapOf(
                "summary" to mapOf("type" to "string", "description" to "Resumen breve para el usuario")
            ),
            required = listOf("summary")
        ))

        tools.put(buildFunctionDeclaration(
            name = "diagnose_and_launch_app",
            description = "Abre una aplicacion por su nombre.",
            parameters = mapOf(
                "app_name" to mapOf("type" to "string", "description" to "Nombre de la app (ej: whatsapp)")
            ),
            required = listOf("app_name")
        ))

        tools.put(buildFunctionDeclaration(
            name = "toggle_system_setting",
            description = "Enciende o apaga un ajuste del sistema.",
            parameters = mapOf(
                "setting" to mapOf(
                    "type" to "string",
                    "description" to "Ajuste",
                    "enum" to listOf("wifi", "bluetooth", "flashlight")
                ),
                "state" to mapOf("type" to "boolean", "description" to "true=encender, false=apagar")
            ),
            required = listOf("setting", "state")
        ))

        tools.put(buildFunctionDeclaration(
            name = "request_clarification",
            description = "Pide aclaracion al usuario cuando la instruccion es ambigua.",
            parameters = mapOf(
                "message" to mapOf("type" to "string", "description" to "Pregunta sencilla al usuario")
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
            val response = callWithFallback(userMessage)
            val action = parseFunctionCall(response)

            Timber.i("LLMGateway: decided → ${action?.let { it::class.simpleName }}")
            action
        } catch (e: kotlinx.coroutines.CancellationException) {
            Timber.i("LLMGateway: petición cancelada por el usuario")
            throw e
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

    private fun detectNavigationContext(goal: String, screenState: ScreenState): String? {
        val nodes = screenState.nodes
        if (nodes.isEmpty()) return null
        val lowerGoal = goal.lowercase()

        // 1. Campo de texto editable activo (buscador o mensaje)
        val editable = nodes.firstOrNull { it.isEditable }
        if (editable != null) {
            val isSearch = lowerGoal.contains(Regex("busca|buscar|encuentra|perfil|video|cancion|app|instala"))
            return if (isSearch) {
                "Buscador activo (${editable.nodeId}). Escribe directamente el término con type_text."
            } else {
                "Campo de texto activo (${editable.nodeId}). Escribe el mensaje con type_text."
            }
        }

        // 2. Chat de mensajería (WhatsApp, Telegram, etc.)
        val contactNode = nodes.firstOrNull { node ->
            val id = node.viewIdResourceName?.lowercase() ?: ""
            id.contains("conversation_contact_name") || id.contains("conversation_title")
        }
        if (contactNode != null) {
            val name = contactNode.text ?: contactNode.contentDescription ?: "Desconocido"
            return "Estás dentro del chat con '$name'. Si no es el destinatario pedido, sal con go_back."
        }

        // 3. Pantalla de perfil o app instalada (Meta cumplida)
        val isProfileOrInstalled = nodes.any { node ->
            val text = (node.text ?: node.contentDescription ?: "").lowercase()
            text.contains("seguidores") || text.contains("followers") || text == "abrir" || text == "open"
        }
        if (isProfileOrInstalled && (lowerGoal.contains("perfil") || lowerGoal.contains("instala") || lowerGoal.contains("busca"))) {
            return "El perfil o aplicación ya está visible en pantalla. Si coincide con lo solicitado, llama a goal_reached."
        }

        // 4. Botón o pestaña de búsqueda disponible en cualquier app (lupa)
        val wantsSearch = lowerGoal.contains(Regex("busca|buscar|encuentra|perfil|cuenta|canal|video|cancion|instala"))
        if (wantsSearch) {
            val searchBtn = nodes.firstOrNull { node ->
                val id = node.viewIdResourceName?.lowercase() ?: ""
                val desc = (node.contentDescription ?: node.text ?: "").lowercase()
                (id.contains("search") || desc.contains("buscar") || desc == "search") && node.isClickable
            }
            if (searchBtn != null) {
                return "Botón/pestaña de búsqueda disponible (lupa: ${searchBtn.nodeId}). Tócalo para buscar sin hacer scroll."
            }
        }

        return null
    }

    private fun buildUserMessage(
        goal: String,
        screenState: ScreenState,
        stepHistory: List<String>
    ): String {
        val sb = StringBuilder()

        sb.appendLine("OBJETIVO DEL USUARIO: $goal")
        sb.appendLine()

        val navContext = detectNavigationContext(goal, screenState)
        if (navContext != null) {
            sb.appendLine("AVISO DE NAVEGACIÓN: $navContext")
            sb.appendLine()
        }

        // Screen state (compactado para minimizar consumo de TPM en cuenta gratuita)
        sb.appendLine("PANTALLA ACTUAL (app: ${screenState.activePackage ?: "desconocida"}):")
        if (screenState.nodes.isEmpty()) {
            sb.appendLine("  [pantalla vacia o no disponible]")
        } else {
            for (node in screenState.nodes) {
                val hasText = !node.text.isNullOrBlank()
                val hasDesc = !node.contentDescription.isNullOrBlank() && node.contentDescription != node.text
                if (!hasText && !hasDesc && !node.isClickable && !node.isEditable) {
                    continue
                }

                sb.append("  ${node.nodeId}: ")
                val resId = node.viewIdResourceName?.substringAfter(":id/")
                if (!resId.isNullOrBlank()) sb.append("view=\"$resId\" ")
                if (hasText) sb.append("\"${node.text}\" ")
                if (hasDesc) sb.append("desc=\"${node.contentDescription}\" ")
                if (node.isClickable) sb.append("[tocable] ")
                if (node.isEditable) sb.append("[editable] ")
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

    private suspend fun callWithFallback(userMessage: String): JSONObject {
        var lastException: Exception? = null

        // 1. Intento primario con Google Gemini (gemini-3.5-flash-lite, gemini-3.1-flash-lite)
        if (geminiApiKey.isNotBlank()) {
            for (candidate in primaryGeminiModels) {
                try {
                    val result = callModel(candidate, userMessage)
                    Timber.i("LLMGateway: éxito usando modelo Gemini '${candidate.model}'")
                    return result
                } catch (e: Exception) {
                    lastException = e
                    Timber.w("LLMGateway: modelo Gemini '${candidate.model}' falló (${e.message}). Intentando siguiente opción...")
                }
            }
        } else {
            Timber.w("LLMGateway: GEMINI_API_KEY no configurada o vacía. Pasando a Groq...")
        }

        // 2. Respaldo secundario con Groq (LPUs ultra-rápidas)
        if (groqApiKey.isNotBlank()) {
            Timber.i("LLMGateway: activando respaldo secundario con Groq...")
            for (pass in 1..2) {
                var minRetrySeconds = Float.MAX_VALUE

                for (candidate in fallbackGroqModels) {
                    try {
                        val result = callModel(candidate, userMessage)
                        Timber.i("LLMGateway: éxito usando modelo Groq '${candidate.model}' (pase $pass)")
                        return result
                    } catch (e: Exception) {
                        lastException = e
                        val msg = e.message ?: ""
                        Timber.w("LLMGateway: modelo Groq '${candidate.model}' falló (pase $pass): $msg")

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
                    Timber.w("LLMGateway: modelos Groq en rate-limit (429). Esperando ${waitMs}ms...")
                    delay(waitMs)
                }
            }
        } else {
            Timber.e("LLMGateway: GROQ_API_KEY no configurada o vacía.")
        }

        throw lastException ?: RuntimeException("Todos los proveedores y modelos (Gemini y Groq) fallaron: ${lastException?.message}")
    }

    private fun extractRetrySeconds(errorMsg: String): Float? {
        val regex = Regex("""try again in ([0-9]+(?:\.[0-9]+)?)s""", RegexOption.IGNORE_CASE)
        val match = regex.find(errorMsg) ?: return null
        return match.groupValues[1].toFloatOrNull()
    }

    private fun callModel(candidate: ModelCandidate, userMessage: String): JSONObject {
        val (url, authHeader) = when (candidate.provider) {
            Provider.GEMINI -> Pair(GEMINI_BASE_URL, "Bearer $geminiApiKey")
            Provider.GROQ -> Pair(GROQ_BASE_URL, "Bearer $groqApiKey")
        }

        val requestBody = JSONObject().apply {
            put("model", candidate.model)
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

            if (candidate.provider == Provider.GROQ) {
                put("max_completion_tokens", MAX_OUTPUT_TOKENS)
                if (candidate.model.startsWith("openai/") || candidate.model.startsWith("qwen/")) {
                    put("reasoning_effort", "low")
                }
            }
        }

        val request = Request.Builder()
            .url(url)
            .header("Authorization", authHeader)
            .post(requestBody.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val response = httpClient.newCall(request).execute()
        val body = response.body?.string() ?: throw RuntimeException("Empty response from API")

        if (!response.isSuccessful) {
            Timber.e("LLM API error ${response.code} (${candidate.provider}/${candidate.model}): $body")
            throw RuntimeException("LLM API error ${response.code} (${candidate.provider}/${candidate.model}): $body")
        }

        val jsonResponse = JSONObject(body)
        val choices = jsonResponse.optJSONArray("choices")
        val firstChoice = choices?.optJSONObject(0)
        val finishReason = firstChoice?.optString("finish_reason")
        val message = firstChoice?.optJSONObject("message")
        val toolCalls = message?.optJSONArray("tool_calls")
        val content = message?.optString("content", "")?.trim()

        if (finishReason == "length" || (toolCalls == null && content.isNullOrBlank())) {
            Timber.w("LLMGateway: model '${candidate.model}' truncated or produced no action (finish_reason=$finishReason)")
            throw RuntimeException("Model '${candidate.model}' failed to produce action (finish_reason=$finishReason)")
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
