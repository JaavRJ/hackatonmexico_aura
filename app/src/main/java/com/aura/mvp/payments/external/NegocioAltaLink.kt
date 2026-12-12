package com.aura.mvp.payments.external

import android.content.Intent

/** PAY-038: un QR que AURA no conoce invita a dar de alta el negocio (AURA Negocio), no a reenviarlo. */
object NegocioAltaLink {
    const val RUTA = "/static/negocio/"

    /** Enlace de alta: `baseUrl` (BuildConfig.PAY_BASE_URL) + [RUTA], sin dobles barras. */
    fun enlace(baseUrl: String): String = baseUrl.trimEnd('/') + RUTA

    /** Selector del sistema con el texto y el enlace para compartir. */
    fun compartir(enlace: String): Intent {
        val envio = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "Da de alta tu negocio en AURA: $enlace")
        }
        return Intent.createChooser(envio, null)
    }
}
