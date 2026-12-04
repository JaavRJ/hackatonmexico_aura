package com.aura.mvp.engine.routines

import com.aura.mvp.engine.contracts.ScreenSignature
import com.aura.mvp.engine.contracts.ScreenSigner
import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import java.security.MessageDigest

/**
 * T-31 (parte de la firma; los selectores siguen pendientes en la Fase 3). Pura y determinista.
 *
 * La firma es el paquete + un hash de la actividad y del CONJUNTO de piezas de la pantalla:
 * - Cada nodo aporta `id de recurso | clase | marcas` (tocable, editable, desplazable). Nunca su texto
 *   si no es tocable: el saldo, la hora o el último mensaje no cambian la firma.
 * - Un nodo tocable SIN id de recurso aporta además su texto o descripción. Así dos pantallas hechas
 *   con Compose o web (todo `android.view.View` sin ids) se distinguen por sus botones. Si una app pone
 *   datos variables en botones sin id, la firma cambia y la caché simplemente no acierta (no es un error).
 * - Es un conjunto, no una lista: una lista de chats con 5 o con 7 filas da la misma firma.
 */
class StructuralScreenSigner : ScreenSigner {

    override fun signatureOf(state: ScreenState): ScreenSignature {
        val pieces = state.nodes.mapTo(sortedSetOf()) { pieceOf(it) }
        val material = buildString {
            append(state.activeActivity.orEmpty())
            pieces.forEach { append('\n').append(it) }
        }
        return ScreenSignature(state.activePackage.orEmpty(), sha256(material).take(HASH_CHARS))
    }

    private fun pieceOf(node: ScreenNode): String {
        val resource = node.viewIdResourceName?.substringAfter(":id/")?.trim().orEmpty()
        val className = node.className?.substringAfterLast('.').orEmpty()
        val marks = buildString {
            if (node.isClickable) append('t')
            if (node.isEditable) append('e')
            if (node.isScrollable) append('d')
        }
        val label = if (node.isClickable && resource.isEmpty()) {
            (node.contentDescription?.takeIf { it.isNotBlank() } ?: node.text).orEmpty().trim().lowercase()
        } else ""
        return "$resource|$className|$marks|$label"
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val HASH_CHARS = 32
    }
}
