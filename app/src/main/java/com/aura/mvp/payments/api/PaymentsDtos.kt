package com.aura.mvp.payments.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Espejo de server/app/schemas/api.py (docs/contract/api.md). JSON en camelCase; fechas ISO-8601 como String.

@Serializable
enum class EstadoPago { SOLICITADO, ENVIADO_AL_RESPALDO, PAGADO, VENCIDO, RECHAZADO_POR_REGLA, POR_CONCILIAR }

@Serializable
enum class EstadoCobro { ABIERTO, DELEGADO, PAGADO, VENCIDO, POR_CONCILIAR }

@Serializable
enum class EstadoVinculo { PENDIENTE, VERIFICADO, VENCIDO }

@Serializable
enum class ResultadoScan {
    @SerialName("enviado") ENVIADO,
    @SerialName("necesita_permiso") NECESITA_PERMISO,
    @SerialName("desconocido") DESCONOCIDO,
}

@Serializable
enum class TipoCharge {
    @SerialName("push") PUSH,
    @SerialName("qr") QR,
    @SerialName("link") LINK,
}

@Serializable
data class Contacto(val nombre: String, val celular: String)

@Serializable
data class CircleInviteRequest(val usuario: String, val respaldo: Contacto)

@Serializable
data class CircleInviteResponse(val vinculoId: String, val estado: EstadoVinculo, val pagoId: String, val expira: String)

@Serializable
data class RespaldoItem(val vinculoId: String, val nombre: String, val celular: String, val estado: EstadoVinculo)

@Serializable
data class CircleListResponse(val usuario: String, val respaldos: List<RespaldoItem>)

@Serializable
data class CajaCobroRequest(val monto: Double, val concepto: String = "")

@Serializable
data class CajaCobroResponse(val saleId: String, val idc: String, val qrString: String, val expira: String)

@Serializable
data class CajaCobroEstado(val saleId: String, val estado: EstadoCobro, val monto: Double, val respaldo: String? = null)

@Serializable
data class ScanRequest(
    val usuario: String,
    val qrString: String,
    val conPermiso: Boolean = false,
    /** "yo" = el push va al celular del usuario; "respaldo" (por defecto) = a su respaldo. */
    val pagador: String = "respaldo",
    /** Celular propio del usuario; obligatorio con pagador = "yo". */
    val celular: String? = null,
)

@Serializable
data class ScanResponse(
    val conocido: Boolean,
    val resultado: ResultadoScan,
    val pagoId: String? = null,
    val monto: Double? = null,
    val comercio: String? = null,
    val respaldo: String? = null,
    val motivo: String? = null,
)

@Serializable
data class PagoEstadoResponse(
    val pagoId: String,
    val estado: EstadoPago,
    val monto: Double,
    val comercio: String? = null,
    val respaldo: String? = null,
    val transactionId: String? = null,
    val actualizado: String? = null,
)

@Serializable
data class ReglaRequest(
    val limiteDiario: Double? = null,
    val maximoPorPago: Double? = null,
    val comerciosPermitidos: List<String> = emptyList(),
    val horaInicio: String? = null,
    val horaFin: String? = null,
)

@Serializable
data class ReglaResponse(
    val vinculo: String,
    val limiteDiario: Double? = null,
    val maximoPorPago: Double? = null,
    val comerciosPermitidos: List<String> = emptyList(),
    val horaInicio: String? = null,
    val horaFin: String? = null,
)

@Serializable
data class ChargeRequest(val usuario: String, val tipo: TipoCharge, val monto: Double, val a: Contacto? = null)

@Serializable
data class ChargeResponse(
    val cobroId: String,
    val tipo: TipoCharge,
    val estado: EstadoCobro,
    val qrString: String? = null,
    val url: String? = null,
    val pagoId: String? = null,
)

@Serializable
data class VerifyRequest(val usuario: String, val contacto: String)

@Serializable
data class VerifyResponse(val pagoId: String, val estado: EstadoPago, val contacto: String, val expira: String)
