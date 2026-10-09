package com.aura.mvp.orchestration.agent

import com.aura.mvp.system.accessibility.ScreenState

/** Describes observed controls without guessing the goal or destination. */
internal object NavigationContext {
    fun describe(screen: ScreenState): String? {
        val contact = screen.nodes.firstOrNull {
            val id = it.viewIdResourceName.orEmpty()
            id.contains("conversation_contact_name") || id.contains("conversation_title")
        }
        if (contact != null) {
            return "Chat abierto con '${contact.text ?: contact.contentDescription ?: "desconocido"}'. " +
                "Verifica que sea el destinatario solicitado antes de escribir o enviar; " +
                "si no coincide, retrocede y busca el contacto correcto."
        }
        val editable = screen.nodes.filter { it.isEditable && it.isEnabled }
        if (editable.isNotEmpty()) {
            return "Campos editables: ${editable.joinToString { it.nodeId }}. " +
                "Identifica cuál corresponde a búsqueda, mensaje o formulario según sus etiquetas y la pantalla."
        }
        return null
    }
}
