package com.aura.spike.gemma.llm

import android.content.Context
import android.os.Debug
import android.util.Log
import com.aura.spike.gemma.core.Benchmarks
import com.aura.spike.gemma.core.CsvResultados
import com.aura.spike.gemma.core.FilaResultado
import com.aura.spike.gemma.core.Pantalla
import com.aura.spike.gemma.core.PantallaFixture
import kotlinx.coroutines.CancellationException
import java.io.File

const val TAG = "AuraSpikeGemma"

/** Variantes de Gemma 4 que prueba el spike y el nombre de archivo esperado en el telefono. */
enum class VarianteModelo(val etiqueta: String, val archivo: String) {
    E2B("E2B", "gemma-4-E2B-it.litertlm"),
    E4B("E4B", "gemma-4-E4B-it.litertlm")
}

/** Ejecuta los benchmarks sobre un [LocalLlm] y arma las filas del CSV. */
class SpikeRunner(private val context: Context, private val llm: LocalLlm) {

    val pantalla: Pantalla by lazy { cargarPantalla() }

    private fun cargarPantalla(): Pantalla {
        val flujo = checkNotNull(javaClass.classLoader?.getResourceAsStream(FIXTURE)) {
            "Falta el recurso $FIXTURE"
        }
        return PantallaFixture.parsear(flujo.bufferedReader(Charsets.UTF_8).use { it.readText() })
    }

    /** PSS total del proceso en MB (incluye memoria nativa del modelo). */
    fun pssMb(): Double {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        return info.totalPss / 1024.0
    }

    /**
     * Corre un benchmark: cada caso `N_POR_CASO` veces. Llama a [alProgresar] tras cada ejecucion
     * y respeta [cancelado] entre ejecuciones.
     */
    suspend fun correr(
        benchmark: String,
        backend: BackendLlm,
        cargaMs: Long?,
        cancelado: () -> Boolean,
        alProgresar: (FilaResultado) -> Unit
    ): List<FilaResultado> {
        val filas = mutableListOf<FilaResultado>()
        for (caso in Benchmarks.casos(benchmark, pantalla)) {
            for (i in 1..Benchmarks.N_POR_CASO) {
                if (cancelado()) return filas
                val fila = try {
                    val g = llm.generar(caso.sistema, caso.usuario)
                    // Si se pidio detener durante la generacion, la salida esta truncada: no se registra.
                    if (cancelado()) return filas
                    val validacion = caso.validar(g.texto)
                    Log.d(TAG, "[$benchmark/${caso.nombre}#$i] salida=${g.texto.take(300)}")
                    FilaResultado(
                        benchmark = benchmark,
                        caso = caso.nombre,
                        iteracion = i,
                        backend = backend.name,
                        cargaMs = cargaMs,
                        primerTokenMs = g.primerTokenMs,
                        latenciaTotalMs = g.latenciaTotalMs,
                        tokensPorSegundo = g.tokensPorSegundo
                            ?: Benchmarks.tokensPorSegundoEstimado(g.texto, g.primerTokenMs, g.latenciaTotalMs),
                        tokensSalidaEstimados = Benchmarks.tokensEstimados(g.texto),
                        pssMb = pssMb(),
                        jsonValido = validacion.valido,
                        detalleValidacion = validacion.detalle(),
                        error = null
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "[$benchmark/${caso.nombre}#$i] fallo", e)
                    FilaResultado(
                        benchmark, caso.nombre, i, backend.name, cargaMs, null, 0L, null, 0,
                        pssMb(), false, "excepcion", e.javaClass.simpleName + ": " + (e.message ?: "")
                    )
                }
                Log.i(TAG, CsvResultados.fila(fila))
                filas += fila
                alProgresar(fila)
            }
        }
        return filas
    }

    /** Escribe todas las filas en `getExternalFilesDir(null)/resultados_gemma.csv` (sobrescribe). */
    fun guardarCsv(filas: List<FilaResultado>): File {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        val archivo = File(dir, CSV)
        archivo.writeText(CsvResultados.completo(filas), Charsets.UTF_8)
        Log.i(TAG, "CSV guardado en ${archivo.absolutePath}")
        return archivo
    }

    companion object {
        const val FIXTURE = "fixtures/banco_pantalla.json"
        const val CSV = "resultados_gemma.csv"
    }
}
