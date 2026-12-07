package com.aura.mvp.payments.guard

import java.text.Normalizer
import java.util.Locale

/** Una petición de dinero detectada en un chat; [claimedName] = "soy Juan" si el mensaje lo dice. */
data class MoneyRequest(val reason: String, val amount: Double?, val claimedName: String?)

/** Detector puro (sin Android) de peticiones de dinero en español de México. Sin logs: el texto es privado. */
object MoneyRequestDetector {
    private val strong: List<Pair<String, Regex>> = listOf(
        "deposito" to Regex("""\b(?<!te )deposit(a|ame|alo|arme|ar|es)\b"""),
        "transferencia" to Regex("""\btransfier(e|eme)\b|\btransfiere(me)?\b|\bhazme una transferencia\b"""),
        "mandame dinero" to Regex("""\bmanda(me)? (dinero|lana|feria|varos|pesos|\$)"""),
        "prestamo" to Regex("""\bprestame\b|\bpresta(me)? (dinero|lana|feria|\$)"""),
        "necesita dinero" to Regex("""\bnecesito (dinero|lana|feria|varos|\$|\d)"""),
        "pago" to Regex("""\bpagame\b"""),
        "cuenta" to Regex("""\b(mi|esta) (clabe|cuenta)\b"""),
        "numero nuevo" to Regex("""\bcambie de (numero|cel|celular|telefono)\b|\b(este es )?mi (nuevo|nuevo) (numero|cel|celular)\b|\bnuevo numero\b"""),
    )
    private val amountRe = Regex("""(?:\$\s?)?(\d{1,3}(?:,\d{3})+|\d+)(?:\.(\d{1,2}))?\s*(mil|pesos|varos|lana)?""")
    private val nameRe = Regex("""\bsoy ([a-z]{2,15})\b""")

    fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(Locale("es", "MX")), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    fun detect(text: String): MoneyRequest? {
        val n = normalize(text)
        val reason = strong.firstOrNull { it.second.containsMatchIn(n) }?.first ?: return null
        return MoneyRequest(reason, amount(text, n), claimed(text))
    }

    private fun claimed(original: String): String? {
        val m = nameRe.find(normalize(original)) ?: return null
        // Recupera la capitalización original si está; si no, capitaliza.
        val raw = Regex("""(?i)\bs[oó]y ([\p{L}]{2,15})""").find(original)?.groupValues?.get(1) ?: m.groupValues[1]
        return raw.replaceFirstChar { it.uppercase() }
    }

    private fun amount(original: String, n: String): Double? {
        val hasCurrencyHint = Regex("""\$|pesos|varos|lana| mil\b|\d""").containsMatchIn(n)
        if (!hasCurrencyHint) return null
        val m = amountRe.find(n) ?: return null
        val whole = m.groupValues[1].replace(",", "")
        val value = (whole + (m.groupValues[2].takeIf { it.isNotEmpty() }?.let { ".$it" } ?: "")).toDoubleOrNull() ?: return null
        return if (m.groupValues[3] == "mil") value * 1000 else value
    }
}
