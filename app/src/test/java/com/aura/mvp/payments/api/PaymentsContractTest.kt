package com.aura.mvp.payments.api

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** Decodifica los mismos ejemplos que valida server/tests/test_schemas.py. */
class PaymentsContractTest {
    private val json = Json { ignoreUnknownKeys = false; encodeDefaults = true; explicitNulls = true }
    private val dir = listOf(File("../server/tests/fixtures/api"), File("server/tests/fixtures/api")).first { it.isDirectory }

    private val examples: Map<String, KSerializer<*>> = mapOf(
        "circle_invite_request.json" to CircleInviteRequest.serializer(),
        "circle_invite_response.json" to CircleInviteResponse.serializer(),
        "circle_list_response.json" to CircleListResponse.serializer(),
        "caja_cobro_request.json" to CajaCobroRequest.serializer(),
        "caja_cobro_response.json" to CajaCobroResponse.serializer(),
        "caja_cobro_estado.json" to CajaCobroEstado.serializer(),
        "scan_request.json" to ScanRequest.serializer(),
        "scan_response_enviado.json" to ScanResponse.serializer(),
        "scan_response_necesita_permiso.json" to ScanResponse.serializer(),
        "scan_response_desconocido.json" to ScanResponse.serializer(),
        "pago_estado_response.json" to PagoEstadoResponse.serializer(),
        "regla_request.json" to ReglaRequest.serializer(),
        "regla_response.json" to ReglaResponse.serializer(),
        "charge_request.json" to ChargeRequest.serializer(),
        "charge_response.json" to ChargeResponse.serializer(),
        "verify_request.json" to VerifyRequest.serializer(),
        "verify_response.json" to VerifyResponse.serializer(),
    )

    @Test
    fun everyExampleIsCovered() {
        assertEquals(examples.keys, dir.listFiles { f -> f.extension == "json" }!!.map { it.name }.toSet())
    }

    @Suppress("UNCHECKED_CAST")
    @Test
    fun examplesDecodeAndKeepTheSameKeys() {
        for ((name, serializer) in examples) {
            val text = File(dir, name).readText()
            val value = json.decodeFromString(serializer as KSerializer<Any>, text)
            val original = json.parseToJsonElement(text).jsonObject.keys
            val encoded = (json.encodeToJsonElement(serializer, value) as JsonObject).keys
            assertEquals(original, encoded, name)
        }
    }

    @Test
    fun scanOutcomes() {
        val desconocido = json.decodeFromString(ScanResponse.serializer(), File(dir, "scan_response_desconocido.json").readText())
        assertFalse(desconocido.conocido)
        val permiso = json.decodeFromString(ScanResponse.serializer(), File(dir, "scan_response_necesita_permiso.json").readText())
        assertEquals(ResultadoScan.NECESITA_PERMISO, permiso.resultado)
    }

    @Test
    fun fakeApiScanThenPaid() = runTest {
        val api = FakePaymentsApi(pollsHastaPagar = 1)
        val scan = api.scan(ScanRequest("sofi", """{"TYP":1,"v":"01","ic":0,"IDC":"AB12CD34EF"}"""))
        assertEquals(ResultadoScan.ENVIADO, scan.resultado)
        val id = scan.pagoId!!
        assertEquals(EstadoPago.ENVIADO_AL_RESPALDO, api.pago(id).estado)
        assertEquals(EstadoPago.PAGADO, api.pago(id).estado)
    }

    @Test
    fun fakeApiUnknownQrAndPermission() = runTest {
        assertFalse(FakePaymentsApi().scan(ScanRequest("roberto", "https://otro.banco/qr")).conocido)
        val api = FakePaymentsApi(monto = 150.0, limitePorPago = 100.0)
        val qr = """{"TYP":1,"IDC":"X1"}"""
        val r = api.scan(ScanRequest("sofi", qr))
        assertEquals(ResultadoScan.NECESITA_PERMISO, r.resultado)
        assertNull(r.pagoId)
        assertTrue(api.scan(ScanRequest("sofi", qr, conPermiso = true)).pagoId != null)
    }
}
