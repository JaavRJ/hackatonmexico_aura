package com.aura.mvp.payments.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Un pago reciente del respaldo, tal como lo devuelve GET /api/rules/{vinculo}. */
data class TutorPago(val comercio: String, val concepto: String, val monto: Double, val cuando: String)

/** Vista del Tutor: límites, negocios bloqueados y últimos pagos. */
data class TutorVista(
    val limiteDiario: Double?,
    val maximoPorPago: Double?,
    val gastadoHoy: Double,
    val bloqueados: List<String>,
    val pagos: List<TutorPago>,
)

/** Cliente HTTP del modo Tutor (`baseUrl` = BuildConfig.PAY_BASE_URL); `vinculo` identifica al respaldo. */
class HttpTutorClient(baseUrl: String) {
    private val base = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun call(method: String, path: String, body: String? = null): JsonObject = withContext(Dispatchers.IO) {
        val c = URL("$base$path").openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 5_000
            c.readTimeout = 10_000
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            json.parseToJsonElement(c.inputStream.use { it.readBytes().decodeToString() }).jsonObject
        } finally {
            c.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    suspend fun vista(vinculo: String): TutorVista {
        val o = call("GET", "/api/rules/${enc(vinculo)}")
        val regla = o["regla"]!!.jsonObject
        fun num(k: String) = (regla[k] as? JsonPrimitive)?.doubleOrNull
        return TutorVista(
            limiteDiario = num("limiteDiario"),
            maximoPorPago = num("maximoPorPago"),
            gastadoHoy = o["gastadoHoy"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            bloqueados = o["bloqueados"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
            pagos = o["pagosRecientes"]?.jsonArray?.map {
                val p = it.jsonObject
                TutorPago(
                    comercio = (p["comercio"] as? JsonPrimitive)?.content.orEmpty(),
                    concepto = (p["concepto"] as? JsonPrimitive)?.content.orEmpty(),
                    monto = p["monto"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                    cuando = (p["cuando"] as? JsonPrimitive)?.content.orEmpty(),
                )
            } ?: emptyList(),
        )
    }

    /** El servidor conserva la lista de bloqueados al guardar límites. */
    suspend fun guardarLimites(vinculo: String, limiteDiario: Double?, maximoPorPago: Double?) {
        val body = buildJsonObject {
            put("limiteDiario", limiteDiario)
            put("maximoPorPago", maximoPorPago)
        }
        call("PUT", "/api/rules/${enc(vinculo)}", body.toString())
    }

    suspend fun bloquear(vinculo: String, comercio: String) {
        call("POST", "/api/rules/${enc(vinculo)}/bloqueados", buildJsonObject { put("comercio", comercio) }.toString())
    }

    suspend fun desbloquear(vinculo: String, comercio: String) {
        call("DELETE", "/api/rules/${enc(vinculo)}/bloqueados/${enc(comercio)}")
    }
}

/**
 * Modo Tutor de AURA Pay: últimos pagos, límites (por pago y por día) y negocios bloqueados.
 * `tutorCelular` lo aporta quien llama (p. ej. RolePrefs.celular); `vinculo` es el respaldo a supervisar.
 */
@Composable
fun TutorScreen(client: HttpTutorClient, vinculo: String, tutorCelular: String, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var vista by remember { mutableStateOf<TutorVista?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var maximo by remember { mutableStateOf("") }
    var diario by remember { mutableStateOf("") }
    var nuevo by remember { mutableStateOf("") }

    suspend fun cargar() {
        try {
            val v = client.vista(vinculo)
            vista = v
            maximo = v.maximoPorPago?.toString().orEmpty()
            diario = v.limiteDiario?.toString().orEmpty()
            error = null
        } catch (e: Exception) {
            error = "No se pudo cargar: ${e.message}"
        }
    }

    fun accion(block: suspend () -> Unit) = scope.launch {
        try { block(); cargar() } catch (e: Exception) { error = "No se pudo guardar: ${e.message}" }
    }

    LaunchedEffect(vinculo) { cargar() }

    Column(
        modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Modo Tutor", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Tutor: $tutorCelular", fontSize = 18.sp)
        error?.let { Text(it, fontSize = 18.sp) }
        val v = vista ?: return@Column

        Text("Hoy se han gastado $${"%.2f".format(v.gastadoHoy)}", fontSize = 20.sp)

        Text("Límites", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(maximo, { maximo = it }, label = { Text("Máximo por pago") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(diario, { diario = it }, label = { Text("Máximo por día") }, modifier = Modifier.fillMaxWidth())
        Button(
            onClick = { accion { client.guardarLimites(vinculo, diario.toDoubleOrNull(), maximo.toDoubleOrNull()) } },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Guardar límites", fontSize = 18.sp) }

        Text("Negocios bloqueados", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (v.bloqueados.isEmpty()) Text("Ninguno: cualquier negocio de AURA está permitido.", fontSize = 18.sp)
        v.bloqueados.forEach { b ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(b, fontSize = 18.sp)
                OutlinedButton(onClick = { accion { client.desbloquear(vinculo, b) } }) { Text("Desbloquear") }
            }
        }
        OutlinedTextField(nuevo, { nuevo = it }, label = { Text("Negocio a bloquear") }, modifier = Modifier.fillMaxWidth())
        Button(
            onClick = { val n = nuevo.trim(); if (n.isNotEmpty()) { nuevo = ""; accion { client.bloquear(vinculo, n) } } },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Bloquear negocio", fontSize = 18.sp) }

        Text("Últimos pagos", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (v.pagos.isEmpty()) Text("Aún no hay pagos.", fontSize = 18.sp)
        v.pagos.forEach { p ->
            Text("$${"%.2f".format(p.monto)} · ${p.comercio.ifEmpty { "Sin negocio" }} · ${p.concepto}", fontSize = 18.sp)
        }
    }
}
