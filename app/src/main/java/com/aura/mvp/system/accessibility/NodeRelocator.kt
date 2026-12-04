package com.aura.mvp.system.accessibility

/**
 * Cuando un nodo de la lectura ya no está en su sitio (la app movió la pantalla: anuncio, feed), lo busca
 * otra vez entre los nodos de la pantalla viva por viewId + texto + descripción + clase. Solo devuelve un
 * nodo si hay exactamente uno que coincide; con dudas devuelve null (nunca se toca "uno parecido").
 */
object NodeRelocator {

    /** Distancia máxima (px) entre los límites originales y los nuevos para fiarse sin mismo padre. */
    const val NEAR_PX = 200

    /**
     * [original]: la lectura de la que salió [target]. Solo se reubica si esos atributos eran únicos allí
     * (si no, ya eran ambiguos), el candidato vivo es único y además está anclado: mismo padre en el árbol
     * o límites cerca de los originales.
     */
    fun find(target: ScreenNode, live: List<ScreenNode>, original: List<ScreenNode>): ScreenNode? {
        val hasIdentity = !target.viewIdResourceName.isNullOrBlank() ||
            !target.text.isNullOrBlank() || !target.contentDescription.isNullOrBlank()
        if (!hasIdentity) return null
        if (original.count { sameAttributes(it, target) } != 1) return null
        val candidate = live.filter { it.isEnabled && sameAttributes(it, target) }.singleOrNull() ?: return null
        return candidate.takeIf { anchored(target, it) }
    }

    private fun sameAttributes(a: ScreenNode, b: ScreenNode) =
        a.viewIdResourceName == b.viewIdResourceName && a.text == b.text &&
            a.contentDescription == b.contentDescription && a.className == b.className &&
            a.isEditable == b.isEditable

    private fun anchored(target: ScreenNode, c: ScreenNode): Boolean {
        val sameParent = target.treePath.size == c.treePath.size && target.treePath.size > 1 &&
            target.treePath.dropLast(1) == c.treePath.dropLast(1)
        val near = target.bounds.size == 4 && c.bounds.size == 4 &&
            target.bounds.indices.all { kotlin.math.abs(target.bounds[it] - c.bounds[it]) <= NEAR_PX }
        return sameParent || near
    }
}

/** Qué paquete es «la app»: nunca el de AURA ni uno desconocido. */
object ScreenPackagePicker {

    /**
     * [activeRootPackage]: paquete de la ventana activa (si está entre las candidatas, [activeInCandidates]).
     * [candidatePackages]: paquetes de las ventanas candidatas, de la más relevante a la menos.
     */
    fun pick(activeRootPackage: String?, activeInCandidates: Boolean, candidatePackages: List<String?>, ownPackage: String): String? =
        activeRootPackage?.takeIf { activeInCandidates && it != ownPackage }
            ?: candidatePackages.firstOrNull { it != ownPackage }
}
