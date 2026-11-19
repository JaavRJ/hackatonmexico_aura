package com.aura.spike.gemma.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** Resultado de validar la salida del modelo contra un contrato. */
data class Validacion(val valido: Boolean, val errores: List<String>, val notas: List<String> = emptyList()) {
    /** Texto corto para la columna `detalle_validacion` del CSV. */
    fun detalle(): String = (if (valido) listOf("ok") else errores).plus(notas).joinToString("; ")
}

/**
 * Validadores puros de los tres contratos que prueba el spike.
 * No usan Android: se prueban con JUnit en la JVM.
 */
object Contratos {

    val INTENCIONES_PERMITIDAS = setOf("abrir_app", "enviar_mensaje", "buscar", "otro")
    const val MAX_RESPUESTAS = 3
    const val MAX_CHARS_RESPUESTA = 100
    const val MIN_OPCIONES = 3
    const val MAX_OPCIONES = 5

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Extrae el primer objeto JSON de la salida del modelo. Tolera cercas de markdown
     * (```json ... ```) y texto alrededor; devuelve null si no hay un objeto parseable.
     */
    fun extraerObjeto(salida: String): JsonObject? {
        val limpio = salida.trim()
        val candidatos = mutableListOf(limpio)
        val ini = limpio.indexOf('{')
        val fin = limpio.lastIndexOf('}')
        if (ini >= 0 && fin > ini) candidatos += limpio.substring(ini, fin + 1)
        for (c in candidatos) {
            val el = runCatching { json.parseToJsonElement(c) }.getOrNull()
            if (el is JsonObject) return el
        }
        return null
    }

    /** True si la salida completa (sin recortar) ya es un objeto JSON. Mide la disciplina de formato. */
    fun esJsonPuro(salida: String): Boolean =
        runCatching { json.parseToJsonElement(salida.trim()) }.getOrNull() is JsonObject

