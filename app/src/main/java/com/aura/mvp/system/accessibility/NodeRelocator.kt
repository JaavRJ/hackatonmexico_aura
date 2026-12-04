package com.aura.mvp.system.accessibility

/**
 * Cuando un nodo de la lectura ya no está en su sitio (la app movió la pantalla: anuncio, feed), lo busca
 * otra vez entre los nodos de la pantalla viva por viewId + texto + descripción + clase. Solo devuelve un
 * nodo si hay exactamente uno que coincide; con dudas devuelve null (nunca se toca "uno parecido").
 */
object NodeRelocator {

    fun find(target: ScreenNode, live: List<ScreenNode>): ScreenNode? {
        val hasIdentity = !target.viewIdResourceName.isNullOrBlank() ||
            !target.text.isNullOrBlank() || !target.contentDescription.isNullOrBlank()
        if (!hasIdentity) return null
        return live.filter {
            it.isEnabled &&
                it.viewIdResourceName == target.viewIdResourceName &&
                it.text == target.text &&
                it.contentDescription == target.contentDescription &&
                it.className == target.className &&
                it.isEditable == target.isEditable
        }.singleOrNull()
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
