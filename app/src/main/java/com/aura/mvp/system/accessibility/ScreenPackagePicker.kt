package com.aura.mvp.system.accessibility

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
