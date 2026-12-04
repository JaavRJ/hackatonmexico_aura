package com.aura.mvp.orchestration.agent

import com.aura.mvp.system.accessibility.ScreenNode
import timber.log.Timber

/**
 * Validates every action before execution — the security gate of AURA.
 *
 * Key rules (from spec Section 6.2):
 * 1. Reject any action not in the known primitives catalog
 * 2. Block actions on elements with sensitive text patterns (payment, deletion, logout)
 * 3. Require extra confirmation when vision fallback was used
 *
 * The sensitive patterns list is designed to be updated remotely (via [RemoteConfig])
 * without republishing the app.
 */
class ActionSandbox {

    /**
     * Result of validating an action.
     */
    sealed class ValidationResult {
        /** Action is safe to execute */
        data object Approved : ValidationResult()

        /** Action requires explicit user confirmation */
        data class RequiresConfirmation(val reason: String) : ValidationResult()

        /** Action is rejected entirely */
        data class Rejected(val reason: String) : ValidationResult()
    }

    /**
     * Default sensitive patterns. In production, these come from remote config.
     * Patterns are case-insensitive and matched against element text + contentDescription.
     */
    private val sensitivePatterns: List<SensitivePattern> = listOf(
        // Payments
        SensitivePattern("pagar", "payment"),
        SensitivePattern("comprar", "payment"),
        SensitivePattern("compra", "payment"),
        SensitivePattern("buy", "payment"),
        SensitivePattern("confirmar compra", "payment"),
        SensitivePattern("enviar dinero", "payment"),
        SensitivePattern("transferir", "payment"),
        SensitivePattern("pay", "payment"),
        SensitivePattern("purchase", "payment"),
        SensitivePattern("confirm order", "payment"),
        SensitivePattern("send money", "payment"),
        SensitivePattern("place order", "payment"),

        // Deletion
        SensitivePattern("eliminar cuenta", "deletion"),
        SensitivePattern("borrar", "deletion"),
        SensitivePattern("eliminar", "deletion"),
        SensitivePattern("desinstalar", "deletion"),
        SensitivePattern("uninstall", "deletion"),
        SensitivePattern("eliminar permanentemente", "deletion"),
        SensitivePattern("delete", "deletion"),
        SensitivePattern("remove account", "deletion"),

        // Session
        SensitivePattern("cerrar sesion", "logout"),
        SensitivePattern("cerrar sesión", "logout"),
        SensitivePattern("log out", "logout"),
        SensitivePattern("sign out", "logout"),
        SensitivePattern("salir", "logout"),

        // Permissions
        SensitivePattern("permitir acceso", "permission"),
        SensitivePattern("permitir", "permission"),
        SensitivePattern("compartir ubicacion", "permission"),
        SensitivePattern("compartir ubicación", "permission")
    )

    /**
     * Validates an action against the security rules.
     *
     * @param action The action to validate
     * @param targetNode The UI element the action targets (null for non-element actions)
     * @param usedVisionFallback Whether the vision fallback was active for this step
     * @return [ValidationResult] indicating whether the action can proceed
     */
    fun validate(
        action: AgentAction,
        targetNode: ScreenNode? = null,
        usedVisionFallback: Boolean = false
    ): ValidationResult {
        if (action is AgentAction.TapElement && !usedVisionFallback &&
            (action.x != null || action.y != null)) {
            return ValidationResult.Rejected("Selecciona un control verificable de la pantalla")
        }
        if (action is AgentAction.TapElement || action is AgentAction.TypeText) {
            if (targetNode == null && !usedVisionFallback) {
                return ValidationResult.Rejected("No se encontró el elemento solicitado")
            }
            if (targetNode?.isEnabled == false) {
                return ValidationResult.Rejected("El control está deshabilitado")
            }
            if (action is AgentAction.TypeText && targetNode?.isEditable != true) {
                return ValidationResult.Rejected("El elemento no admite escritura")
            }
        }
        // Rule 1: Only known action types are allowed (enforced by sealed class — always passes)

        // Rule 2: Check for sensitive content in the target element
        if (targetNode != null) {
            val sensitiveMatch = checkSensitiveContent(targetNode)
            if (sensitiveMatch != null) {
                Timber.w(
                    "ActionSandbox: BLOCKED — sensitive pattern '${sensitiveMatch.pattern}' " +
                    "found in element '${targetNode.text ?: targetNode.contentDescription}' " +
                    "(category: ${sensitiveMatch.category})"
                )
                return ValidationResult.RequiresConfirmation(
                    "Se detectó una acción sensible: ${sensitiveMatch.category}. " +
                    "¿Deseas continuar?"
                )
            }
        }

        // Rule 3: Extra caution when vision fallback was used
        if (usedVisionFallback && action is AgentAction.TapElement) {
            Timber.w("ActionSandbox: vision fallback active — requiring confirmation for tap")
            return ValidationResult.RequiresConfirmation(
                "Estoy navegando por imagen, no estoy 100% seguro del elemento. " +
                "¿Continúo?"
            )
        }

        return ValidationResult.Approved
    }

    // ── Private helpers ─────────────────────────────────────────────

    private fun checkSensitiveContent(node: ScreenNode): SensitivePattern? {
        val textToCheck = buildString {
            node.text?.let { append(it.lowercase()) }
            append(" ")
            node.contentDescription?.let { append(it.lowercase()) }
            append(" ")
            node.viewIdResourceName?.substringAfter(":id/")?.let {
                append(it.replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase().replace('_', ' '))
            }
        }

        return sensitivePatterns.firstOrNull { pattern ->
            textToCheck.contains(pattern.pattern.lowercase())
        }
    }

    private data class SensitivePattern(
        val pattern: String,
        val category: String
    )
}
