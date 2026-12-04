package com.aura.mvp.orchestration

import java.text.Normalizer

/**
 * El agente solo escribe números que la persona dijo. En el emulador, ante «Añadir una alarma» sin hora, el
 * modelo escribió 7 y 30 por su cuenta y guardó una alarma que nadie pidió. Una hora, una cantidad o un
 * teléfono inventados no se pueden deshacer en silencio: si falta el dato, se pregunta.
 *
 * Se compara por valor («05» vale lo mismo que «5»). Si la petición trae números en palabras («a las siete y
 * media»), no se puede comparar con seguridad y se deja pasar. «uno/una» no cuentan: casi siempre son artículos.
 */
internal object TypedNumbers {
    private val DIGITS = Regex("\\d+")
    private val WORDS = Regex(
        "\\b(cero|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|once|doce|trece|catorce|quince|" +
            "dieciseis|diecisiete|dieciocho|diecinueve|veinte|veinti\\w+|treinta|cuarenta|cincuenta|sesenta|cien|ciento|mil|" +
            "media|cuarto|mediodia|medianoche|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|noon|midnight)\\b"
    )

    /** true si cada número de [typed] aparece en [goal]. */
    fun fromGoal(goal: String, typed: String): Boolean {
        val wanted = values(typed)
        if (wanted.isEmpty()) return true
        val normalized = Normalizer.normalize(goal.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        if (WORDS.containsMatchIn(normalized)) return true
        val given = values(goal)
        return wanted.all { it in given }
    }

    private fun values(text: String): Set<String> =
        DIGITS.findAll(text).map { it.value.trimStart('0').ifEmpty { "0" } }.toSet()
}
