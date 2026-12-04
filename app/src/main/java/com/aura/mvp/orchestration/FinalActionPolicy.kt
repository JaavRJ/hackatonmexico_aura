package com.aura.mvp.orchestration

import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.system.accessibility.ScreenNode
import java.text.Normalizer

/** The decision is local: a model cannot waive a review by describing a tap as safe. */
internal object FinalActionPolicy {
    private fun normalize(value: String) = Normalizer.normalize(value.replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace('_', ' ')

    fun isCommit(action: AgentAction, target: ScreenNode?, previous: AgentAction?): Boolean {
        if (action !is AgentAction.TapElement || target == null) return false
        val label = normalize(listOfNotNull(target.text, target.contentDescription,
            target.viewIdResourceName?.substringAfter(":id/")).joinToString(" "))
        return Regex("\\b(enviar|send|publicar|publish|post|compartir|share|submit|comprar|compra|buy|pagar|pay|purchase|transferir|transfer|borrar|eliminar|delete|remove|llamar|call|reservar|book|suscribir|subscribe|instalar|install|desinstalar|uninstall|guardar|save|confirmar|confirm|aceptar|accept)\\b").containsMatchIn(label) ||
            (previous is AgentAction.TypeText && ((target.text.isNullOrBlank() && target.contentDescription.isNullOrBlank()) || Regex("\\b(confirmar|confirm|aceptar|accept|guardar|save|listo|done)\\b").containsMatchIn(label)))
    }

    fun requiresReview(action: AgentAction, target: ScreenNode?, previous: AgentAction?,
        turbo: Boolean, validation: com.aura.mvp.orchestration.agent.ActionSandbox.ValidationResult): Boolean =
        validation is com.aura.mvp.orchestration.agent.ActionSandbox.ValidationResult.RequiresConfirmation ||
            (!turbo && isCommit(action, target, previous))

    fun sameReviewScreen(before: com.aura.mvp.system.accessibility.ScreenState,
        after: com.aura.mvp.system.accessibility.ScreenState): Boolean =
        before.activePackage != null && before.activePackage == after.activePackage &&
            before.nodes.isNotEmpty() && before.nodes == after.nodes

    fun commitKey(action: AgentAction, target: ScreenNode?, screen: com.aura.mvp.system.accessibility.ScreenState): List<String> =
        listOf(screen.activePackage.orEmpty(), action::class.simpleName.orEmpty(),
            target?.viewIdResourceName ?: target?.contentDescription ?: target?.text ?: target?.treePath.toString()) +
            screen.nodes.filter {
                val id = it.viewIdResourceName.orEmpty()
                it.isEditable || id.contains("contact_name") || id.contains("conversation_title") || id.contains("recipient")
            }.map { it.text.orEmpty() }

    fun messagingGoal(goal: String, app: String): String {
        val normalized = normalize(goal)
        val messageRequest = Regex("\\b(mensaje|mensajes|escribele|dile|mandale|enviale|message|text)\\b").containsMatchIn(normalized)
        val explicitApp = Regex("\\b(whatsapp|whats|wasap|telegram|signal|messenger|sms|gmail|correo|instagram|facebook)\\b").containsMatchIn(normalized)
        return if (messageRequest && !explicitApp && app != "Preguntar siempre")
            "$goal\nUsa la aplicación de mensajería preferida: $app." else goal
    }

    fun needsMessagingChoice(goal: String): Boolean = messagingGoal(goal, "APP_ELEGIDA") != goal
}
