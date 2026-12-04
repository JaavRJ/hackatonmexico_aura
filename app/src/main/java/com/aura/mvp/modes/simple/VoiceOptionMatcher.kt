package com.aura.mvp.modes.simple

import com.aura.mvp.engine.contracts.SimpleOption
import java.text.Normalizer

/**
 * T-45. Compara lo que la persona dijo con las tarjetas a la vista ANTES de llamar al modelo.
 * Pura. Nunca adivina: con empate, negación o poca coincidencia devuelve null y la frase va al modelo
 * como petición normal. Una tarjeta sensible elegida por voz sigue pidiendo confirmación (lo hace el modo).
 *
 * Orden:
 * 1. Negación («no», «nada», «ninguna») → null.
 * 2. Ordinal solo («la primera», «la dos», «la última») → esa tarjeta.
 * 3. La frase contiene el texto completo de una tarjeta → esa (si varias, la de texto más largo, sin empate).
 * 4. Palabras en común con el texto y el objetivo (sin palabras vacías; «servicio» = «servicios»): gana la
 *    única con más coincidencias si cubre al menos la mitad de las palabras de su texto.
 */
object VoiceOptionMatcher {

    fun match(heard: String, options: List<SimpleOption>): SimpleOption? {
        val said = normalize(heard)
        if (said.isEmpty() || options.isEmpty()) return null
        val saidWords = said.split(' ')
        if (saidWords.any { it in NEGATIONS }) return null

        ordinalIndex(saidWords, options.size)?.let { return options[it] }

        val contained = options.filter { o ->
            val text = normalize(o.text)
            text.isNotEmpty() && (" $said ").contains(" $text ")
        }
        if (contained.isNotEmpty()) {
            val longest = contained.maxOf { normalize(it.text).length }
            return contained.singleOrNull { normalize(it.text).length == longest }
        }

        val saidStems = contentWords(said).map(::stem).toSet()
        if (saidStems.isEmpty()) return null
        val scored = options.map { o ->
            val textStems = contentWords(normalize(o.text)).map(::stem).toSet()
            val allStems = textStems + contentWords(normalize(o.goal.orEmpty())).map(::stem)
            val hits = allStems.count { it in saidStems }
            val textHits = textStems.count { it in saidStems }
            Triple(o, hits, if (textStems.isEmpty()) 0.0 else textHits.toDouble() / textStems.size)
        }
        val best = scored.maxByOrNull { it.second } ?: return null
        if (best.second == 0 || scored.count { it.second == best.second } > 1) return null
        return if (best.third >= 0.5 || best.second >= 2) best.first else null
    }

    private fun ordinalIndex(words: List<String>, size: Int): Int? {
        val meaningful = words.filterNot { it in ORDINAL_FILLERS }
        if (meaningful.size != 1) return null
        val index = when (val w = meaningful.single()) {
            "ultima", "ultimo" -> size - 1
            else -> ORDINALS[w]
        } ?: return null
        return index.takeIf { it in 0 until size }
    }

    private fun contentWords(text: String): List<String> =
        text.split(' ').filter { it.length >= 3 && it !in STOPWORDS }

    /** Las primeras 5 letras bastan para unir plurales y familias («servicio/s», «transferir/encia»). */
    private fun stem(word: String): String = word.take(5)

    internal fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    private val NEGATIONS = setOf("no", "nada", "ninguna", "ninguno", "tampoco")

    private val ORDINALS = mapOf(
        "primera" to 0, "primero" to 0, "uno" to 0, "una" to 0, "1" to 0,
        "segunda" to 1, "segundo" to 1, "dos" to 1, "2" to 1,
        "tercera" to 2, "tercero" to 2, "tres" to 2, "3" to 2,
        "cuarta" to 3, "cuarto" to 3, "cuatro" to 3, "4" to 3,
        "quinta" to 4, "quinto" to 4, "cinco" to 4, "5" to 4
    )

    private val ORDINAL_FILLERS = setOf(
        "la", "el", "lo", "de", "opcion", "tarjeta", "boton", "numero", "quiero", "quisiera", "dame",
        "elijo", "escojo", "esa", "ese", "esta", "este", "por", "favor", "pues", "a", "ver", "la"
    )

    private val STOPWORDS = setOf(
        "que", "quiero", "quisiera", "por", "favor", "para", "con", "los", "las", "una", "uno", "unos",
        "del", "mis", "mi", "tus", "sus", "esa", "ese", "esto", "esta", "este", "hacer", "puedes", "ayudame",
        "voy", "dame", "pues", "bueno", "porfa", "aura", "oye", "algo", "como", "donde"
    )
}
