package com.aura.mvp.engine.simple

import com.aura.mvp.engine.contracts.SimpleDatum
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleScreen
import com.aura.mvp.engine.contracts.SimpleScreenValidator
import com.aura.mvp.engine.contracts.SimpleValidation
import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import java.text.Normalizer

/**
 * T-41. Reglas del contrato ([SimpleScreenValidator]) y, además (solo más estrictas o más seguras):
 * - El nodo de una opción también debe estar habilitado, y dos opciones no pueden tocar el mismo nodo.
 * - Un dato con [SimpleDatum.nodeId] válido se busca en ESE nodo; sin nodo (o con uno que no existe), en
 *   cualquiera. El valor tiene que ser el texto completo del nodo o aparecer dentro con bordes (no letras
 *   ni dígitos pegados): «$4,820» vale en «Saldo: $4,820», pero «$4,8» no. Sin distinguir mayúsculas.
 * - Una opción que habla de dinero, pagos, compras, borrados o cerrar sesión (en su texto, su objetivo o
 *   su nodo) se marca [SimpleOption.sensitive] aunque el modelo no lo haya hecho.
 * - Una opción cuyo nodo es un botón de enviar o un campo editable pierde el nodo y va solo por objetivo (el modo
 *   Normal pregunta qué escribir); si no tiene objetivo, se descarta.
 * Los contadores cuentan todo lo que se quitó (inválido, repetido o de más).
 */
class DefaultSimpleScreenValidator : SimpleScreenValidator {

    override fun validate(screen: SimpleScreen, state: ScreenState): SimpleValidation {
        val byId = state.nodes.associateBy { it.nodeId }

        val usedTexts = mutableSetOf<String>()
        val usedNodes = mutableSetOf<String>()
        val options = screen.options.mapNotNull { option ->
            val text = option.text.trim()
            if (text.isEmpty() || !option.hasTarget) return@mapNotNull null
            val found = option.nodeId?.let { id -> byId[id] ?: return@mapNotNull null }
            // Enviar o escribir no se toca directo (con el campo vacío no sirve): va por objetivo al modo Normal,
            // que pregunta el texto. Sin objetivo no hay a dónde mandarla.
            // Un botón sensible («Enviar dinero») conserva el nodo: así pasa por la confirmación de Simple.
            val sensitiveOption = option.sensitive || looksSensitive(text, option.goal, found)
            val needsGoal = found != null && !sensitiveOption && needsTextFromPerson(found)
            if (needsGoal && option.goal.isNullOrBlank()) return@mapNotNull null
            val node = if (needsGoal) null else found
            if (node != null && (!node.isClickable || !node.isEnabled)) return@mapNotNull null
            if (!usedTexts.add(normalize(text))) return@mapNotNull null
            if (node != null && !usedNodes.add(node.nodeId)) return@mapNotNull null
            option.copy(text = text, nodeId = node?.nodeId, sensitive = sensitiveOption)
        }
        val keptOptions = options.take(SimpleScreen.MAX_OPTIONS)

        val usedData = mutableSetOf<String>()
        val data = screen.data.mapNotNull { datum ->
            val label = datum.label.trim()
            val value = stripLabelPrefix(label, datum.value.trim())
            if (label.isEmpty() || value.isEmpty()) return@mapNotNull null
            val anchored = datum.nodeId?.let { byId[it] }
            if (isJunkValue(label, value, anchored?.viewIdResourceName)) return@mapNotNull null
            val found = if (anchored != null) containsValue(anchored, value) else state.nodes.any { containsValue(it, value) }
            if (!found) return@mapNotNull null
            if (!usedData.add(normalize(label))) return@mapNotNull null
            datum.copy(label = label, value = value, nodeId = anchored?.nodeId)
        }
        val keptData = data.take(SimpleScreen.MAX_DATA)

        val droppedOptions = screen.options.size - keptOptions.size
        val droppedData = screen.data.size - keptData.size
        if (keptOptions.size < SimpleScreen.MIN_ACCEPTED_OPTIONS) return SimpleValidation(null, droppedOptions, droppedData)
        val result = screen.copy(
            title = screen.title.trim(),
            data = keptData,
            options = keptOptions,
            guidedQuestion = normalizeQuestion(screen.guidedQuestion)
        )
        return SimpleValidation(result, droppedOptions, droppedData)
    }

