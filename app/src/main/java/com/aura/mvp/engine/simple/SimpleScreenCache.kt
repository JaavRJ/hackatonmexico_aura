package com.aura.mvp.engine.simple

import com.aura.mvp.engine.contracts.ScreenSignature
import com.aura.mvp.engine.contracts.SimpleScreen
import com.aura.mvp.engine.contracts.SimpleScreenCache
import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState

/**
 * T-43. Caché en memoria (nunca en disco: guarda saldos y nombres), con las últimas [maxEntries] pantallas.
 *
 * - [put] guarda, además de la pantalla, cómo reconocer el nodo de cada opción y de cada dato ([NodeAnchor]).
 * - [get] los vuelve a ubicar en la pantalla actual. Si alguna opción ya no se encuentra (o hay dos
 *   candidatos), es un fallo de caché: mejor volver a preguntar al modelo que tocar otro botón.
 *   Un dato cuyo valor era el texto completo de su nodo toma el texto de ahora (el saldo nuevo).
 * - Caduca a las [ttlMs] o cuando cambia la versión de la app ([appVersion], p. ej. tras actualizarse).
 * Segura desde cualquier hilo.
 */
class LruSimpleScreenCache(
    private val appVersion: (packageName: String) -> String?,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxEntries: Int = MAX_ENTRIES,
    private val ttlMs: Long = TTL_MS
) : SimpleScreenCache {

    private class Entry(
        val screen: SimpleScreen,
        val anchors: Map<String, NodeAnchor>,
        /** Por índice de dato: su valor era el texto completo del nodo. */
        val fullTextData: List<Boolean>,
        val version: String?,
        val savedAt: Long
    )

    private val entries = object : LinkedHashMap<ScreenSignature, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ScreenSignature, Entry>?) = size > maxEntries
    }

    @Synchronized
    override fun get(signature: ScreenSignature, state: ScreenState): SimpleScreen? {
        val entry = entries[signature] ?: return null
        if (clock() - entry.savedAt > ttlMs) {
            entries.remove(signature)
            return null
        }
        if (versionOf(signature.packageName) != entry.version) {
            invalidate(signature.packageName)
            return null
        }
        val options = entry.screen.options.map { option ->
            val oldId = option.nodeId ?: return@map option
            val node = entry.anchors[oldId]?.resolve(state) ?: return null
            option.copy(nodeId = node.nodeId)
        }
        val data = entry.screen.data.mapIndexed { i, datum ->
            val node = datum.nodeId?.let { entry.anchors[it]?.resolve(state) } ?: return@mapIndexed datum.copy(nodeId = null)
            val current = node.fullText()
            if (entry.fullTextData[i] && current != null) datum.copy(value = current, nodeId = node.nodeId)
            else datum.copy(nodeId = node.nodeId)
        }
        return entry.screen.copy(options = options, data = data)
    }

    @Synchronized
    override fun put(signature: ScreenSignature, screen: SimpleScreen, state: ScreenState) {
        val byId = state.nodes.associateBy { it.nodeId }
        val anchors = mutableMapOf<String, NodeAnchor>()
        for (option in screen.options) {
            val id = option.nodeId ?: continue
            val node = byId[id] ?: return // no salió de esta pantalla: no se guarda
            anchors[id] = NodeAnchor.of(node)
        }
        val fullText = screen.data.map { datum ->
            val node = datum.nodeId?.let { byId[it] } ?: return@map false
            anchors[node.nodeId] = NodeAnchor.of(node)
            node.fullText()?.equals(datum.value.trim(), ignoreCase = true) == true
        }
        entries[signature] = Entry(screen, anchors, fullText, versionOf(signature.packageName), clock())
    }

    @Synchronized
    override fun invalidate(packageName: String) {
        entries.keys.removeAll { it.packageName == packageName }
    }

    @Synchronized
    fun size(): Int = entries.size

    private fun versionOf(packageName: String): String? = runCatching { appVersion(packageName) }.getOrNull()

    companion object {
        const val MAX_ENTRIES = 32
        const val TTL_MS = 24L * 60 * 60 * 1000
    }
}

private fun ScreenNode.fullText(): String? =
    (text?.takeIf { it.isNotBlank() } ?: contentDescription?.takeIf { it.isNotBlank() })?.trim()

/**
 * Cómo volver a encontrar un nodo en otra lectura de la misma pantalla, sin adivinar:
 * 1. Con id de recurso: los nodos con ese id y esa clase; si hay varios, el único con el mismo texto y descripción.
 * 2. Sin id: el único nodo con la misma clase, texto y descripción (y al menos uno de los dos).
 * Si no queda exactamente uno, null.
 */
internal data class NodeAnchor(
    val resourceId: String?,
    val className: String?,
    val text: String?,
    val contentDescription: String?
) {
    fun resolve(state: ScreenState): ScreenNode? {
        if (resourceId != null) {
            val sameId = state.nodes.filter { it.viewIdResourceName == resourceId && it.className == className }
            if (sameId.size == 1) return sameId.single()
            return sameId.singleOrNull { it.text == text && it.contentDescription == contentDescription }
        }
        if (text.isNullOrBlank() && contentDescription.isNullOrBlank()) return null
        return state.nodes.singleOrNull {
            it.viewIdResourceName.isNullOrBlank() && it.className == className &&
                it.text == text && it.contentDescription == contentDescription
        }
    }

    companion object {
        fun of(node: ScreenNode) = NodeAnchor(
            node.viewIdResourceName?.takeIf { it.isNotBlank() }, node.className, node.text, node.contentDescription
        )
    }
}
