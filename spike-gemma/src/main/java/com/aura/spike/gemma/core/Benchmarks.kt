package com.aura.spike.gemma.core

/** Un caso concreto de un benchmark: instruccion de sistema, mensaje de usuario y validador. */
data class CasoBenchmark(
    val benchmark: String,
    val nombre: String,
    val sistema: String,
    val usuario: String,
    val validar: (String) -> Validacion
)

/**
 * Prompts y casos de los tres benchmarks. Todo texto para el modelo esta en espanol, como en la app.
 * Son prompts de partida del spike; en la Fase 2 se ajustan con los resultados medidos.
 */
object Benchmarks {

    const val CLASIFICAR_INTENCION = "clasificar_intencion"
    const val RESPUESTAS_SUGERIDAS = "respuestas_sugeridas"
    const val SIMPLIFICAR_PANTALLA = "simplificar_pantalla"

    /** Repeticiones por caso (N del spike). */
    const val N_POR_CASO = 5

    val NOMBRES = listOf(CLASIFICAR_INTENCION, RESPUESTAS_SUGERIDAS, SIMPLIFICAR_PANTALLA)

    // ── Prompts ─────────────────────────────────────────────────────────────

    /** Mismo texto que `IntentPrompt.SYSTEM` de :app (el spike no depende de :app). */
    val SISTEMA_INTENCION = """
        Eres el clasificador de intenciones de AURA, un asistente de voz para personas mayores.
        Recibes una frase y respondes SOLO con un objeto JSON, sin texto extra ni markdown:
        {"intencion":"...","app":"...","parametros":{...}}
        "intencion": abrir_app, enviar_mensaje, buscar u otro.
        "app": nombre de la app (WhatsApp, YouTube...) o null.
        "parametros": enviar_mensaje {"contacto","mensaje"}; buscar {"consulta"}; los demas {}.
        Ejemplos:
        "abre WhatsApp" -> {"intencion":"abrir_app","app":"WhatsApp","parametros":{}}
        "mándale a Laura que ya llegué" -> {"intencion":"enviar_mensaje","app":"WhatsApp","parametros":{"contacto":"Laura","mensaje":"ya llegué"}}
        "dile a mi hijo que lo quiero" -> {"intencion":"enviar_mensaje","app":"WhatsApp","parametros":{"contacto":"mi hijo","mensaje":"lo quiero"}}
        "ábreme lo de los videos" -> {"intencion":"abrir_app","app":"YouTube","parametros":{}}
        "quiero ver mis fotos" -> {"intencion":"abrir_app","app":"Fotos","parametros":{}}
        "pon la cámara" -> {"intencion":"abrir_app","app":"Cámara","parametros":{}}
        "busca recetas de mole" -> {"intencion":"buscar","app":null,"parametros":{"consulta":"recetas de mole"}}
        "qué hora es" -> {"intencion":"otro","app":null,"parametros":{}}
    """.trimIndent()

    val SISTEMA_RESPUESTAS = """
        Eres AURA, un asistente que ayuda a una persona mayor a contestar mensajes de su familia.
        Recibes un chat y propones EXACTAMENTE 3 respuestas distintas para el ultimo mensaje entrante.
        Cada respuesta es corta (maximo 12 palabras), calida, en primera persona y en espanol cotidiano.
        Responde SOLO con un objeto JSON, sin texto extra ni markdown: {"respuestas": ["...", "...", "..."]}
    """.trimIndent()

    val CHAT_EJEMPLO = """
        CHAT CON: Laura (hija)
        Laura: Buenos dias mama, ya llegue a la oficina.
        Tu: Que bueno hija, avisame cuando salgas.
        Laura: Claro. Oye, ayer te senti cansada.
        Laura: ¿Como sigues hoy? (ULTIMO MENSAJE ENTRANTE)
    """.trimIndent()

    val SISTEMA_SIMPLIFICAR = """
        Eres AURA. Recibes la lista de elementos de la pantalla de una app y debes presentar una pantalla
        simple para una persona mayor. Llama a present_simple_screen respondiendo SOLO con un objeto JSON,
        sin texto extra ni markdown, con esta forma exacta:
        {"titulo": "...",
         "datos": [{"etiqueta": "...", "valor": "...", "nodo": "nX"}],
         "opciones": [{"texto": "...", "objetivo": "...", "nodo": "nX", "sensible": false}],
         "pregunta_guiada": "..."}
        Reglas:
        - "datos": 1 a 3 datos clave. Cada "valor" debe copiarse EXACTO del texto del elemento indicado en "nodo" (obligatorio); no inventes cifras.
        - "opciones": de 3 a 5, en lenguaje cotidiano, cada una con el "nodo" real de un elemento [tocable].
        - "sensible": true si mover dinero, pagar, retirar, borrar o cerrar sesion; false en otro caso.
        - "objetivo": lo que la persona quiere lograr, en pocas palabras.
        - "pregunta_guiada": una pregunta corta para ofrecer las opciones por voz.
    """.trimIndent()

