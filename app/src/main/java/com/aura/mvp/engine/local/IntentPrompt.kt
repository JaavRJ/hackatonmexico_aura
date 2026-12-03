package com.aura.mvp.engine.local

import com.aura.mvp.engine.contracts.IntentKind
import com.aura.mvp.engine.contracts.ParsedIntent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Prompt y lector de la clasificación de intención con el modelo local.
 * El texto de [SYSTEM] se copia en `spike-gemma` (`Benchmarks.SISTEMA_INTENCION`); si cambia aquí, cámbialo allá.
 * Cada token cuesta latencia en el teléfono: se mantiene corto.
 */
object IntentPrompt {

    val SYSTEM = """
        Eres el clasificador de intenciones de AURA, un asistente de voz para personas mayores.
        Recibes una frase y respondes SOLO con un objeto JSON, sin texto extra ni markdown:
        {"intencion":"...","app":"...","parametros":{...}}
        "intencion": abrir_app, enviar_mensaje, buscar u otro.
        "app": nombre de la app (WhatsApp, YouTube...) o null.
        "parametros": enviar_mensaje {"contacto","mensaje"}; buscar {"consulta"}; los demas {}.
        Ejemplos:
        "abre WhatsApp" -> {"intencion":"abrir_app","app":"WhatsApp","parametros":{}}
        "mándale a Laura que ya llegué" -> {"intencion":"enviar_mensaje","app":"WhatsApp","parametros":{"contacto":"Laura","mensaje":"ya llegué"}}
        "dile a mi hijo que lo quiero" -> {"intencion":"enviar_mensaje","app":"WhatsApp","parametros":{"contacto":"mi hijo","mensaje":"lo quiero"}}
        "ábreme lo de los videos" -> {"intencion":"abrir_app","app":"YouTube","parametros":{}}
        "quiero ver mis fotos" -> {"intencion":"abrir_app","app":"Fotos","parametros":{}}
        "pon la cámara" -> {"intencion":"abrir_app","app":"Cámara","parametros":{}}
        "busca recetas de mole" -> {"intencion":"buscar","app":null,"parametros":{"consulta":"recetas de mole"}}
        "qué hora es" -> {"intencion":"otro","app":null,"parametros":{}}
    """.trimIndent()

    fun userMessage(transcript: String): String = "Frase del usuario: \"$transcript\""

    private val json = Json { ignoreUnknownKeys = true }

    /** Textos que el modelo escribe en lugar de un null real. */
    private val NULL_TEXTS = setOf("null", "none", "n/a")

    private val kinds = mapOf(
        "abrir_app" to IntentKind.OPEN_APP,
        "enviar_mensaje" to IntentKind.SEND_MESSAGE,
        "buscar" to IntentKind.SEARCH,
        "otro" to IntentKind.OTHER
    )

    /**
     * Lee la salida del modelo. Tolera cercas de markdown y texto alrededor.
     * Devuelve null si falta `intencion`, está fuera del catálogo, `parametros` no es objeto
     * o es `abrir_app` sin `app`.
     */
    fun parse(output: String): ParsedIntent? {
        val obj = extractObject(output) ?: return null
        val kind = kinds[obj["intencion"].nonBlankString()?.lowercase()] ?: return null
        val params = obj["parametros"] as? JsonObject ?: return null
        val app = obj["app"].nonBlankString()?.takeIf { it.lowercase() !in NULL_TEXTS }
        if (kind == IntentKind.OPEN_APP && app == null) return null
        val cleanParams = params.mapNotNull { (k, v) -> v.nonBlankString()?.let { k to it } }.toMap()
        return ParsedIntent(kind, app, cleanParams)
    }

    private fun JsonElement?.nonBlankString(): String? =
        (this as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    /** Primer objeto JSON de la salida (misma lógica que `Contratos.extraerObjeto` del spike). */
    private fun extractObject(output: String): JsonObject? {
        val clean = output.trim()
        val candidates = mutableListOf(clean)
        val start = clean.indexOf('{')
        val end = clean.lastIndexOf('}')
        if (start >= 0 && end > start) candidates += clean.substring(start, end + 1)
        for (c in candidates) {
            val el = runCatching { json.parseToJsonElement(c) }.getOrNull()
            if (el is JsonObject) return el
        }
        return null
    }
}
