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
 * Gateway to the Gemini 3.8 Flash LLM for AURA's decision-making.
 *
 * Responsibilities:
 * - Build the system prompt with safety context
 * - Format screen state + goal + history into LLM-ready input
 * - Parse the LLM's function-calling response into an [AgentAction]
 * - Handle two routes:
 *   1. **Fast-path**: system intents resolved in a single call (launch app, toggle setting)
 *   2. **Navigation**: step-by-step decisions within the Perception-Action loop
 *
 * Uses the Gemini REST API directly via OkHttp for the spike phase.
 * In production, this should migrate to the official Google Gen AI SDK
 * with proper API key security (Firebase AI Logic + App Check).
 *
 * @param apiKey The Gemini API key (for spike/development only — NOT for production)
 */
class LLMGateway(
    private val apiKey: String
) {
    companion object {
        private const val MODEL = "gemini-3.8-flash"
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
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
            description = "Desplaza la pantalla actual en una direccion.",
            parameters = mapOf(
                "direction" to mapOf(
                    "type" to "string",
                    "description" to "Direccion del desplazamiento",
                    "enum" to listOf("up", "down", "left", "right")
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
            val response = callGeminiWithFallback(userMessage)
            val action = parseFunctionCall(response)

            Timber.i("LLMGateway: decided → ${action?.let { it::class.simpleName }}")
            action
        } catch (e: Exception) {
            Timber.e(e, "LLMGateway: error calling Gemini")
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
            // Fast-path: open/launch app
            lowerTranscript.matches(Regex(".*(abr[ei]|abreme|abre me|lanza|inicia|open).*")) ->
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

    private suspend fun callGeminiWithFallback(userMessage: String): JSONObject {
        val modelsToTry = listOf(
            "gemini-2.5-flash",
            "gemini-2.0-flash",
            "gemini-1.5-flash"
        )

        var lastException: Exception? = null

        for (model in modelsToTry) {
            for (attempt in 1..2) {
                try {
                    val result = callGeminiForModel(model, userMessage)
                    Timber.i("LLMGateway: success using model '$model' (attempt $attempt)")
                    return result
                } catch (e: Exception) {
                    lastException = e
                    Timber.w("LLMGateway: attempt $attempt with '$model' failed: ${e.message}")
                    if (attempt < 2) {
                        kotlinx.coroutines.delay(600L * attempt)
                    }
                }
            }
            Timber.w("LLMGateway: falling back from model '$model' to next available model...")
        }

        throw lastException ?: RuntimeException("All Gemini fallback models failed")
    }

    private fun callGeminiForModel(model: String, userMessage: String): JSONObject {
        val requestBody = JSONObject().apply {
            put("system_instruction", JSONObject().put(
                "parts", JSONArray().put(JSONObject().put("text", systemPrompt))
            ))
            put("contents", JSONArray().put(
                JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", userMessage)))
                }
            ))
            put("tools", JSONArray().put(
                JSONObject().put("function_declarations", buildToolDefinitions())
            ))
            put("tool_config", JSONObject().put(
                "function_calling_config", JSONObject().put("mode", "ANY")
            ))
            put("generation_config", JSONObject().apply {
                put("max_output_tokens", MAX_OUTPUT_TOKENS)
                put("temperature", TEMPERATURE)
            })
        }

        val request = Request.Builder()
            .url("$BASE_URL/$model:generateContent?key=$apiKey")
            .post(requestBody.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val response = httpClient.newCall(request).execute()
        val body = response.body?.string() ?: throw RuntimeException("Empty response from Gemini")

        if (!response.isSuccessful) {
            Timber.e("Gemini API error ${response.code} ($model): $body")
            throw RuntimeException("Gemini API error ${response.code} ($model): $body")
        }

        return JSONObject(body)
    }

    /**
     * Parses the Gemini response to extract the function call and map it to an [AgentAction].
     */
    private fun parseFunctionCall(response: JSONObject): AgentAction? {
        val candidates = response.optJSONArray("candidates") ?: return null
        val firstCandidate = candidates.optJSONObject(0) ?: return null
        val content = firstCandidate.optJSONObject("content") ?: return null
        val parts = content.optJSONArray("parts") ?: return null

        for (i in 0 until parts.length()) {
            val part = parts.getJSONObject(i)
            val functionCall = part.optJSONObject("functionCall") ?: continue
            val name = functionCall.getString("name")
            val args = functionCall.optJSONObject("args") ?: JSONObject()

            Timber.d("LLMGateway: parsed function call → $name($args)")

            return when (name) {
                "tap_element" -> AgentAction.TapElement(
                    elementId = args.optString("element_id", null)
                )
                "type_text" -> AgentAction.TypeText(
                    elementId = args.getString("element_id"),
                    text = args.getString("text")
                )
                "scroll" -> AgentAction.Scroll(
                    direction = when (args.getString("direction")) {
                        "up" -> ScrollDirection.UP
                        "down" -> ScrollDirection.DOWN
                        "left" -> ScrollDirection.LEFT
                        "right" -> ScrollDirection.RIGHT
                        else -> ScrollDirection.DOWN
                    }
                )
                "go_back" -> AgentAction.GoBack
                "goal_reached" -> AgentAction.GoalReached(
                    summary = args.getString("summary")
                )
                "diagnose_and_launch_app" -> AgentAction.DiagnoseAndLaunchApp(
                    appName = args.getString("app_name")
                )
                "toggle_system_setting" -> AgentAction.ToggleSystemSetting(
                    setting = when (args.getString("setting")) {
                        "wifi" -> SystemSetting.WIFI
                        "bluetooth" -> SystemSetting.BLUETOOTH
                        "flashlight" -> SystemSetting.FLASHLIGHT
                        else -> SystemSetting.WIFI
                    },
                    state = args.getBoolean("state")
                )
                "request_clarification" -> AgentAction.RequestClarification(
                    message = args.getString("message")
                )
                else -> {
                    Timber.w("LLMGateway: unknown function call '$name'")
                    null
                }
            }
        }

        Timber.w("LLMGateway: no function call found in response")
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

        return JSONObject().apply {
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
