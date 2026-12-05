package com.aura.mvp.payments.api

/** Backend de pagos (docs/contract/api.md). La implementación HTTP usa BuildConfig.PAY_BASE_URL. */
interface PaymentsApi {
    suspend fun inviteRespaldo(req: CircleInviteRequest): CircleInviteResponse
    suspend fun circle(usuario: String): CircleListResponse
    suspend fun scan(req: ScanRequest): ScanResponse
    suspend fun pago(pagoId: String): PagoEstadoResponse
    suspend fun charge(req: ChargeRequest): ChargeResponse
    suspend fun verify(req: VerifyRequest): VerifyResponse
}
