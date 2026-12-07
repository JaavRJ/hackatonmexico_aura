package com.aura.mvp.payments.agent

import android.graphics.Bitmap
import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.api.ResultadoScan
import com.aura.mvp.payments.api.ScanRequest
import com.aura.mvp.payments.api.ScanResponse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Decodifica un QR de un bitmap de pantalla. Devuelve el texto del QR o null. */
fun interface QrDecoder {
    suspend fun decode(bitmap: Bitmap): String?
}

/** Lógica pura (PAY-014): ¿el texto de un QR es un QR CoDi? ¿Qué IDC trae? */
object QrPayload {
    private val json = Json { ignoreUnknownKeys = true }

    /** IDC de un qrString CoDi (`{"TYP":1,...,"IDC":"..."}`); null si no es CoDi. Misma regla que el servidor. */
    fun idc(qrString: String?): String? {
        if (qrString.isNullOrBlank()) return null
        val obj: JsonObject = try {
            json.parseToJsonElement(qrString).jsonObject
        } catch (_: Exception) {
            return null
        }
        val v = (obj["IDC"] ?: obj["idc"])?.let { runCatching { it.jsonPrimitive.takeIf { p -> p.isString }?.contentOrNull }.getOrNull() }
        return v?.takeIf { it.isNotEmpty() }
    }

    fun isCodi(qrString: String?): Boolean = idc(qrString) != null
}

/** Qué dice AURA al usuario según la respuesta de /api/pay/scan. Los montos vienen del servidor. */
sealed interface ScanOutcome {
    /** QR que no es de pago o no es de un comercio conocido: no se hace nada. */
    data object Ignorado : ScanOutcome
    data class Enviado(val pagoId: String, val monto: Double?, val comercio: String?, val respaldo: String?) : ScanOutcome
    data class NecesitaPermiso(val monto: Double?, val comercio: String?, val motivo: String?) : ScanOutcome
}

object ScanMapper {
    fun map(r: ScanResponse): ScanOutcome = when {
        !r.conocido || r.resultado == ResultadoScan.DESCONOCIDO -> ScanOutcome.Ignorado
        r.resultado == ResultadoScan.NECESITA_PERMISO -> ScanOutcome.NecesitaPermiso(r.monto, r.comercio, r.motivo)
        r.pagoId != null -> ScanOutcome.Enviado(r.pagoId, r.monto, r.comercio, r.respaldo)
        else -> ScanOutcome.Ignorado
    }
}

/** Cliente HTTP mínimo de POST /api/pay/scan. `baseUrl` = BuildConfig.PAY_BASE_URL. */
class PayScanClient(
    baseUrl: String,
    private val http: OkHttpClient = OkHttpClient(),
) {
    private val base = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun scan(req: ScanRequest): ScanResponse {
        val body = json.encodeToString(ScanRequest.serializer(), req).toRequestBody("application/json".toMediaType())
        val call = http.newCall(Request.Builder().url("$base/api/pay/scan").post(body).build())
        call.execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            check(resp.isSuccessful) { "scan HTTP ${resp.code}" }
            return json.decodeFromString(ScanResponse.serializer(), text)
        }
    }
}

/**
 * Punto de entrada para el motor de AURA: cuando durante una tarea aparece un QR en pantalla, captura, decodifica
 * y delega a /api/pay/scan. `capture` = `ScreenCapture().captureScreen()?.bitmap`. Solo manda QR CoDi.
 */
class ScreenQrPayAgent(
    private val usuario: String,
    private val capture: suspend () -> Bitmap?,
    private val decoder: QrDecoder,
    private val scan: suspend (ScanRequest) -> ScanResponse,
) {
    constructor(usuario: String, capture: suspend () -> Bitmap?, decoder: QrDecoder, api: PaymentsApi) :
        this(usuario, capture, decoder, { api.scan(it) })

    private var lastQr: String? = null

    /** Llamar cuando el motor sospeche que hay un QR en pantalla. Un mismo QR no se reenvía. */
    suspend fun onScreenMayHaveQr(conPermiso: Boolean = false): ScanOutcome {
        val bmp = capture() ?: return ScanOutcome.Ignorado
        val qr = decoder.decode(bmp) ?: return ScanOutcome.Ignorado
        if (!QrPayload.isCodi(qr)) return ScanOutcome.Ignorado
        if (qr == lastQr && !conPermiso) return ScanOutcome.Ignorado
        lastQr = qr
        return ScanMapper.map(scan(ScanRequest(usuario, qr, conPermiso)))
    }
}

/** Tarea "pide mis tortillas": abre la tienda demo en el navegador y deja que el motor navegue. */
object TiendaTask {
    const val PATH = "/static/tienda/"
    private val trigger = Regex("""\b(pide|pídeme|pideme|compra|comprar|ordena)\b.*\b(tortillas?|tienda|don pepe)\b""", RegexOption.IGNORE_CASE)

    fun matches(utterance: String): Boolean = trigger.containsMatchIn(utterance)

    fun url(baseUrl: String): String = baseUrl.trimEnd('/') + PATH

    /** Objetivo en lenguaje natural para el motor de AURA. */
    fun goal(): String =
        "Abre la Tiendita de Don Pepe, agrega tortillas al carrito, toca Pagar con CoDi y deja el QR en pantalla."
}
