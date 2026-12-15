package com.aura.mvp.payments.voice

import com.aura.mvp.engine.contracts.ParsedIntent
import com.aura.mvp.engine.local.IntentPrompt
import com.aura.mvp.payments.agent.TiendaTask
import com.aura.mvp.payments.api.ChargeRequest
import com.aura.mvp.payments.api.Contacto
import com.aura.mvp.payments.api.TipoCharge
import com.aura.mvp.payments.sell.SellIntent
import com.aura.mvp.payments.sell.SellParser
import java.text.Normalizer

/** Extrae montos de la frase, sin modelo: "150", "1,500", "$45", "mil quinientos". */
object VoiceAmount {
    private val WORDS = setOf(
        "un", "uno", "una", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez", "once", "doce",
        "trece", "catorce", "quince", "veinte", "treinta", "cuarenta", "cincuenta", "sesenta", "setenta", "ochenta",
        "noventa", "cien", "ciento", "doscientos", "trescientos", "cuatrocientos", "quinientos", "seiscientos",
        "setecientos", "ochocientos", "novecientos", "mil", "y",
    )
    private val NUMERIC = Regex("""\$?\s*\d[\d.,]*""")
    private const val MAX = 1_000_000.0

    private fun norm(s: String) =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    /** Primer monto positivo de [text], o null. Ignora números largos (celulares). */
    fun extract(text: String): Double? {
        for (m in NUMERIC.findAll(text)) {
            val tok = m.value.trim().trimEnd('.', ',')
            if (tok.removePrefix("$").trim().filter { it.isDigit() }.length > 7) continue
            SellParser.amount(tok)?.takeIf { it > 0 && it < MAX }?.let { return it }
        }
        val tokens = norm(text).split(Regex("[^a-z0-9$]+")).filter { it.isNotEmpty() }
        var i = 0
        while (i < tokens.size) {
            if (tokens[i] !in WORDS || tokens[i] == "y") { i++; continue }
            var j = i
            while (j < tokens.size && tokens[j] in WORDS) j++
            val run = tokens.subList(i, j).dropLastWhile { it == "y" }
            // "una"/"un" suelto no es un monto ("una vez")
            if (run.any { it != "un" && it != "una" && it != "uno" && it != "y" }) {
                SellParser.amount(run.joinToString(" "))?.takeIf { it > 0 && it < MAX }?.let { return it }
            }
            i = j
        }
        return null
    }
}

/** Qué entendió AURA de una frase de pagos. Nada se envía todavía: cada acción pasa por confirmación. */
sealed interface PaymentsVoiceAction {
    /** "pagar": abre PayScreen (PAY-010); el monto lo trae el QR, no la voz. */
    data object OpenPay : PaymentsVoiceAction

    /** "mi respaldo es mi hija Laura": alta de PAY-006; falta el celular, la pide el handler. */
    data class InviteBackup(val nombre: String, val relacion: String?) : PaymentsVoiceAction

    /** "cóbrale 150 a Juan" (PAY-012). [contacto] null = cobro sin destinatario (QR). */
    data class Charge(val monto: Double, val contacto: String?) : PaymentsVoiceAction

    /** "vende la bici en 1,500" (PAY-015). */
    data class Sell(val intent: SellIntent) : PaymentsVoiceAction

    /** "pide mis tortillas a Don Pepe" (PAY-014). */
    data class Buy(val goal: String) : PaymentsVoiceAction

    /** Faltó un dato; AURA lo pregunta con [question]. */
    data class NeedInfo(val kind: String, val question: String) : PaymentsVoiceAction
}

