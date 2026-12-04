package com.aura.spike.gemma.llm

/** Backend de calculo del modelo local. */
enum class BackendLlm { CPU, GPU }

/** Resultado de una generacion con las metricas que mide el spike. */
data class Generacion(
    val texto: String,
    /** Milisegundos hasta el primer fragmento de salida (aprox. tiempo al primer token). */
    val primerTokenMs: Long?,
    val latenciaTotalMs: Long,
    /** Tokens por segundo reportados por el runtime, si los expone. */
    val tokensPorSegundo: Double?
)

/**
 * Abstraccion del LLM local. Permite compilar el spike aunque el runtime cambie,
 * y probar la logica con una implementacion falsa. La implementacion real es [LiteRtLlm].
 */
interface LocalLlm {
    val nombre: String

    /** Carga el modelo; devuelve los milisegundos que tardo. Lanza excepcion si falla. */
    suspend fun cargar(rutaModelo: String, backend: BackendLlm): Long

    /** Genera una respuesta con una conversacion nueva (cada ejecucion es independiente). */
    suspend fun generar(sistema: String, usuario: String): Generacion

    /** Aborta la generacion en curso, si la hay. Seguro de llamar desde cualquier hilo. */
    fun cancelar() = Unit

    fun cerrar()

    /** True si ofrece GPU; el stub no. */
    val soportaGpu: Boolean
}

/** Implementacion de reserva: no ejecuta ningun modelo. Sirve para probar la interfaz sin runtime. */
class LlmStub : LocalLlm {
    override val nombre = "stub (sin modelo)"
    override val soportaGpu = false
    override suspend fun cargar(rutaModelo: String, backend: BackendLlm): Long =
        throw UnsupportedOperationException("El stub no carga modelos")

    override suspend fun generar(sistema: String, usuario: String): Generacion =
        throw UnsupportedOperationException("El stub no genera texto")

    override fun cerrar() = Unit
}
