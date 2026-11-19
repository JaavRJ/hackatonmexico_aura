package com.aura.mvp.orchestration

import com.aura.mvp.orchestration.agent.NavigationContext
import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState

/** Ask about the observed action; keep the draft visible in the application underneath. */
internal object ConfirmationQuestion {
    fun describe(target: ScreenNode?, screen: ScreenState): String {
        val label = listOfNotNull(target?.text, target?.contentDescription,
            target?.viewIdResourceName?.substringAfter(":id/")).joinToString(" ").lowercase()
        val recipient = NavigationContext.observedContactName(screen)
        val app = screen.nodes.firstOrNull {
            val id = it.viewIdResourceName.orEmpty()
            id.contains("app_name") || id.contains("app_title")
        }?.text?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            label.contains("desinstal") || label.contains("uninstall") ->
                if (app != null) "¿Quieres desinstalar «$app»?" else "¿Quieres desinstalar esta aplicación?"
            label.contains("instal") || label.contains("install") ->
                if (app != null) "¿Quieres instalar «$app»?" else "¿Quieres instalar esta aplicación?"
            label.contains("enviar") || label.contains("send") ->
                if (recipient != null) "¿Quieres enviar este mensaje a «$recipient»?" else "¿Quieres enviarlo al destinatario que aparece en pantalla?"
            label.contains("llamar") || label.contains("call") ->
                if (recipient != null) "¿Quieres llamar a «$recipient»?" else "¿Quieres llamar a la persona que aparece en pantalla?"
            label.contains("elimin") || label.contains("borrar") || label.contains("delete") -> "¿Quieres eliminar el elemento seleccionado?"
            label.contains("pagar") || label.contains("pay") || label.contains("compra") || label.contains("buy") || label.contains("purchase") -> "¿Quieres confirmar esta compra o pago? Revisa el importe en la aplicación."
            label.contains("public") || label.contains("post") -> "¿Quieres publicar este contenido?"
            label.contains("compart") || label.contains("share") -> "¿Quieres compartir este contenido?"
            label.contains("guardar") || label.contains("save") -> "¿Quieres guardar estos cambios?"
            else -> "¿Quieres confirmar esta acción en la aplicación?"
        }
    }
}