object PaymentsVoiceParser {
    private fun norm(s: String) =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    private val RELATIONS = listOf(
        "hija", "hijo", "mama", "papa", "esposa", "esposo", "nieta", "nieto", "hermana", "hermano", "sobrina", "sobrino",
        "nuera", "yerno", "amiga", "amigo", "vecina", "vecino",
    )
    private val BACKUP_NAME = listOf(
        Regex("""^(?:mi\s+)?respaldo\s+(?:es|ser[aá]|va a ser)\s+(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""^(?:quiero\s+|puedes\s+|por favor\s+)?(?:agrega|anota|pon|registra)\w*\s+(?:a\s+)?(.+?)\s+(?:como|de)\s+(?:mi\s+)?respaldo$""", RegexOption.IGNORE_CASE),
        Regex("""^(?:quiero\s+)?que\s+(.+?)\s+(?:sea|va a ser|es)\s+mi\s+respaldo$""", RegexOption.IGNORE_CASE),
        Regex("""^(.+?)\s+(?:sea|va a ser|es)\s+mi\s+respaldo$""", RegexOption.IGNORE_CASE),
    )
    private const val LEAD = """(?:(?:por favor|quiero|quisiera|necesito|voy a|puedes|me ayudas a)\s+)*"""
    private val CHARGE_CMD = Regex("""^${LEAD}(c[oó]br(?:ale|ame|arle|arme)|c[oó]bra|cobrar)\b(.*)$""", RegexOption.IGNORE_CASE)
    private val SELL_CMD = Regex("""^${LEAD}(?:vende|vender|vendo)\b(.*)$""", RegexOption.IGNORE_CASE)
    private val SELL_PLATFORM = Regex(
        """\b(facebook|marketplace|mercado libre|mercadolibre|olx|amazon|ebay|instagram|tiktok|whatsapp|internet|linea|segunda mano)\b""",
    )
    private val BUY_CMD = Regex("""^${LEAD}(?:pide|pideme|compra|comprar|ordena)\b(.*)$""", RegexOption.IGNORE_CASE)
    private val BUY_SHOP = Regex("""\b(tortillas?|don pepe)\b""")
    private val PAY_CMD = Regex(
        """^(?:por favor )?(?:(?:quiero|quisiera|necesito|voy a) )?(?:pagar|paga)(?: (?:con (?:qr|codigo qr|mi respaldo|el qr)|esto|aqui|ahora|ahorita))?(?: por favor)?$|^escanea(?: el)?(?: qr)? para pagar$""",
    )
    private val CHARGE_TARGET = Regex(
        """(?:^|\s)a\s+((?![\d$])\p{L}[\p{L}\s]*?)(?=\s+[\d$]|\s+por\b|\s+de\b|\s+pesos\b|$)""", RegexOption.IGNORE_CASE,
    )

    /** Texto sin [PaymentsVoiceAction] si la frase no es de pagos. Determinista: ningún monto sale del modelo. */
    fun parse(utterance: String): PaymentsVoiceAction? {
        val text = utterance.trim().trimEnd('.', '!', '?')
        if (text.isEmpty()) return null
        val n = norm(text)
        // Todo disparador va al inicio de la frase: "haz un respaldo de mis fotos" o "paga mi recibo" son del motor.
        if (SELL_CMD.matches(n)) {
            if (SELL_PLATFORM.containsMatchIn(n)) return null
            SellParser.parse(text)?.let { return PaymentsVoiceAction.Sell(it) }
            return PaymentsVoiceAction.NeedInfo("vender", "¿Qué vendes y en cuánto?")
        }
        if (BACKUP_NAME.any { it.containsMatchIn(n) }) return parseBackup(text)
        CHARGE_CMD.find(n)?.let { m ->
            // "cóbrale a Juan" pregunta el monto; "cobra la tarea" (sin cliente ni monto) no es de pagos.
            val clitic = m.groupValues[1].let { it.endsWith("le") || it.endsWith("me") || it.endsWith("rle") || it.endsWith("rme") }
            val rest = m.groupValues[2]
            if (VoiceAmount.extract(text) != null || clitic || rest.isBlank() || rest.startsWith(" a ")) return parseCharge(text)
            return null
        }
        BUY_CMD.find(n)?.let { m ->
            if (BUY_SHOP.containsMatchIn(m.groupValues[1])) return PaymentsVoiceAction.Buy(TiendaTask.goal())
            return null
        }
        if (PAY_CMD.matches(n)) return PaymentsVoiceAction.OpenPay
        return null
    }

    private fun parseBackup(text: String): PaymentsVoiceAction {
        val raw = BACKUP_NAME.firstNotNullOfOrNull { it.find(text)?.groupValues?.get(1) }?.trim()
            ?: return PaymentsVoiceAction.NeedInfo("respaldo", "¿Quién es tu respaldo?")
        var rest = raw.replace(Regex("^(?:a\\s+)?(?:mi|mis|tu)\\s+", RegexOption.IGNORE_CASE), "").trim()
        var relation: String? = null
        val first = rest.substringBefore(' ')
        if (norm(first) in RELATIONS) {
            relation = first.lowercase()
            rest = rest.substringAfter(' ', "").trim()
        }
        val name = rest.ifEmpty { relation?.let { "mi $it" } } ?: return PaymentsVoiceAction.NeedInfo("respaldo", "¿Quién es tu respaldo?")
        return PaymentsVoiceAction.InviteBackup(name.replaceFirstChar { it.uppercase() }, relation)
    }

