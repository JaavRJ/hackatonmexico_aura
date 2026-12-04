package com.aura.mvp.engine.fakes

import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.serialization.json.Json

/** Pantallas de prueba de la Fase 4 (banco, IMSS, WhatsApp; PLAN §9, criterio de la Fase 4). */

private val fixtureJson = Json { ignoreUnknownKeys = true }

/** Banco de 54 nodos del spike (`spike-gemma/.../fixtures/banco_pantalla.json`), con ruido, anuncio y un botón deshabilitado. */
fun bankFixtureState(): ScreenState {
    val text = checkNotNull(object {}.javaClass.getResource("/fixtures/banco_pantalla.json")) { "falta el fixture" }.readText()
    return fixtureJson.decodeFromString(ScreenState.serializer(), text)
}

/** Lo que un buen modelo devolvería para [bankFixtureState]. */
val BANK_FIXTURE_OUTPUT = """
    ```json
    {"titulo": "Banco Demo",
     "datos": [{"etiqueta": "Tu saldo", "valor": "$4,820.50", "nodo": "n7"}],
     "opciones": [
       {"texto": "Pagar un servicio", "objetivo": "pagar un servicio", "nodo": "n11", "sensible": true},
       {"texto": "Enviar dinero", "objetivo": "transferir dinero", "nodo": "n10", "sensible": true},
       {"texto": "Ver mis movimientos", "objetivo": "ver movimientos", "nodo": "n24", "sensible": false},
       {"texto": "Hablar con el banco", "objetivo": "chat con el banco", "nodo": "n47", "sensible": false}
     ],
     "pregunta_guiada": "¿Quieres pagar un servicio o enviar dinero?"}
    ```
""".trimIndent()

/** Pantalla de inicio de una app de citas tipo IMSS (paquete de prueba, no el real). */
fun sampleImssState() = ScreenState(
    activePackage = "mx.salud.demo",
    activeActivity = "InicioActivity",
    nodes = listOf(
        ScreenNode("n0", text = "Mi Salud Demo", className = "android.widget.TextView", viewIdResourceName = "mx.salud.demo:id/title"),
        ScreenNode("n1", text = "Próxima cita: 12 de diciembre, 10:30", className = "android.widget.TextView", viewIdResourceName = "mx.salud.demo:id/next_appointment"),
        ScreenNode("n2", text = "Unidad de Medicina Familiar 7", className = "android.widget.TextView", viewIdResourceName = "mx.salud.demo:id/clinic"),
        ScreenNode("n3", text = "Agendar cita", className = "android.widget.Button", isClickable = true, viewIdResourceName = "mx.salud.demo:id/btn_schedule"),
        ScreenNode("n4", text = "Cancelar cita", className = "android.widget.Button", isClickable = true, viewIdResourceName = "mx.salud.demo:id/btn_cancel"),
        ScreenNode("n5", text = "Mis recetas", className = "android.widget.Button", isClickable = true, viewIdResourceName = "mx.salud.demo:id/btn_prescriptions"),
        ScreenNode("n6", text = "Constancia de vigencia", className = "android.widget.Button", isClickable = true, viewIdResourceName = "mx.salud.demo:id/btn_certificate"),
        ScreenNode("n7", contentDescription = "Cerrar sesión", className = "android.widget.ImageButton", isClickable = true, viewIdResourceName = "mx.salud.demo:id/btn_logout"),
        ScreenNode("n8", text = "Aviso: actualiza tus datos", className = "android.widget.TextView")
    )
)

/** Chat abierto de WhatsApp (solo la estructura que importa). */
fun sampleWhatsAppChatState(contact: String = "Laura", last: String = "¿Ya llegaste?") = ScreenState(
    activePackage = "com.whatsapp",
    activeActivity = "com.whatsapp.Conversation",
    nodes = listOf(
        ScreenNode("n0", contentDescription = "Navegar hacia arriba", className = "android.widget.ImageButton", isClickable = true, viewIdResourceName = "com.whatsapp:id/back"),
        ScreenNode("n1", text = contact, className = "android.widget.TextView", isClickable = true, viewIdResourceName = "com.whatsapp:id/conversation_contact_name"),
        ScreenNode("n2", contentDescription = "Llamada de voz", className = "android.widget.ImageButton", isClickable = true, viewIdResourceName = "com.whatsapp:id/menuitem_voice_call"),
        ScreenNode("n3", contentDescription = "Videollamada", className = "android.widget.ImageButton", isClickable = true, viewIdResourceName = "com.whatsapp:id/menuitem_video_call"),
        ScreenNode("n4", text = last, className = "android.widget.TextView", viewIdResourceName = "com.whatsapp:id/message_text"),
        ScreenNode("n5", text = "Mensaje", className = "android.widget.EditText", isClickable = true, isEditable = true, viewIdResourceName = "com.whatsapp:id/entry"),
        ScreenNode("n6", contentDescription = "Adjuntar", className = "android.widget.ImageButton", isClickable = true, viewIdResourceName = "com.whatsapp:id/input_attach_button"),
        ScreenNode("n7", contentDescription = "Nota de voz", className = "android.widget.ImageButton", isClickable = true, viewIdResourceName = "com.whatsapp:id/voice_note_btn")
    )
)

/** Feed tipo Instagram con ~330 nodos (muchos repetidos, contenedores mudos y textos largos). */
fun feedFixtureState(): ScreenState {
    val text = checkNotNull(object {}.javaClass.getResource("/fixtures/feed_pantalla.json")) { "falta el fixture" }.readText()
    return fixtureJson.decodeFromString(ScreenState.serializer(), text)
}
