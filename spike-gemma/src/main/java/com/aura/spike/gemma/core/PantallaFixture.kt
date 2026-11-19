package com.aura.spike.gemma.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Nodo de pantalla con los mismos campos que `ScreenNode` de la app principal
 * (`system/accessibility/ScreenModels.kt`). Se redefine aqui para que el spike sea independiente.
 */
data class NodoPantalla(
    val nodeId: String,
    val text: String?,
    val contentDescription: String?,
    val className: String?,
    val viewIdResourceName: String?,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val isChecked: Boolean,
    val isEnabled: Boolean,
    val isFocused: Boolean
)

data class Pantalla(val paquete: String?, val nodos: List<NodoPantalla>) {
    fun nodo(id: String): NodoPantalla? = nodos.firstOrNull { it.nodeId == id }

    /** Todos los textos visibles (text y contentDescription) en minusculas, para validar que un dato exista. */
    fun textosVisibles(): List<String> =
        nodos.flatMap { listOfNotNull(it.text, it.contentDescription) }.map { it.trim().lowercase() }
}

object PantallaFixture {

    private val json = Json { ignoreUnknownKeys = true }

    /** Lee el JSON con la forma de `ScreenState` serializado por la app principal. */
    fun parsear(texto: String): Pantalla {
        val raiz = json.parseToJsonElement(texto).jsonObject
        val nodos = (raiz["nodes"] as? JsonArray ?: JsonArray(emptyList())).map { it.jsonObject.aNodo() }
        return Pantalla(raiz["activePackage"]?.jsonPrimitive?.contentOrNull, nodos)
    }

    private fun JsonObject.cadena(k: String): String? = this[k]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.bool(k: String, defecto: Boolean): Boolean =
        this[k]?.jsonPrimitive?.booleanOrNull ?: defecto

    private fun JsonObject.aNodo() = NodoPantalla(
        nodeId = cadena("nodeId") ?: error("nodo sin nodeId"),
        text = cadena("text"),
        contentDescription = cadena("contentDescription"),
        className = cadena("className"),
        viewIdResourceName = cadena("viewIdResourceName"),
        isClickable = bool("isClickable", false),
        isEditable = bool("isEditable", false),
        isScrollable = bool("isScrollable", false),
        isChecked = bool("isChecked", false),
        isEnabled = bool("isEnabled", true),
        isFocused = bool("isFocused", false)
    )

    /**
     * Texto que ve el modelo. Imita `LLMGateway.buildUserMessage` de la app principal:
     * una linea por nodo, `nX: view="id" "texto" desc="..." [tocable] ...`, omitiendo nodos mudos.
     */
    fun aTextoCompacto(p: Pantalla): String {
        val sb = StringBuilder()
        sb.appendLine("PANTALLA ACTUAL (app: ${p.paquete ?: "desconocida"}):")
        for (n in p.nodos) {
            val tieneTexto = !n.text.isNullOrBlank()
            val tieneDesc = !n.contentDescription.isNullOrBlank() && n.contentDescription != n.text
            if (!tieneTexto && !tieneDesc && !n.isClickable && !n.isEditable && !n.isScrollable) continue
            sb.append("  ${n.nodeId}: ")
            val resId = n.viewIdResourceName?.substringAfter(":id/")
            if (!resId.isNullOrBlank()) sb.append("view=\"$resId\" ")
            if (tieneTexto) sb.append("\"${n.text}\" ")
            if (tieneDesc) sb.append("desc=\"${n.contentDescription}\" ")
            if (n.isClickable) sb.append("[tocable] ")
            if (n.isEditable) sb.append("[editable] ")
            if (n.isScrollable) sb.append("[desplazable] ")
            if (n.isFocused) sb.append("[enfocado] ")
            if (n.isChecked) sb.append("[marcado] ")
            if (!n.isEnabled) sb.append("[deshabilitado] ")
            sb.appendLine()
        }
        return sb.toString()
    }
}
