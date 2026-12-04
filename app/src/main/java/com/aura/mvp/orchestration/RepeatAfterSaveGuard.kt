package com.aura.mvp.orchestration

import com.aura.mvp.system.accessibility.ScreenNode
import java.text.Normalizer

/**
 * Impide empezar otra vez lo que ya se guardó en esta tarea. En el emulador, tras «Add alarm» → hora → «OK»,
 * el modelo volvía a tocar «Add alarm» y «OK» y dejaba otra alarma con la hora por defecto (1:00).
 *
 * Al tocar con éxito un botón de guardar (OK, Guardar, Listo…), quedan cerrados los botones tocados antes en
 * la tarea y los de crear algo nuevo («Add alarm», «Añadir», «Nuevo», «+»): el primero pudo tocarse antes de
 * que el agente preguntara la hora, y la respuesta empieza una tarea nueva. Si el agente quiere volver a uno:
 * la primera vez se le avisa ([Verdict.WARN]); si insiste, la tarea ya está hecha ([Verdict.STOP]).
 *
 * Tampoco deja guardar justo después de abrir algo nuevo sin haber puesto ningún dato: eso guarda lo que la app
 * trae por defecto (la alarma a la 1:00 que nadie pidió). Primero se avisa ([Verdict.FILL_FIRST]); si insiste,
 * se pregunta a la persona ([Verdict.ASK]).
 */
internal class RepeatAfterSaveGuard {
    enum class Verdict { ALLOW, WARN, STOP, FILL_FIRST, ASK }

    private val sinceSave = mutableListOf<String>()
    private var closed = emptySet<String>()
    private var saved = false
    private var warned = false
    private var freshForm = false
    private var warnedEmpty = false

    fun check(target: ScreenNode?): Verdict {
        val key = key(target) ?: return Verdict.ALLOW
        if (freshForm && SAVE.matches(key)) {
            return if (warnedEmpty) Verdict.ASK else Verdict.FILL_FIRST.also { warnedEmpty = true }
        }
        if (key !in closed && !(saved && CREATE.containsMatchIn(key))) return Verdict.ALLOW
        return if (warned) Verdict.STOP else Verdict.WARN.also { warned = true }
    }

    /** Llamar solo cuando se escribió algo: el formulario ya tiene un dato. */
    fun onTyped() {
        freshForm = false
    }

    /** Llamar solo cuando el toque tuvo efecto. */
    fun onTapped(target: ScreenNode?) {
        val key = key(target)
        freshForm = key != null && !SAVE.matches(key) && CREATE.containsMatchIn(key)
        if (key == null) return
        if (SAVE.matches(key)) {
            closed = closed + sinceSave
            sinceSave.clear()
            saved = true
        } else {
            sinceSave += key
        }
    }

    fun label(target: ScreenNode?): String = (target?.text ?: target?.contentDescription).orEmpty().take(40)

    private fun key(target: ScreenNode?): String? {
        val raw = target?.text ?: target?.contentDescription ?: target?.viewIdResourceName?.substringAfter(":id/")
        if (raw?.trim() == "+") return "+"
        return raw?.let { Normalizer.normalize(it.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "") }
            ?.replace(Regex("[^\\p{L}\\p{N}]+"), " ")?.trim()?.takeIf { it.isNotEmpty() }
    }

    private companion object {
        val SAVE = Regex("ok|okay|aceptar|accept|guardar|save|listo|done|hecho|crear|create|set|confirmar|confirm|agregar|add")
        val CREATE = Regex("^\\+$|\\b(add|new|create|anadir|agregar|nuevo|nueva|crear)\\b")
    }
}
