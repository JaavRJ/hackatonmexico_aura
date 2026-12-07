package com.aura.mvp.payments.sell

import com.aura.mvp.payments.api.ChargeRequest
import com.aura.mvp.payments.api.EstadoCobro
import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.api.TipoCharge
import com.aura.mvp.payments.charge.ChargeMessages
import com.aura.mvp.payments.charge.ChargeStatusSource
import kotlinx.coroutines.delay
import java.text.Normalizer

/** "Vende la bici en 1,500 a Juan" -> artículo, monto y comprador (opcional). */
data class SellIntent(val item: String, val monto: Double, val buyer: String?)

object SellParser {
    private val UNITS = mapOf(
        "un" to 1, "uno" to 1, "una" to 1, "dos" to 2, "tres" to 3, "cuatro" to 4, "cinco" to 5, "seis" to 6,
        "siete" to 7, "ocho" to 8, "nueve" to 9, "diez" to 10, "once" to 11, "doce" to 12, "trece" to 13,
        "catorce" to 14, "quince" to 15, "veinte" to 20, "treinta" to 30, "cuarenta" to 40, "cincuenta" to 50,
        "sesenta" to 60, "setenta" to 70, "ochenta" to 80, "noventa" to 90, "cien" to 100, "ciento" to 100,
        "doscientos" to 200, "trescientos" to 300, "cuatrocientos" to 400, "quinientos" to 500,
        "seiscientos" to 600, "setecientos" to 700, "ochocientos" to 800, "novecientos" to 900,
    )

    private fun norm(s: String) =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").trim()

    /** "1,500" · "1500" · "1.500" · "1,500.50" · "mil quinientos" · "dos mil" · "mil". null si no es monto. */
    fun amount(text: String): Double? {
        val t = norm(text).removePrefix("$").trim()
        Regex("^\\d{1,3}([,.]\\d{3})+([.,]\\d{1,2})?$").matchEntire(t)?.let {
            // separador de miles = el que se repite o el que va seguido de 3 dígitos antes del final
            val last = t.lastIndexOfAny(charArrayOf(',', '.'))
            val decimals = t.length - last - 1
            return if (decimals <= 2) {
                (t.substring(0, last).replace(Regex("[,.]"), "") + "." + t.substring(last + 1)).toDoubleOrNull()
            } else t.replace(Regex("[,.]"), "").toDoubleOrNull()
        }
        t.replace(',', '.').toDoubleOrNull()?.let { return it }
        return words(t)
    }

    private fun words(t: String): Double? {
        val ws = t.split(Regex("\\s+")).filter { it.isNotEmpty() && it != "y" && it != "pesos" }
        if (ws.isEmpty()) return null
        var total = 0; var cur = 0
        for (w in ws) when {
            w == "mil" -> { total += (if (cur == 0) 1 else cur) * 1000; cur = 0 }
            UNITS.containsKey(w) -> cur += UNITS.getValue(w)
            else -> return null
        }
        return (total + cur).toDouble().takeIf { it > 0 }
    }

    fun parse(utterance: String): SellIntent? {
        val m = Regex(
            "\\bvend[eoa]r?\\s+(?:mi\\s+|mis\\s+|el\\s+|la\\s+|los\\s+|las\\s+|un\\s+|una\\s+)?(.+?)\\s+(?:en|por)\\s+" +
                "\\$?\\s*([\\p{L}\\d.,\\s]+?)(?:\\s+pesos)?(?:\\s+a\\s+(.+?))?\\s*$",
            RegexOption.IGNORE_CASE,
        ).find(utterance.trim().trimEnd('.', '!')) ?: return null
        val monto = amount(m.groupValues[2]) ?: return null
        return SellIntent(m.groupValues[1].trim(), monto, m.groupValues[3].trim().ifEmpty { null })
    }
}

/** Manda [text] al comprador por el flujo de mensajes de AURA (WhatsApp). true si la app lo aceptó. */
fun interface SellMessenger {
    suspend fun send(buyer: String, text: String): Boolean
}

/** Confirmación final de AURA antes de enviar. true = Enviar. */
fun interface SellConfirmer {
    suspend fun confirm(question: String): Boolean
}

sealed interface SellResult {
    data class NeedBuyer(val mensaje: String) : SellResult
    data class Cancelado(val mensaje: String) : SellResult
    data class Pagado(val monto: Double, val mensaje: String) : SellResult
    data class Terminado(val estado: EstadoCobro, val mensaje: String) : SellResult
    data class Error(val mensaje: String) : SellResult
}

/**
 * "Vende la bici en 1,500 a Juan": crea el link (PAY-012, tipo=link), confirma, lo manda por WhatsApp y espera el pago.
 * Entry point: `SellItem(api, HttpChargeClient(PAY_BASE_URL), messenger, confirmer).run(usuario, SellParser.parse(texto)!!, ::onState)`.
 */
class SellItem(
    private val api: PaymentsApi,
    private val status: ChargeStatusSource,
    private val messenger: SellMessenger,
    private val confirmer: SellConfirmer,
    private val pollMs: Long = 2_000,
    private val maxPolls: Int = 900,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun run(usuario: String, intent: SellIntent, onState: (String) -> Unit = {}): SellResult {
        val buyer = intent.buyer ?: return SellResult.NeedBuyer("¿A quién le mando el link de pago?")
        val monto = ChargeMessages.monto(intent.monto)
        val cobro = try {
            api.charge(ChargeRequest(usuario, TipoCharge.LINK, intent.monto))
        } catch (e: Exception) {
            return SellResult.Error("No pude crear el link de $monto")
        }
        val url = cobro.url ?: return SellResult.Error("No pude crear el link de $monto")
        val texto = "Hola, te paso el link para pagar ${intent.item} ($monto pesos): $url"
        if (!confirmer.confirm("¿Le envío esto a $buyer?\n«$texto»")) return SellResult.Cancelado("No envié el link")
        if (!messenger.send(buyer, texto)) return SellResult.Error("No pude enviar el link a $buyer")
        onState("Le envié el link a $buyer")
        repeat(maxPolls) {
            sleep(pollMs)
            val actual = try { status.status(cobro.cobroId) } catch (e: Exception) { return@repeat }
            ChargeMessages.paraEstado(actual.estado, intent.monto)?.let { msg ->
                return if (actual.estado == EstadoCobro.PAGADO) SellResult.Pagado(intent.monto, msg)
                else SellResult.Terminado(actual.estado, msg)
            }
        }
        return SellResult.Terminado(EstadoCobro.VENCIDO, ChargeMessages.paraEstado(EstadoCobro.VENCIDO, intent.monto)!!)
    }
}