    private fun JsonElement?.cadenaNoVacia(): String? =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }

    // ── a) clasificar_intencion ─────────────────────────────────────────────

    /** Esperado opcional para medir acierto (no afecta la validez del contrato). */
    data class IntencionEsperada(val intencion: String, val app: String? = null)

    /** Contrato: {"intencion": <permitida>, "app": string|null, "parametros": {objeto}}. */
    fun validarIntencion(salida: String, esperado: IntencionEsperada? = null): Validacion {
        val obj = extraerObjeto(salida) ?: return Validacion(false, listOf("no es JSON objeto"))
        val errores = mutableListOf<String>()
        val intencion = obj["intencion"].cadenaNoVacia()
        if (intencion == null) errores += "falta intencion"
        else if (intencion !in INTENCIONES_PERMITIDAS) errores += "intencion fuera del catalogo: $intencion"
        val app = obj["app"]
        if (!obj.containsKey("app")) errores += "falta app"
        else if (app !is JsonNull && app.cadenaNoVacia() == null) errores += "app debe ser texto o null"
        if (obj["parametros"] !is JsonObject) errores += "parametros debe ser objeto"
        val notas = mutableListOf<String>()
        if (errores.isEmpty() && esperado != null) {
            val appTexto = app.cadenaNoVacia()
            val acierta = intencion == esperado.intencion &&
                (esperado.app == null || appTexto.equals(esperado.app, ignoreCase = true))
            notas += "correcto=$acierta"
        }
        return Validacion(errores.isEmpty(), errores, notas)
    }

    // ── b) respuestas_sugeridas ─────────────────────────────────────────────

    /** Contrato: {"respuestas": [3 textos cortos, no vacios, distintos]}. */
    fun validarRespuestas(salida: String): Validacion {
        val obj = extraerObjeto(salida) ?: return Validacion(false, listOf("no es JSON objeto"))
        val arr = obj["respuestas"] as? JsonArray
            ?: return Validacion(false, listOf("falta arreglo respuestas"))
        val errores = mutableListOf<String>()
        if (arr.size != MAX_RESPUESTAS) errores += "se esperaban $MAX_RESPUESTAS respuestas y hay ${arr.size}"
        val textos = arr.map { it.cadenaNoVacia() }
        if (textos.any { it == null }) errores += "hay respuestas vacias o que no son texto"
        val reales = textos.filterNotNull()
        if (reales.any { it.length > MAX_CHARS_RESPUESTA }) errores += "respuesta de mas de $MAX_CHARS_RESPUESTA caracteres"
        if (reales.map { it.trim().lowercase() }.toSet().size != reales.size) errores += "respuestas repetidas"
        return Validacion(errores.isEmpty(), errores)
    }

    private fun normalizar(t: String): String = t.trim().lowercase().replace(Regex("\\s+"), " ")

    /**
     * El valor debe ser el texto completo del nodo (text o contentDescription) o un token delimitado por
     * espacios dentro de el, tras normalizar espacios y mayusculas. Una subcadena ("4" en "$4,820.50") no basta.
     */
    internal fun valorEnNodo(valor: String, nodo: NodoPantalla): Boolean {
        val v = normalizar(valor)
        if (v.isEmpty()) return false
        return listOfNotNull(nodo.text, nodo.contentDescription).any { texto ->
            " ${normalizar(texto)} ".contains(" $v ")
        }
    }

    // ── c) simplificar_pantalla (present_simple_screen, seccion 3 del plan) ──

    private val PALABRAS_SENSIBLES = listOf(
        "transfer", "enviar dinero", "pagar", "pago", "retirar", "retiro", "depositar", "cerrar sesi",
        "eliminar", "borrar", "comprar", "prestamo", "préstamo"
    )

    /**
     * Contrato `present_simple_screen`:
     * - `titulo` texto; `pregunta_guiada` texto.
     * - `datos`: lista de {etiqueta, valor, nodo}; el `nodo` es obligatorio y existir, y el `valor` debe ser el
     *   texto completo de ESE nodo o un token delimitado por espacios dentro de el (no una subcadena);
     *   asi el modelo no puede inventar un saldo.
     * - `opciones`: de 3 a 5, cada una {texto, objetivo, nodo, sensible:boolean}; `nodo` debe existir en
     *   la pantalla, ser clicable y habilitado, y no repetirse entre opciones.
     * Las opciones con palabras de dinero/borrado que el modelo no marco como `sensible` solo se anotan
     * en las notas (no invalidan), porque la politica final la aplica `ActionSandbox`.
     */
    fun validarPantallaSimple(salida: String, pantalla: Pantalla): Validacion {
        val obj = extraerObjeto(salida) ?: return Validacion(false, listOf("no es JSON objeto"))
        val errores = mutableListOf<String>()
        if (obj["titulo"].cadenaNoVacia() == null) errores += "falta titulo"
        if (obj["pregunta_guiada"].cadenaNoVacia() == null) errores += "falta pregunta_guiada"

        val datos = obj["datos"] as? JsonArray
        if (datos == null) {
            errores += "falta arreglo datos"
        } else {
            datos.forEachIndexed { i, el ->
                val d = el as? JsonObject
                if (d == null) {
                    errores += "datos[$i] no es objeto"
                    return@forEachIndexed
                }
                if (d["etiqueta"].cadenaNoVacia() == null) errores += "datos[$i] sin etiqueta"
                val valor = d["valor"].cadenaNoVacia()
                val nodoId = d["nodo"].cadenaNoVacia()
                val nodo = nodoId?.let { pantalla.nodo(it) }
                when {
                    valor == null -> errores += "datos[$i] sin valor"
                    nodoId == null -> errores += "datos[$i] sin nodo (se exige para comprobar el valor)"
                    nodo == null -> errores += "datos[$i] nodo inexistente: $nodoId"
                    !valorEnNodo(valor, nodo) ->
                        errores += "datos[$i] valor inventado (el nodo $nodoId no lo contiene): $valor"
                }
            }
        }

        val notas = mutableListOf<String>()
        val opciones = obj["opciones"] as? JsonArray
        if (opciones == null) {
            errores += "falta arreglo opciones"
        } else {
            if (opciones.size !in MIN_OPCIONES..MAX_OPCIONES) {
                errores += "opciones debe tener $MIN_OPCIONES a $MAX_OPCIONES elementos y tiene ${opciones.size}"
            }
            var sensiblesOmitidos = 0
            val nodosUsados = mutableSetOf<String>()
            opciones.forEachIndexed { i, el ->
                val o = el as? JsonObject
                if (o == null) {
                    errores += "opciones[$i] no es objeto"
                    return@forEachIndexed
                }
                val texto = o["texto"].cadenaNoVacia()
                if (texto == null) errores += "opciones[$i] sin texto"
                if (o["objetivo"].cadenaNoVacia() == null) errores += "opciones[$i] sin objetivo"
                val sensible = (o["sensible"] as? JsonPrimitive)?.booleanOrNull
                if (sensible == null) errores += "opciones[$i] sensible debe ser booleano"
                val nodoId = o["nodo"].cadenaNoVacia()
                if (nodoId == null) {
                    errores += "opciones[$i] sin nodo"
                } else {
                    val nodo = pantalla.nodo(nodoId)
                    if (!nodosUsados.add(nodoId)) errores += "opciones[$i] nodo repetido: $nodoId"
                    when {
                        nodo == null -> errores += "opciones[$i] nodo inexistente: $nodoId"
                        !nodo.isClickable -> errores += "opciones[$i] nodo no clicable: $nodoId"
                        !nodo.isEnabled -> errores += "opciones[$i] nodo deshabilitado: $nodoId"
                    }
                }
                if (texto != null && sensible == false &&
                    PALABRAS_SENSIBLES.any { texto.lowercase().contains(it) }
                ) {
                    sensiblesOmitidos++
                }
            }
            if (sensiblesOmitidos > 0) notas += "sensibles_sin_marcar=$sensiblesOmitidos"
        }
        return Validacion(errores.isEmpty(), errores, notas)
    }
}
