package com.aura.mvp.orchestration.agent

import com.aura.mvp.system.accessibility.ScreenState

/** Describes observed controls without guessing the goal or destination. */
internal object NavigationContext {
    /** Used only as visible context and to label the user's final confirmation. */
    fun observedContactName(screen: ScreenState): String? = screen.nodes.filter {
        it.viewIdResourceName?.substringAfter(":id/") in setOf(
            "conversation_contact_name", "conversation_title", "chat_title", "chat_name", "recipient_name", "conversation_name")
    }.mapNotNull { (it.text ?: it.contentDescription)?.trim()?.takeIf(String::isNotBlank) }.distinct().singleOrNull()

    fun describe(screen: ScreenState): String? {
        val contact = observedContactName(screen)
        if (contact != null) {
            return "Chat abierto; destinatario visible: '$contact'."
        }
        val editable = screen.nodes.filter { it.isEditable && it.isEnabled }
        if (editable.isNotEmpty()) {
            return "Campos editables: ${editable.joinToString { it.nodeId }}. " +
                "Identifica cuál corresponde a búsqueda, mensaje o formulario según sus etiquetas y la pantalla."
        }
        return null
    }
}
