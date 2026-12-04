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
 * - Toda opción necesita un nodo real: AURA solo ofrece lo que la pantalla de verdad permite.
 * - El nodo de una opción también debe estar habilitado, y dos opciones no pueden tocar el mismo nodo.
 * - Un dato con [SimpleDatum.nodeId] válido se busca en ESE nodo; sin nodo (o con uno que no existe), en
 *   cualquiera. El valor tiene que ser el texto completo del nodo o aparecer dentro con bordes (no letras
 *   ni dígitos pegados): «$4,820» vale en «Saldo: $4,820», pero «$4,8» no. Sin distinguir mayúsculas.
 * - Una opción que habla de dinero, pagos, compras, borrados o cerrar sesión (en su texto, su objetivo o
 *   su nodo) se marca [SimpleOption.sensitive] aunque el modelo no lo haya hecho.
 * Los contadores cuentan todo lo que se quitó (inválido, repetido o de más).
 */
class DefaultSimpleScreenValidator : SimpleScreenValidator {

    override fun validate(screen: SimpleScreen, state: ScreenState): SimpleValidation {
        val byId = state.nodes.associateBy { it.nodeId }

        val usedTexts = mutableSetOf<String>()
        val usedNodes = mutableSetOf<String>()
        val options = screen.options.mapNotNull { option ->
            val text = option.text.trim()
            if (text.isEmpty()) return@mapNotNull null
            val node = option.nodeId?.let { byId[it] } ?: return@mapNotNull null
            if (!node.isClickable || !node.isEnabled) return@mapNotNull null
            if (!usedTexts.add(normalize(text))) return@mapNotNull null
            if (!usedNodes.add(node.nodeId)) return@mapNotNull null
            val sensitive = option.sensitive || looksSensitive(text, option.goal, node)
            option.copy(
                text = text,
                goal = option.goal?.trim()?.takeIf { it.isNotEmpty() },
                sensitive = sensitive,
                icon = SimpleIcons.normalizeKey(option.icon)
            )
        }
        val keptOptions = options.take(SimpleScreen.MAX_OPTIONS)

        val keptData = realData(screen.data, state).take(SimpleScreen.MAX_DATA)

        val droppedOptions = screen.options.size - keptOptions.size
        val droppedData = screen.data.size - keptData.size
        if (keptOptions.size < SimpleScreen.MIN_OPTIONS) return SimpleValidation(null, droppedOptions, droppedData)
        val result = screen.copy(
            title = screen.title.trim(),
            data = keptData,
            options = keptOptions,
            guidedQuestion = screen.guidedQuestion?.trim()?.takeIf { it.isNotEmpty() },
            greeting = screen.greeting?.trim()?.takeIf { it.isNotEmpty() },
            icon = SimpleIcons.normalizeKey(screen.icon)
        )
        return SimpleValidation(result, droppedOptions, droppedData)
    }

    companion object {
        /**
         * Los datos cuyo valor aparece de verdad en [state] (en su nodo si lo trae y existe; si no, en
         * cualquiera), sin etiquetas repetidas. Lo usa también el lector del resultado.
         */
        /** Largo máximo del valor de un dato grande (en el emulador, el texto entero de una alarma ocupaba 4 renglones). */
        internal const val MAX_DATA_VALUE = 28

        internal fun realData(data: List<SimpleDatum>, state: ScreenState): List<SimpleDatum> {
            val byId = state.nodes.associateBy { it.nodeId }
            val usedLabels = mutableSetOf<String>()
            return data.mapNotNull { datum ->
                val label = datum.label.trim()
                val value = datum.value.trim()
                if (label.isEmpty() || value.isEmpty()) return@mapNotNull null
                // Un dato grande es una cifra, hora, fecha o nombre; el texto entero de un elemento no cabe.
                if (value.length > MAX_DATA_VALUE) return@mapNotNull null
                val anchored = datum.nodeId?.let { byId[it] }
                val found = if (anchored != null) containsValue(anchored, value) else state.nodes.any { containsValue(it, value) }
                if (!found) return@mapNotNull null
                if (!usedLabels.add(normalize(label))) return@mapNotNull null
                datum.copy(label = label, value = value, nodeId = anchored?.nodeId)
            }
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
