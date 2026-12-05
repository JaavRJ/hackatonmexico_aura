package com.aura.mvp.payments.api

import org.json.JSONObject

/**
 * Backend simulado para que la UI trabaje sin servidor (demo_data). Un pago enviado pasa a PAGADO
 * después de [pollsHastaPagar] consultas de [pago].
 */
class FakePaymentsApi(
    private val respaldo: String = "Laura",
    private val comercio: String = "Coop. Escuela",
    private val monto: Double = 45.0,
    private val limitePorPago: Double = 100.0,
    private val pollsHastaPagar: Int = 2,
) : PaymentsApi {
    private val polls = mutableMapOf<String, Int>()
    private val montos = mutableMapOf<String, Double>()
    private val respaldos = mutableMapOf<String, MutableList<RespaldoItem>>()
    private var seq = 0
    private fun id(prefix: String) = "${prefix}_fake_${++seq}"

    override suspend fun inviteRespaldo(req: CircleInviteRequest): CircleInviteResponse {
        val vinculo = id("vin")
        val pago = id("pago")
        montos[pago] = 0.01
        respaldos.getOrPut(req.usuario) { mutableListOf() } +=
            RespaldoItem(vinculo, req.respaldo.nombre, req.respaldo.celular, EstadoVinculo.PENDIENTE)
        return CircleInviteResponse(vinculo, EstadoVinculo.PENDIENTE, pago, EXPIRA)
    }

    override suspend fun circle(usuario: String): CircleListResponse =
        CircleListResponse(usuario, respaldos[usuario].orEmpty().map { it.copy(estado = EstadoVinculo.VERIFICADO) })

    override suspend fun scan(req: ScanRequest): ScanResponse {
        if (idcFromQrString(req.qrString) == null) {
            return ScanResponse(conocido = false, resultado = ResultadoScan.DESCONOCIDO)
        }
        if (monto > limitePorPago && !req.conPermiso) {
            return ScanResponse(
                conocido = true, resultado = ResultadoScan.NECESITA_PERMISO, monto = monto,
                comercio = comercio, respaldo = respaldo, motivo = "Pasa el máximo por pago de $${limitePorPago.toInt()}",
            )
        }
        val pago = id("pago")
        montos[pago] = monto
        return ScanResponse(true, ResultadoScan.ENVIADO, pago, monto, comercio, respaldo)
    }

    override suspend fun pago(pagoId: String): PagoEstadoResponse {
        val n = (polls[pagoId] ?: 0) + 1
        polls[pagoId] = n
        val pagado = n > pollsHastaPagar
        return PagoEstadoResponse(
            pagoId = pagoId,
            estado = if (pagado) EstadoPago.PAGADO else EstadoPago.ENVIADO_AL_RESPALDO,
            monto = montos[pagoId] ?: monto,
            comercio = comercio,
            respaldo = respaldo,
            transactionId = if (pagado) "01FAKE$pagoId" else null,
        )
    }

    override suspend fun charge(req: ChargeRequest): ChargeResponse {
        val cobro = id("cob")
        return when (req.tipo) {
            TipoCharge.QR -> ChargeResponse(cobro, req.tipo, EstadoCobro.ABIERTO,
                qrString = """{"TYP":1,"v":"01","ic":0,"IDC":"FAKE$seq"}""")
            TipoCharge.LINK -> ChargeResponse(cobro, req.tipo, EstadoCobro.ABIERTO, url = "https://fake.pey.local/l/$cobro")
            TipoCharge.PUSH -> ChargeResponse(cobro, req.tipo, EstadoCobro.ABIERTO, pagoId = id("pago").also { montos[it] = req.monto })
        }
    }

    override suspend fun verify(req: VerifyRequest): VerifyResponse {
        val pago = id("pago")
        montos[pago] = 0.01
        return VerifyResponse(pago, EstadoPago.ENVIADO_AL_RESPALDO, req.contacto, EXPIRA)
    }

    companion object {
        private const val EXPIRA = "2099-01-01T00:00:00Z"

        /** Igual que app.schemas.pey.idc_from_qr_string: null si no es un QR CoDi. */
        fun idcFromQrString(qrString: String): String? = try {
            JSONObject(qrString).optString("IDC").ifEmpty { null }
        } catch (e: Exception) {
            null
        }
    }
}
