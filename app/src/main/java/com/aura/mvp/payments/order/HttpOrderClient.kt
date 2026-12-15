package com.aura.mvp.payments.order

import com.aura.mvp.payments.api.CircleListResponse
import com.aura.mvp.payments.api.EstadoVinculo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Cliente real: el asistente de pedidos (PAY-042) y el círculo de respaldo. */
class HttpOrderClient(baseUrl: String) : OrderClient {
    private val base = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun call(path: String, body: String? = null): String = withContext(Dispatchers.IO) {
        val c = URL("$base$path").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 5_000
            c.readTimeout = 30_000 // el asistente puede usar un LLM
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            c.inputStream.use { it.readBytes().decodeToString() }
        } finally {
            c.disconnect()
        }
    }

    override suspend fun pedir(usuario: String, texto: String): PedidoRespuesta {
        val cuerpo = json.encodeToString(
            MapSerializer(String.serializer(), String.serializer()),
            mapOf("usuario" to usuario, "texto" to texto),
        )
        return json.decodeFromString(PedidoRespuesta.serializer(), call("/api/asistente/pedido", cuerpo))
    }

    override suspend fun respaldo(usuario: String): String? {
        val path = "/api/circle/" + URLEncoder.encode(usuario, "UTF-8").replace("+", "%20")
        return json.decodeFromString(CircleListResponse.serializer(), call(path))
            .respaldos.firstOrNull { it.estado == EstadoVinculo.VERIFICADO }?.nombre
    }
}
