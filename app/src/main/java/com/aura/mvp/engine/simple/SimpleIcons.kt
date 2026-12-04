package com.aura.mvp.engine.simple

import com.aura.mvp.engine.simple.DefaultSimpleScreenValidator.Companion.normalize

/**
 * Catálogo fijo de íconos del modo Simple (demo «AURA Simple»): el modelo elige una clave y AURA dibuja
 * siempre el mismo emoji, así que el mismo concepto se ve igual en todas las apps. Una clave que no está
 * en el catálogo se descarta (se usa el ícono genérico).
 */
object SimpleIcons {

    /** Clave → emoji. Las claves van sin acentos y en minúsculas. */
    val CATALOG: Map<String, String> = linkedMapOf(
        // Pantallas / apps
        "banco" to "🏦",
        "mensajes" to "💬",
        "salud" to "🏥",
        "gobierno" to "🏛️",
        "compras" to "🛒",
        "telefono" to "📱",
        "reloj" to "🕐",
        "calendario" to "🗓️",
        "correo" to "✉️",
        "mapa" to "🗺️",
        "camara" to "📸",
        "internet" to "🌐",
        // Acciones
        "dinero" to "💰",
        "enviar" to "📤",
        "recibir" to "📥",
        "pagar" to "🧾",
        "tarjeta" to "💳",
        "movimientos" to "📄",
        "leer" to "📖",
        "escribir" to "✍️",
        "hablar" to "🎤",
        "llamar" to "📞",
        "videollamada" to "📹",
        "foto" to "📷",
        "contacto" to "👤",
        "buscar" to "🔍",
        "cita" to "📅",
        "receta" to "💊",
        "documento" to "📋",
        "ubicacion" to "📍",
        "video" to "▶️",
        "musica" to "🎵",
        "ajustes" to "⚙️",
        "alarma" to "⏰",
        "temporizador" to "⏳",
        "agregar" to "➕",
        "borrar" to "🗑️",
        "notificaciones" to "🔔",
        "letra" to "🔠",
        "volumen" to "🔊",
        "luz" to "💡",
        "wifi" to "📶",
        "inicio" to "🏠",
        "regresar" to "⬅️",
        "atencion" to "💁",
        "salir" to "🚪"
    )

    const val DEFAULT_OPTION = "👉"
    const val DEFAULT_SCREEN = "📱"

    /** Emoji de la tarjeta roja de ayuda (no lo elige el modelo). */
    const val HELP = "🆘"

    /** La clave normalizada si está en el catálogo; si no, null. */
    fun normalizeKey(raw: String?): String? {
        val key = raw?.let { normalize(it) }?.takeIf { it.isNotEmpty() } ?: return null
        return key.takeIf { it in CATALOG }
    }

    fun optionEmoji(key: String?): String = key?.let { CATALOG[it] } ?: DEFAULT_OPTION

    fun screenEmoji(key: String?): String = key?.let { CATALOG[it] } ?: DEFAULT_SCREEN

    /** Las claves para el prompt («banco, mensajes, …»). */
    val KEYS_FOR_PROMPT: String get() = CATALOG.keys.joinToString(", ")
}
