package com.aura.mvp.payments.ui

import com.aura.mvp.payments.api.FakePaymentsApi
import com.aura.mvp.payments.api.PagoEstadoResponse
import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.api.ScanRequest
import com.aura.mvp.payments.api.ScanResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL

/** Cliente real de pagos: solo scan y pago; el resto de operaciones las hacen los clientes de cada flujo. */
class HttpPaymentsApi(baseUrl: String) : PaymentsApi by FakePaymentsApi() {
    private val base = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private suspend fun call(method: String, path: String, body: String? = null): String = withContext(Dispatchers.IO) {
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
            c.inputStream.use { it.readBytes().decodeToString() }
        } finally {
            c.disconnect()
        }
    }

    override suspend fun scan(req: ScanRequest): ScanResponse =
        json.decodeFromString(
            ScanResponse.serializer(),
            call("POST", "/api/pay/scan", json.encodeToString(ScanRequest.serializer(), req)),
        )

    override suspend fun pago(pagoId: String): PagoEstadoResponse =
        json.decodeFromString(PagoEstadoResponse.serializer(), call("GET", "/api/pay/$pagoId"))
}
