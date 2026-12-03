package com.aura.mvp.engine.replies

import com.aura.mvp.engine.contracts.IncomingChat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Prompt y lector de las respuestas sugeridas (Fase 5). Lo comparten Gemma local y la nube.
 * Basado en `Benchmarks.SISTEMA_RESPUESTAS` del spike; cada token cuesta latencia en el teléfono,
 * así que se mantiene corto (~200 tokens).
 */
object ReplyPrompt {

    const val MAX_CHARS = 100

    val SYSTEM = """
        Eres AURA, un asistente que ayuda a una persona mayor a contestar mensajes.
        Recibes un chat y propones EXACTAMENTE 3 respuestas distintas al ultimo mensaje entrante.
        Cada una: corta (maximo 12 palabras), calida, en primera persona, en el idioma del chat, sin emojis salvo que el chat los use.
        Varia: una afirmativa o calida, una que pregunte de vuelta, una que deje la charla para despues.
        Responde SOLO con JSON, sin texto extra ni markdown: {"respuestas":["...","...","..."]}
        Ejemplo:
        Ana: ¿Vienes a comer el domingo?
        {"respuestas":["Claro que sí, ahí estaré","¿A qué hora te esperamos?","Déjame ver y te confirmo luego"]}
    """.trimIndent()

    /** Formato de `CHAT_EJEMPLO`: contacto, un renglón por mensaje (`Tú:` los propios) y marca del último entrante. */
    fun userMessage(chat: IncomingChat): String {
        val lastIncoming = chat.messages.indexOfLast { !it.fromMe }
        return buildString {
            append("CHAT CON: ").append(chat.contactName)
            chat.messages.forEachIndexed { i, m ->
                append('\n')
                append(if (m.fromMe) "Tú" else m.sender.ifBlank { chat.contactName }).append(": ").append(m.text)
                if (i == lastIncoming) append(" (ULTIMO MENSAJE ENTRANTE)")
            }
        }
    }

    private val json = Json { ignoreUnknownKeys = true }
    /** Pares abre/cierra que se recortan solo cuando rodean TODA la respuesta. */
    private val QUOTE_PAIRS = listOf('"' to '"', '“' to '”', '«' to '»', '\'' to '\'')

    private fun stripQuotes(raw: String): String {
        var t = raw.trim()
        while (t.length >= 2 && QUOTE_PAIRS.any { (o, c) -> t.first() == o && t.last() == c }) t = t.substring(1, t.length - 1).trim()
        return t
    }

    /**
     * Lee la salida del modelo. Tolera cercas de markdown y texto alrededor.
     * Recorta espacios y las comillas emparejadas que rodean cada respuesta ("…", “…”, «…», '…'; un apóstrofe o comilla suelta no se toca) y descarta las de más de [MAX_CHARS] caracteres.
     * Devuelve null si no quedan EXACTAMENTE 3 cadenas no vacías y distintas (sin distinguir
     * mayúsculas ni espacios internos repetidos).
     */
    fun parse(output: String): List<String>? {
        val array = extractObject(output)?.get("respuestas") as? JsonArray ?: return null
        val replies = array.map { el ->
            (el as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.let(::stripQuotes).orEmpty()
        }
        if (replies.size != 3 || replies.any { it.isEmpty() || it.length > MAX_CHARS }) return null
        val distinct = replies.map { it.lowercase().replace(Regex("\\s+"), " ") }.toSet()
        return if (distinct.size == 3) replies else null
    }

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