    private fun parseCharge(text: String): PaymentsVoiceAction {
        val monto = VoiceAmount.extract(text)
            ?: return PaymentsVoiceAction.NeedInfo("cobrar", "¿Cuánto quieres cobrar?")
        val who = CHARGE_TARGET.find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        return PaymentsVoiceAction.Charge(monto, who)
    }

    /** Reconcilia la lectura del modelo con la determinista: el modelo solo aporta la intención y nombres. */
    fun fromHint(utterance: String, hint: ParsedIntent): PaymentsVoiceAction? {
        val kind = hint.params[IntentPrompt.PAYMENT_PARAM] ?: return null
        val who = hint.params["contacto"]
        return when (kind) {
            "pagar" -> PaymentsVoiceAction.OpenPay
            "respaldo" -> who?.let { PaymentsVoiceAction.InviteBackup(it, null) }
                ?: PaymentsVoiceAction.NeedInfo("respaldo", "¿Quién es tu respaldo?")
            "cobrar" -> VoiceAmount.extract(utterance)?.let { PaymentsVoiceAction.Charge(it, who) }
                ?: PaymentsVoiceAction.NeedInfo("cobrar", "¿Cuánto quieres cobrar?")
            "comprar" -> PaymentsVoiceAction.Buy(TiendaTask.goal()).takeIf { TiendaTask.matches(utterance) }
            "vender" -> SellParser.parse(utterance)?.let { PaymentsVoiceAction.Sell(it) }
                ?: PaymentsVoiceAction.NeedInfo("vender", "¿Qué vendes y en cuánto?")
            else -> null
        }
    }
}

/**
 * Lo que hace la UI con cada acción. Cada método debe confirmar con el usuario (monto, destinatario) antes de
 * enviar nada; el router nunca envía ni cobra por sí mismo.
 */
interface PaymentsVoiceHandler {
    fun openPay()
    /** Pide el celular de [nombre], confirma y llama a `PaymentsApi.inviteRespaldo` (PAY-006). */
    fun inviteBackup(nombre: String, relacion: String?)
    /** Confirma "¿Cobro $monto a $contacto?" y abre `ChargeScreen(request, ...)` solo si el usuario acepta. */
    fun confirmCharge(proposal: ChargeProposal)
    /** `SellItem.run(...)` (pide la confirmación final del link por su cuenta). */
    fun sell(intent: SellIntent)
    /** Corre [goal] con el motor (TiendaTask, PAY-014). */
    fun buy(goal: String)
    /** Frase de compra completa (PAY-043). Sin pedido en el servidor es [buy] con [goal]. */
    fun order(utterance: String, goal: String) = buy(goal)
    fun ask(question: String)
}

/** Cobro propuesto por voz, pendiente de confirmar. [toRequest] solo se usa tras el "sí" del usuario. */
data class ChargeProposal(val monto: Double, val contacto: String?) {
    fun question(): String {
        val m = if (monto % 1.0 == 0.0) monto.toLong().toString() else "%.2f".format(monto)
        return if (contacto != null) "¿Cobro $m pesos a $contacto?" else "¿Cobro $m pesos?"
    }

    /** Sin celular se genera cobro por QR; con [celular] confirmado, push directo. */
    fun toRequest(usuario: String, celular: String? = null): ChargeRequest =
        if (contacto != null && celular != null) {
            ChargeRequest(usuario, TipoCharge.PUSH, monto, Contacto(contacto, celular))
        } else ChargeRequest(usuario, TipoCharge.QR, monto)
}

class PaymentsVoiceRouter(private val handler: PaymentsVoiceHandler) {
    /**
     * Enruta una frase. [hint] es la lectura del modelo local (`ParsedIntent` con `params["pago"]`), opcional.
     * @return true si era de pagos y se despachó.
     */
    fun route(utterance: String, hint: ParsedIntent? = null): Boolean {
        val action = PaymentsVoiceParser.parse(utterance)
            ?: hint?.let { PaymentsVoiceParser.fromHint(utterance, it) }
            ?: return false
        when (action) {
            PaymentsVoiceAction.OpenPay -> handler.openPay()
            is PaymentsVoiceAction.InviteBackup -> handler.inviteBackup(action.nombre, action.relacion)
            is PaymentsVoiceAction.Charge -> handler.confirmCharge(ChargeProposal(action.monto, action.contacto))
            is PaymentsVoiceAction.Sell -> handler.sell(action.intent)
            is PaymentsVoiceAction.Buy -> handler.order(utterance, action.goal)
            is PaymentsVoiceAction.NeedInfo -> handler.ask(action.question)
        }
        return true
    }
}
