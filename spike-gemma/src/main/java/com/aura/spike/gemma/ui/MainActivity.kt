package com.aura.spike.gemma.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.spike.gemma.core.Benchmarks
import com.aura.spike.gemma.core.CsvResultados
import com.aura.spike.gemma.llm.BackendLlm
import com.aura.spike.gemma.llm.VarianteModelo
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val vm: SpikeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) { Pantalla(vm) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refrescarModelo()
    }
}

private fun fmt(v: Double?, dec: Int = 0): String =
    if (v == null) "-" else String.format(Locale.ROOT, "%.${dec}f", v)

@Composable
private fun Pantalla(vm: SpikeViewModel) {
    val e by vm.estado.collectAsState()
    val ocupado = e.cargando || e.corriendo

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("AURA · Spike Gemma 4 (Fase 0)", style = MaterialTheme.typography.titleLarge)

        Text("Modelo", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VarianteModelo.entries.forEach { v ->
                FilterChip(
                    selected = e.variante == v,
                    onClick = { vm.elegirVariante(v) },
                    label = { Text(v.etiqueta) },
                    enabled = !ocupado
                )
            }
        }
        Text("Ruta esperada:\n${e.rutaModelo}", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        Text(
            if (e.modeloExiste) "Existe: si (${e.modeloMb} MB)"
            else "Existe: NO. Copialo con adb push (ver docs/spikes/FASE0_GEMMA.md)"
        )

        Text("Backend", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BackendLlm.entries.forEach { b ->
                FilterChip(
                    selected = e.backend == b,
                    onClick = { vm.elegirBackend(b) },
                    label = { Text(b.name) },
                    enabled = !ocupado
                )
            }
        }
        Button(
            onClick = { vm.cargarModelo() },
            enabled = e.modeloExiste && !ocupado,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (e.cargado) "Recargar modelo" else "Cargar modelo") }
        Text(
            "Estado: " + when {
                e.cargando -> "cargando..."
                e.cargado -> "cargado en ${e.cargaMs} ms (${e.backend})"
                else -> "sin cargar"
            }
        )

        HorizontalDivider()
        Text("Benchmarks (N=${Benchmarks.N_POR_CASO} por caso)", style = MaterialTheme.typography.titleMedium)
        Benchmarks.NOMBRES.forEach { nombre ->
            OutlinedButton(
                onClick = { vm.correr(nombre) },
                enabled = e.cargado && !ocupado,
                modifier = Modifier.fillMaxWidth()
            ) { Text(nombre) }
        }
        Button(
            onClick = { vm.correr(null) },
            enabled = e.cargado && !ocupado,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Correr todos") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.detener() }, enabled = e.corriendo) { Text("Detener") }
            OutlinedButton(onClick = { vm.limpiarResultados() }, enabled = !e.corriendo) { Text("Limpiar") }
        }
        if (e.mensaje.isNotBlank()) Text(e.mensaje, style = MaterialTheme.typography.bodyMedium)

        if (e.resumenes.isNotEmpty()) {
            HorizontalDivider()
            Text("Resumen", style = MaterialTheme.typography.titleMedium)
            e.resumenes.forEach { r ->
                Text(
                    "${r.benchmark}\n" +
                        "  validos ${r.validas}/${r.ejecuciones} (${fmt(r.tasaValidez * 100)}%)\n" +
                        "  latencia p50 ${fmt(r.latenciaP50Ms)} ms · p90 ${fmt(r.latenciaP90Ms)} ms\n" +
                        "  1er token p50 ${fmt(r.primerTokenP50Ms)} ms · tok/s est. ${fmt(r.tokensPorSegundoMedia, 1)}\n" +
                        "  PSS max ${fmt(r.pssMaxMb)} MB",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp
                )
            }
            if (e.rutaCsv.isNotBlank()) Text("CSV: ${e.rutaCsv}", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }

        if (e.filas.isNotEmpty()) {
            HorizontalDivider()
            Text("Filas (CSV)", style = MaterialTheme.typography.titleMedium)
            Text(CsvResultados.ENCABEZADO.joinToString(","), fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            e.filas.takeLast(40).forEach {
                Text(CsvResultados.fila(it), fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            }
        }
    }
}
