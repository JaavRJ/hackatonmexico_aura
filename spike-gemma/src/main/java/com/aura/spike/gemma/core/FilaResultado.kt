package com.aura.spike.gemma.core

import java.util.Locale

/** Una ejecucion de un benchmark. Una fila del CSV. */
data class FilaResultado(
    val benchmark: String,
    val caso: String,
    val iteracion: Int,
    val backend: String,
    val cargaMs: Long?,
    val primerTokenMs: Long?,
    val latenciaTotalMs: Long,
    val tokensPorSegundo: Double?,
    val tokensSalidaEstimados: Int,
    val pssMb: Double?,
    val jsonValido: Boolean,
    val detalleValidacion: String,
    val error: String?
)

object CsvResultados {
    val ENCABEZADO = listOf(
        "benchmark", "caso", "iteracion", "backend", "carga_ms", "primer_token_ms",
        "latencia_total_ms", "tokens_por_s_est", "tokens_salida_est", "pss_mb",
        "json_valido", "detalle_validacion", "error"
    )

    fun escapar(campo: String): String =
        if (campo.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + campo.replace("\"", "\"\"") + "\""
        } else {
            campo
        }

    fun fila(f: FilaResultado): String = listOf(
        f.benchmark,
        f.caso,
        f.iteracion.toString(),
        f.backend,
        f.cargaMs?.toString().orEmpty(),
        f.primerTokenMs?.toString().orEmpty(),
        f.latenciaTotalMs.toString(),
        f.tokensPorSegundo?.let { String.format(Locale.ROOT, "%.2f", it) }.orEmpty(),
        f.tokensSalidaEstimados.toString(),
        f.pssMb?.let { String.format(Locale.ROOT, "%.1f", it) }.orEmpty(),
        f.jsonValido.toString(),
        f.detalleValidacion,
        f.error.orEmpty()
    ).joinToString(",") { escapar(it) }

    fun completo(filas: List<FilaResultado>): String =
        (listOf(ENCABEZADO.joinToString(",")) + filas.map { fila(it) }).joinToString("\n") + "\n"
}
