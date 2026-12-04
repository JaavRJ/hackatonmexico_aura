package com.aura.spike.gestos

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.aura.spike.gestos.gesture.ConfigGestos
import com.aura.spike.gestos.gesture.GestureCalibrator
import com.aura.spike.gestos.gesture.Rasgo
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Collections

class MainActivity : ComponentActivity() {

    /** Se incrementa en onResume para releer permisos al volver de Ajustes. */
    private val refresco = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) { Pantalla(refresco.intValue) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresco.intValue++
    }

    @Composable
    private fun Pantalla(refrescoValor: Int) {
        val ctx = this
        val scope = rememberCoroutineScope()
        var config by remember { mutableStateOf(Ajustes.cargar(ctx)) }
        var estadoCalib by remember { mutableStateOf("Sin calibrar. Pulsa Calibrar.") }
        var calibrando by remember { mutableStateOf(false) }
        var trabajo by remember { mutableStateOf<Job?>(null) }
        val corriendo by GestosService.corriendo.collectAsState()

        val permisos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refresco.intValue++
        }
        @Suppress("UNUSED_EXPRESSION") refrescoValor // fuerza la recomposicion al volver de Ajustes
        val tieneCamara = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val tieneNotif = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val tieneOverlay = Settings.canDrawOverlays(ctx)

        fun actualizar(nueva: ConfigGestos) {
            config = nueva
            Ajustes.guardar(ctx, nueva)
        }

        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Spike Fase 0: micro-gestos", style = MaterialTheme.typography.headlineSmall)

            // --- Permisos ---
            Text("1. Permisos", style = MaterialTheme.typography.titleMedium)
            Text("Camara: ${if (tieneCamara) "ok" else "falta"}   Notificaciones: ${if (tieneNotif) "ok" else "falta"}   Overlay: ${if (tieneOverlay) "ok" else "falta"}")
            Button(onClick = {
                val pedir = mutableListOf(Manifest.permission.CAMERA)
                if (Build.VERSION.SDK_INT >= 33) pedir += Manifest.permission.POST_NOTIFICATIONS
                permisos.launch(pedir.toTypedArray())
            }) { Text("Pedir camara y notificaciones") }
            OutlinedButton(onClick = {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }) { Text("Permitir overlay (solo spike)") }

            // --- Calibracion ---
            Text("2. Calibracion", style = MaterialTheme.typography.titleMedium)
            Text("Reposo 5 s y 3 repeticiones por gesto. Mira la pantalla de frente con buena luz.")
            Button(
                enabled = tieneCamara && !corriendo && !calibrando,
                onClick = {
                    calibrando = true
                    trabajo = scope.launch {
                        try {
                            val res = calibrar { estadoCalib = it }
                            if (res != null) {
                                val nueva = res.aConfig(config)
                                actualizar(nueva)
                                estadoCalib = buildString {
                                    res.rasgos.values.forEach {
                                        append("${it.rasgo.etiqueta}: ")
                                        append(if (it.distinguible) "OK" else "NO distinguible")
                                        append(" (umbral %.2f, reposo p95 %.2f, gesto %.2f) %s\n".format(it.umbral, it.p95Reposo, it.medianaGesto, if (it.distinguible) "" else it.motivo))
                                    }
                                    append("Tercer gesto: ${nueva.terceroEs.etiqueta}. ")
                                    append(if (nueva.invertirLados) "Lados invertidos automaticamente." else "Lados normales.")
                                }
                            }
                        } finally {
                            calibrando = false
                        }
                    }
                },
            ) { Text(if (calibrando) "Calibrando..." else "Calibrar") }
            if (calibrando) OutlinedButton(onClick = { trabajo?.cancel() }) { Text("Cancelar") }
            Text(estadoCalib)

            // --- Ajustes ---
            Text("3. Ajustes", style = MaterialTheme.typography.titleMedium)
            Text("Sosten minimo: ${config.sostenMs} ms")
            Slider(
                value = config.sostenMs.toFloat(), valueRange = 300f..1500f, steps = 11,
                onValueChange = { actualizar(config.copy(sostenMs = (it / 100).toInt() * 100L)) },
            )
            Text("Refractario: ${config.refractarioMs} ms")
            Slider(
                value = config.refractarioMs.toFloat(), valueRange = 500f..3000f, steps = 9,
                onValueChange = { actualizar(config.copy(refractarioMs = (it / 250).toInt() * 250L)) },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Tercer gesto:")
                FilterChip(selected = config.terceroEs == Rasgo.BOCA, onClick = { actualizar(config.copy(terceroEs = Rasgo.BOCA)) }, label = { Text("Boca") })
                FilterChip(selected = config.terceroEs == Rasgo.CEJAS, onClick = { actualizar(config.copy(terceroEs = Rasgo.CEJAS)) }, label = { Text("Cejas") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Invertir izquierda/derecha")
                Switch(checked = config.invertirLados, onCheckedChange = { actualizar(config.copy(invertirLados = it)) })
            }
            Text(
                "Umbrales: izq %.2f  der %.2f  boca %.2f  cejas %.2f".format(
                    config.umbralIzquierda, config.umbralDerecha, config.umbralBoca, config.umbralCejas,
                ),
            )

            // --- Servicio ---
            Text("4. Servicio", style = MaterialTheme.typography.titleMedium)
            Text("Inicia el servicio con esta pantalla visible, luego abre WhatsApp u otra app.")
            if (!corriendo) {
                Button(enabled = tieneCamara && !calibrando, onClick = { GestosService.iniciar(ctx, reposo = false) }) { Text("Iniciar servicio") }
                OutlinedButton(enabled = tieneCamara && !calibrando, onClick = { GestosService.iniciar(ctx, reposo = true) }) {
                    Text("Modo reposo 5 min (cuenta falsos positivos)")
                }
            } else {
                Text("Servicio en ejecucion.")
                Button(onClick = { GestosService.detener(ctx) }) { Text("Detener servicio") }
            }
            Text("CSV: ${CsvResultados(ctx).ruta}", style = MaterialTheme.typography.bodySmall)
        }
    }

    /**
     * Secuencia de calibracion. Devuelve null si falla la camara. La camara vive solo mientras dura.
     */
    private suspend fun calibrar(estado: (String) -> Unit): com.aura.spike.gestos.gesture.ResultadoCalibracion? {
        val sink = Collections.synchronizedList(mutableListOf<Map<String, Float>>())
        var capturando = false
        var falloCamara: Throwable? = null
        var listo = false
        val detector = DetectorCara(this) { r ->
            val b = r.blend
            if (capturando && b != null) sink.add(b)
        }
        detector.iniciar(this) { e -> falloCamara = e; listo = true }
        try {
            while (!listo) delay(50)
            if (falloCamara != null) {
                estado("Error de camara: ${falloCamara}")
                return null
            }

            suspend fun capturar(ms: Long): List<Map<String, Float>> {
                sink.clear()
                capturando = true
                delay(ms)
                capturando = false
                return synchronized(sink) { sink.toList() }
            }

            estado("Reposo: mira al frente, cara relajada, sin gesticular (5 s)")
            delay(1_500)
            val reposo = capturar(5_000)
            val reps = mutableMapOf<Rasgo, MutableList<List<Map<String, Float>>>>()
            for (rasgo in Rasgo.values()) {
                for (i in 1..3) {
                    for (s in 3 downTo 1) {
                        estado("${rasgo.etiqueta} (${i}/3): preparate... $s")
                        delay(1_000)
                    }
                    estado("AHORA: ${rasgo.etiqueta} y manten (${i}/3)")
                    delay(300) // margen de reaccion
                    reps.getOrPut(rasgo) { mutableListOf() }.add(capturar(2_000))
                    estado("Relaja la cara")
                    delay(1_000)
                }
            }
            estado("Calculando...")
            return GestureCalibrator().calibrar(reposo, reps)
        } finally {
            detector.detener()
        }
    }
}
