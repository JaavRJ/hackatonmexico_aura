package com.aura.mvp.engine.simple

import androidx.annotation.DrawableRes
import com.aura.mvp.R
import com.aura.mvp.engine.simple.DefaultSimpleScreenValidator.Companion.normalize

/**
 * Catálogo fijo de íconos del modo Simple (demo «AURA Simple»): el modelo elige una clave y AURA dibuja
 * siempre el mismo ícono vectorial (trazo 2.2 en rejilla de 24, como el set web), así que el mismo
 * concepto se ve igual en todas las apps. Una clave que no está
 * en el catálogo se descarta (se usa el ícono genérico).
 */
object SimpleIcons {

    /** Clave → recurso vectorial `ic_simple_<clave>`. Las claves van sin acentos y en minúsculas. */
    val CATALOG: Map<String, Int> = linkedMapOf(
        // Pantallas / apps
        "banco" to R.drawable.ic_simple_banco,
        "mensajes" to R.drawable.ic_simple_mensajes,
        "salud" to R.drawable.ic_simple_salud,
        "gobierno" to R.drawable.ic_simple_gobierno,
        "compras" to R.drawable.ic_simple_compras,
        "telefono" to R.drawable.ic_simple_telefono,
        "reloj" to R.drawable.ic_simple_reloj,
        "calendario" to R.drawable.ic_simple_calendario,
        "correo" to R.drawable.ic_simple_correo,
        "mapa" to R.drawable.ic_simple_mapa,
        "camara" to R.drawable.ic_simple_camara,
        "internet" to R.drawable.ic_simple_internet,
        // Acciones
        "dinero" to R.drawable.ic_simple_dinero,
        "enviar" to R.drawable.ic_simple_enviar,
        "recibir" to R.drawable.ic_simple_recibir,
        "pagar" to R.drawable.ic_simple_pagar,
        "tarjeta" to R.drawable.ic_simple_tarjeta,
        "movimientos" to R.drawable.ic_simple_movimientos,
        "leer" to R.drawable.ic_simple_leer,
        "escribir" to R.drawable.ic_simple_escribir,
        "hablar" to R.drawable.ic_simple_hablar,
        "llamar" to R.drawable.ic_simple_llamar,
        "videollamada" to R.drawable.ic_simple_videollamada,
        "foto" to R.drawable.ic_simple_foto,
        "contacto" to R.drawable.ic_simple_contacto,
        "buscar" to R.drawable.ic_simple_buscar,
        "cita" to R.drawable.ic_simple_cita,
        "receta" to R.drawable.ic_simple_receta,
        "documento" to R.drawable.ic_simple_documento,
        "ubicacion" to R.drawable.ic_simple_ubicacion,
        "video" to R.drawable.ic_simple_video,
        "musica" to R.drawable.ic_simple_musica,
        "ajustes" to R.drawable.ic_simple_ajustes,
        "alarma" to R.drawable.ic_simple_alarma,
        "temporizador" to R.drawable.ic_simple_temporizador,
        "agregar" to R.drawable.ic_simple_agregar,
        "borrar" to R.drawable.ic_simple_borrar,
        "notificaciones" to R.drawable.ic_simple_notificaciones,
        "letra" to R.drawable.ic_simple_letra,
        "volumen" to R.drawable.ic_simple_volumen,
        "luz" to R.drawable.ic_simple_luz,
        "wifi" to R.drawable.ic_simple_wifi,
        "inicio" to R.drawable.ic_simple_inicio,
        "regresar" to R.drawable.ic_simple_regresar,
        "atencion" to R.drawable.ic_simple_atencion,
        "salir" to R.drawable.ic_simple_salir
    )

    @DrawableRes const val DEFAULT_OPTION: Int = R.drawable.ic_simple_default_option
    @DrawableRes const val DEFAULT_SCREEN: Int = R.drawable.ic_simple_default_screen

    /** Ícono de la tarjeta roja de ayuda (no lo elige el modelo). */
    @DrawableRes const val HELP: Int = R.drawable.ic_simple_help

    /** Aviso (antes un triángulo emoji). */
    @DrawableRes const val WARN: Int = R.drawable.ic_simple_warn

    /** La clave normalizada si está en el catálogo; si no, null. */
    fun normalizeKey(raw: String?): String? {
        val key = raw?.let { normalize(it) }?.takeIf { it.isNotEmpty() } ?: return null
        return key.takeIf { it in CATALOG }
    }

    @DrawableRes fun optionIcon(key: String?): Int = key?.let { CATALOG[it] } ?: DEFAULT_OPTION

    @DrawableRes fun screenIcon(key: String?): Int = key?.let { CATALOG[it] } ?: DEFAULT_SCREEN

    /** Las claves para el prompt («banco, mensajes, …»). */
    val KEYS_FOR_PROMPT: String get() = CATALOG.keys.joinToString(", ")
}