    // ── Casos ───────────────────────────────────────────────────────────────

    private val CASOS_INTENCION = listOf(
        "abre WhatsApp" to Contratos.IntencionEsperada("abrir_app", "WhatsApp"),
        "mándale a Laura que ya llegué" to Contratos.IntencionEsperada("enviar_mensaje", "WhatsApp"),
        "busca videos de cocina" to Contratos.IntencionEsperada("buscar", null),
        "dile a mi hijo que lo quiero" to Contratos.IntencionEsperada("enviar_mensaje", "WhatsApp"),
        "escríbele a Pedro que voy tarde" to Contratos.IntencionEsperada("enviar_mensaje", "WhatsApp"),
        "mándale un mensaje a mi hermana que ya comí" to Contratos.IntencionEsperada("enviar_mensaje", "WhatsApp"),
        "quiero ver tutoriales de jardinería" to Contratos.IntencionEsperada("abrir_app", "YouTube"),
        "ábreme YouTube" to Contratos.IntencionEsperada("abrir_app", "YouTube"),
        "quiero ver mis fotos" to Contratos.IntencionEsperada("abrir_app", null),
        "quiero ver el mapa" to Contratos.IntencionEsperada("abrir_app", null),
        "quiero sacar una foto" to Contratos.IntencionEsperada("abrir_app", null),
        "averigua cuánto mide la Torre Eiffel" to Contratos.IntencionEsperada("buscar", null),
        "busca el clima de mañana" to Contratos.IntencionEsperada("buscar", null),
        "qué día es hoy" to Contratos.IntencionEsperada("otro", null),
        "cuéntame un chiste" to Contratos.IntencionEsperada("otro", null)
    )

    fun casosIntencion(): List<CasoBenchmark> = CASOS_INTENCION.map { (frase, esperado) ->
        CasoBenchmark(
            benchmark = CLASIFICAR_INTENCION,
            nombre = frase,
            sistema = SISTEMA_INTENCION,
            usuario = "Frase del usuario: \"$frase\"",
            validar = { Contratos.validarIntencion(it, esperado) }
        )
    }

    fun casoRespuestas(): CasoBenchmark = CasoBenchmark(
        benchmark = RESPUESTAS_SUGERIDAS,
        nombre = "chat_con_hija",
        sistema = SISTEMA_RESPUESTAS,
        usuario = CHAT_EJEMPLO,
        validar = { Contratos.validarRespuestas(it) }
    )

    fun casoSimplificar(pantalla: Pantalla): CasoBenchmark = CasoBenchmark(
        benchmark = SIMPLIFICAR_PANTALLA,
        nombre = "banco_${pantalla.nodos.size}_nodos",
        sistema = SISTEMA_SIMPLIFICAR,
        usuario = PantallaFixture.aTextoCompacto(pantalla) + "\nPresenta la pantalla simple.",
        validar = { Contratos.validarPantallaSimple(it, pantalla) }
    )

    /** Casos de un benchmark por nombre; `pantalla` solo se usa en `simplificar_pantalla`. */
    fun casos(benchmark: String, pantalla: Pantalla): List<CasoBenchmark> = when (benchmark) {
        CLASIFICAR_INTENCION -> casosIntencion()
        RESPUESTAS_SUGERIDAS -> listOf(casoRespuestas())
        SIMPLIFICAR_PANTALLA -> listOf(casoSimplificar(pantalla))
        else -> error("benchmark desconocido: $benchmark")
    }

    /** Estimacion tosca de tokens (1 token ~ 4 caracteres) para cuando el runtime no los reporta. */
    fun tokensEstimados(texto: String): Int = (texto.length + 3) / 4

    /**
     * Tokens por segundo estimados de la fase de decodificacion: tokens estimados de la salida entre el
     * tiempo desde el primer fragmento hasta el final. Null si no hay tiempo de decodificacion medible.
     */
    fun tokensPorSegundoEstimado(salida: String, primerTokenMs: Long?, totalMs: Long): Double? {
        val decodMs = totalMs - (primerTokenMs ?: 0L)
        if (decodMs <= 0 || salida.isBlank()) return null
        return tokensEstimados(salida) * 1000.0 / decodMs
    }
}
