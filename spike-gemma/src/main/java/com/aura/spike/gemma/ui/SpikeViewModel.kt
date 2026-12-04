package com.aura.spike.gemma.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aura.spike.gemma.core.Benchmarks
import com.aura.spike.gemma.core.FilaResultado
import com.aura.spike.gemma.core.Stats
import com.aura.spike.gemma.llm.BackendLlm
import com.aura.spike.gemma.llm.LiteRtLlm
import com.aura.spike.gemma.llm.LocalLlm
import com.aura.spike.gemma.llm.SpikeRunner
import com.aura.spike.gemma.llm.TAG
import com.aura.spike.gemma.llm.VarianteModelo
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class EstadoSpike(
    val variante: VarianteModelo = VarianteModelo.E2B,
    val backend: BackendLlm = BackendLlm.GPU,
    val rutaModelo: String = "",
    val modeloExiste: Boolean = false,
    val modeloMb: Long = 0,
    val cargando: Boolean = false,
    val cargado: Boolean = false,
    val cargaMs: Long? = null,
    val corriendo: Boolean = false,
    val mensaje: String = "",
    val filas: List<FilaResultado> = emptyList(),
    val resumenes: List<Stats.Resumen> = emptyList(),
    val rutaCsv: String = ""
)

class SpikeViewModel(app: Application) : AndroidViewModel(app) {

    private val llm: LocalLlm = LiteRtLlm(app)
    private val runner = SpikeRunner(app, llm)

    private val _estado = MutableStateFlow(EstadoSpike())
    val estado: StateFlow<EstadoSpike> = _estado

    private var trabajo: Job? = null
    @Volatile private var cancelar = false

    init {
        refrescarModelo()
    }

    private fun rutaDe(v: VarianteModelo): File =
        File(getApplication<Application>().getExternalFilesDir(null), v.archivo)

    fun refrescarModelo() {
        val f = rutaDe(_estado.value.variante)
        _estado.update {
            it.copy(
                rutaModelo = f.absolutePath,
                modeloExiste = f.exists(),
                modeloMb = if (f.exists()) f.length() / (1024 * 1024) else 0
            )
        }
    }

    fun elegirVariante(v: VarianteModelo) {
        if (_estado.value.cargando || _estado.value.corriendo) return
        llm.cerrar()
        _estado.update { it.copy(variante = v, cargado = false, cargaMs = null) }
        refrescarModelo()
    }

    fun elegirBackend(b: BackendLlm) {
        if (_estado.value.cargando || _estado.value.corriendo) return
        llm.cerrar()
        _estado.update { it.copy(backend = b, cargado = false, cargaMs = null) }
    }

    fun cargarModelo() {
        val e = _estado.value
        if (e.cargando || e.corriendo || !e.modeloExiste) return
        _estado.update { it.copy(cargando = true, mensaje = "Cargando modelo (${e.backend})...") }
        trabajo = viewModelScope.launch {
            try {
                val ms = llm.cargar(e.rutaModelo, e.backend)
                Log.i(TAG, "Modelo cargado: variante=${e.variante} backend=${e.backend} carga_ms=$ms pss_mb=${runner.pssMb()}")
                _estado.update {
                    it.copy(cargando = false, cargado = true, cargaMs = ms, mensaje = "Modelo cargado en $ms ms")
                }
            } catch (ex: Throwable) {
                Log.e(TAG, "Fallo al cargar el modelo", ex)
                _estado.update {
                    it.copy(cargando = false, cargado = false, mensaje = "Error al cargar: ${ex.javaClass.simpleName}: ${ex.message}")
                }
            }
        }
    }

    /** Corre un benchmark, o todos si [benchmark] es null. Acumula filas y reescribe el CSV. */
    fun correr(benchmark: String?) {
        val e = _estado.value
        if (!e.cargado || e.corriendo || e.cargando) return
        cancelar = false
        _estado.update { it.copy(corriendo = true, mensaje = "Corriendo ${benchmark ?: "todos"}...") }
        trabajo = viewModelScope.launch {
            try {
                for (b in benchmark?.let { listOf(it) } ?: Benchmarks.NOMBRES) {
                    runner.correr(b, e.backend, e.cargaMs, { cancelar }) { fila ->
                        _estado.update { s ->
                            val filas = s.filas + fila
                            s.copy(filas = filas, mensaje = "$b ${fila.caso} #${fila.iteracion} listo")
                        }
                    }
                }
                val filas = _estado.value.filas
                val csv = runner.guardarCsv(filas)
                val resumenes = filas.groupBy { it.benchmark }.map { (n, fs) -> Stats.resumir(n, fs) }
                _estado.update {
                    it.copy(corriendo = false, resumenes = resumenes, rutaCsv = csv.absolutePath, mensaje = "Terminado. CSV: ${csv.absolutePath}")
                }
            } catch (ex: Throwable) {
                Log.e(TAG, "Fallo durante los benchmarks", ex)
                _estado.update { it.copy(corriendo = false, mensaje = "Error: ${ex.javaClass.simpleName}: ${ex.message}") }
            }
        }
    }

    fun detener() {
        cancelar = true
        llm.cancelar() // aborta la generacion en curso en vez de esperar a que termine
    }

    fun limpiarResultados() {
        if (_estado.value.corriendo) return
        _estado.update { it.copy(filas = emptyList(), resumenes = emptyList(), rutaCsv = "") }
    }

    override fun onCleared() {
        cancelar = true
        llm.cancelar()
        trabajo?.cancel()
        llm.cerrar() // espera (Mutex) a que la generacion en curso suelte el motor antes de cerrarlo
    }
}
