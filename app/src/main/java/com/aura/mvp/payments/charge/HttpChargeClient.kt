package com.aura.mvp.payments.charge

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.aura.mvp.payments.api.ChargeResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL

/** Estado del cobro y PNG del QR desde el backend (`baseUrl` = BuildConfig.PAY_BASE_URL). */
class HttpChargeClient(baseUrl: String) : ChargeStatusSource {
    private val base = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun get(path: String): ByteArray = withContext(Dispatchers.IO) {
        val c = URL("$base$path").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 5_000; c.readTimeout = 5_000
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    override suspend fun status(cobroId: String): ChargeResponse =
        json.decodeFromString(ChargeResponse.serializer(), get("/api/charge/$cobroId").decodeToString())

    suspend fun qr(cobroId: String): Bitmap? =
        get("/api/charge/$cobroId/qr.png").let { BitmapFactory.decodeByteArray(it, 0, it.size) }
}