    companion object {
        private val ENGLISH_UI_PREFIX = Regex(
            "^(pinned message|last message|new message|unread messages?|" +
                "tap to|view all|see all|suggested for you|sponsored)\\s*(?::|-(?![\\s]*[\\d$]))?\\s+",
            RegexOption.IGNORE_CASE
        )
        private val MEMBERS_LABEL = Regex("\\b(integrantes|participantes|miembros|members|participants)\\b")
        private val MEMBERS_VIEW = Regex("member|participant|group|integrante|miembro")
        private val WEIRD_SYMBOL = Regex("[^\\p{L}\\p{N}\\s.'\\-,]")

        const val GENERAL_QUESTION = "¿Qué quieres hacer?"
        private const val MAX_QUESTION_CHARS = 70

        /** Quita del valor una etiqueta de la interfaz repetida al inicio (la del dato o una en inglés típica). */
        internal fun stripLabelPrefix(label: String, value: String): String {
            var v = value
            repeat(2) {
                val own = Regex("^" + Regex.escape(label) + "\\s*(?::|-(?![\\s]*[\\d$]))?\\s+", RegexOption.IGNORE_CASE).find(v)
                v = if (own != null) v.substring(own.range.last + 1).trim()
                else ENGLISH_UI_PREFIX.find(v)?.let { v.substring(it.range.last + 1).trim() } ?: v
            }
            return v
        }

        /**
         * Valores que no ayudan: sin letras ni cifras, mayormente símbolos (si no llevan cifras: «-$5» y «-5%»
         * valen) o listas de integrantes (solo si la etiqueta o el id del nodo lo sugieren, o son 4 o más
         * nombres cortos con símbolos raros; una dirección o una lista de compras no cuenta).
         */
        internal fun isJunkValue(label: String, value: String, viewId: String? = null): Boolean {
            val visible = value.filterNot { it.isWhitespace() }
            if (visible.isEmpty() || visible.none { it.isLetterOrDigit() }) return true
            val hasDigit = value.any { it.isDigit() }
            if (!hasDigit && visible.count { it.isLetterOrDigit() } * 2 < visible.length) return true
            val parts = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val shortParts = parts.all { it.length <= 25 }
            val membersHint = MEMBERS_LABEL.containsMatchIn(normalize(label)) ||
                (viewId?.substringAfter(":id/")?.lowercase()?.let { MEMBERS_VIEW.containsMatchIn(it) } ?: false)
            if (membersHint) return parts.size >= 3 && !hasDigit && shortParts
            return parts.size >= 4 && !hasDigit && shortParts && WEIRD_SYMBOL.containsMatchIn(value)
        }

        /**
         * «¿…?» con la última frase interrogativa (o la única frase); si sale rara (larga, con ids, signos
         * sueltos o sin letras) o no hay, la pregunta general [GENERAL_QUESTION].
         */
        internal fun normalizeQuestion(raw: String?): String {
            val sentences = raw?.trim().orEmpty().split(Regex("(?<=[?!.])\\s+")).filter { it.isNotBlank() }
            val chosen = sentences.lastOrNull { it.trimEnd().endsWith("?") } ?: sentences.singleOrNull()
            val core = chosen?.trim()?.trim('¿', '?', '¡', '!', '.', ' ')?.trim().orEmpty()
            val odd = core.length < 3 || core.length > MAX_QUESTION_CHARS || core.none { it.isLetter() } ||
                core.any { it in "¿?¡!\n" } || Regex("\\bn\\d+\\b").containsMatchIn(core)
            return if (odd) GENERAL_QUESTION else "¿$core?"
        }

        private val SEND_WORDS = Regex("\\b(enviar|envia|send|mandar|manda)\\b")
        private val SEND_ID_TOKENS = setOf("send", "enviar", "envia")
        private const val MAX_SEND_LABEL_WORDS = 3
        private const val MAX_SEND_LABEL_CHARS = 25

        /** Un botón de enviar o un campo editable: la persona tiene que escribir o dictar algo antes. */
        internal fun needsTextFromPerson(node: ScreenNode): Boolean {
            if (node.isEditable) return true
            // Solo etiquetas cortas (un botón), no filas de chat como «Ana, te manda saludos».
            val shortLabel = listOfNotNull(node.text, node.contentDescription).map(::normalize).any {
                it.length <= MAX_SEND_LABEL_CHARS && it.split(' ').size <= MAX_SEND_LABEL_WORDS && SEND_WORDS.containsMatchIn(it)
            }
            val idTokens = node.viewIdResourceName?.substringAfter(":id/")?.lowercase()?.split(Regex("[^a-z]+")).orEmpty()
            return shortLabel || idTokens.any { it in SEND_ID_TOKENS }
        }

        /** Palabras (sin acentos) que vuelven sensible una opción. Mismas familias que ActionSandbox. */
        // Formas verbales concretas: «página», «comprobante» o «borrador» no son sensibles.
        private val SENSITIVE = Regex(
            "\\b(pag(ar|o|os|a|as|ue|uen|ando|ado)|transfer\\w*|envi\\w* dinero|mand\\w* dinero|retir(ar|o|os|a|e)|" +
                "deposit(ar|o|os|a|e)|compr(ar|a|as|o|e|en|ando)|borr(ar|a|e|o|en)|elimin\\w*|desinstal\\w*|" +
                "cerrar (la )?sesion|salir de (la )?cuenta|pay|payment|buy|purchase|send money|delete|" +
                "remove account|log ?out|sign out)\\b"
        )

        internal fun looksSensitive(text: String, goal: String?, node: ScreenNode?): Boolean {
            val material = listOfNotNull(
                text, goal, node?.text, node?.contentDescription,
                node?.viewIdResourceName?.substringAfter(":id/")?.replace('_', ' ')
            ).joinToString(" ")
            return SENSITIVE.containsMatchIn(normalize(material))
        }

        /** Minúsculas, sin acentos y con espacios simples. */
        internal fun normalize(value: String): String =
            Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .replace(Regex("\\s+"), " ")
                .trim()

        /** [value] es el texto (o la descripción) completo de [node] o aparece dentro con bordes. */
        internal fun containsValue(node: ScreenNode, value: String): Boolean {
            val needle = value.replace(Regex("\\s+"), " ").trim().lowercase()
            if (needle.isEmpty()) return false
            return listOfNotNull(node.text, node.contentDescription).any { raw ->
                val hay = raw.replace(Regex("\\s+"), " ").trim().lowercase()
                hay == needle || containsBounded(hay, needle)
            }
        }

        /**
         * Bordes: ni letras ni dígitos pegados; tampoco un signo `-`/`+` delante (cambiaría el sentido de una
         * cantidad) ni un separador de número (`.`, `,`, `:`) pegado a otro dígito («$4» o «$4,820» dentro
         * de «$4,820.50» no valen).
         */
        private fun containsBounded(hay: String, needle: String): Boolean {
            var from = 0
            while (true) {
                val at = hay.indexOf(needle, from)
                if (at < 0) return false
                val end = at + needle.length
                val before = hay.getOrNull(at - 1)
                val after = hay.getOrNull(end)
                val badBefore = before != null && (before.isLetterOrDigit() || before in "-+" ||
                    (before in NUMBER_SEPARATORS && hay.getOrNull(at - 2)?.isDigit() == true))
                val badAfter = after != null && (after.isLetterOrDigit() ||
                    (after in NUMBER_SEPARATORS && hay.getOrNull(end + 1)?.isDigit() == true))
                if (!badBefore && !badAfter) return true
                from = at + 1
            }
        }

        private const val NUMBER_SEPARATORS = ".,:"
    }
}
