package com.aura.mvp.modes.simple

import com.aura.mvp.orchestration.FinalActionPolicy
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState

/** Decisiones puras para saber si un toque hizo algo y si es seguro repetirlo. */
object TapRetryPolicy {

    /**
     * Huella fina de la pantalla: paquete, número de nodos y, por nodo, texto, descripción y estados
     * (marcado, seleccionado, foco). Más sensible que la firma de caché (que es estructural): un mensaje
     * nuevo en un chat o un interruptor que cambia sí la cambian.
     */
    fun fingerprint(state: ScreenState): Int {
        var h = (state.activePackage ?: "").hashCode()
        h = 31 * h + state.nodes.size
        for (n in state.nodes) {
            h = 31 * h + (n.text ?: "").hashCode()
            h = 31 * h + (n.contentDescription ?: "").hashCode()
            h = 31 * h + (if (n.isChecked) 1 else 0) + (if (n.isSelected) 2 else 0) + (if (n.isFocused) 4 else 0)
        }
        return h
    }

    /** Sin huella de alguno de los dos lados no se sabe: se supone que cambió (no se reintenta). */
    fun screenUnchanged(before: Int?, after: Int?): Boolean = before != null && after != null && before == after

    private val TOGGLE_CLASS = Regex("switch|checkbox|togglebutton|radiobutton|checkedtextview|compoundbutton", RegexOption.IGNORE_CASE)
    private val TOGGLE_LABEL = Regex(
        "\\b(like|gusta|follow|seguir|siguiendo|unfollow|fav|favorito|mute|silenciar|grabar|record|mic|microfono|voz|voice|reproducir|play|pausa|pause)",
        RegexOption.IGNORE_CASE
    )

    /** Un nodo que alterna un estado: repetir el toque lo desharía. */
    fun isToggleLike(node: ScreenNode): Boolean =
        node.isChecked || node.isCheckable || node.isSelected ||
            TOGGLE_CLASS.containsMatchIn(node.className.orEmpty()) ||
            TOGGLE_LABEL.containsMatchIn(listOfNotNull(node.text, node.contentDescription).joinToString(" "))

    /** Acción final (enviar, llamar, comprar...) o interruptor: un segundo toque podría ejecutarla dos veces. */
    fun isInnocuous(node: ScreenNode?): Boolean =
        node != null && !isToggleLike(node) && !FinalActionPolicy.isCommit(AgentAction.TapElement(node.nodeId), node, null)

    /**
     * ¿Se puede repetir con un toque real? Solo si la opción era inocua (no sensible ni confirmada), el nodo
     * también, y el primer intento no fue ya un gesto (un gesto pudo llegar y repetirlo duplicaría).
     */
    fun mayRetry(node: ScreenNode?, optionAllowsRetry: Boolean, firstWasGesture: Boolean): Boolean =
        optionAllowsRetry && !firstWasGesture && isInnocuous(node)
}
