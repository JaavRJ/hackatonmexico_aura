package com.aura.mvp.payments.charge

import com.aura.mvp.payments.api.ChargeRequest
import com.aura.mvp.payments.api.ChargeResponse
import com.aura.mvp.payments.api.EstadoCobro
import com.aura.mvp.payments.api.PaymentsApi
import kotlinx.coroutines.delay
import java.util.Locale

/** Consulta el estado de un cobro (GET /api/charge/{cobroId}). La implementación HTTP es [HttpChargeClient]. */
fun interface ChargeStatusSource {
    suspend fun status(cobroId: String): ChargeResponse
}

sealed interface ChargeUiState {
    data object Creando : ChargeUiState
    /** Cobro creado y esperando el pago; [qrString]/[url] según el tipo. */
    data class Esperando(val cobro: ChargeResponse, val monto: Double) : ChargeUiState
    data class Pagado(val monto: Double, val mensaje: String) : ChargeUiState
    data class Terminado(val estado: EstadoCobro, val mensaje: String) : ChargeUiState
    data class Error(val mensaje: String) : ChargeUiState
}

object ChargeMessages {
    /** "45" · "45.5" -> "45.50" · "1500" (sin ceros inútiles, sin separador de miles para que TTS lo lea bien). */
    fun monto(monto: Double): String =
        if (monto % 1.0 == 0.0) monto.toLong().toString() else String.format(Locale.US, "%.2f", monto)

    fun yaPagaron(monto: Double) = "Ya te pagaron ${monto(monto)}"

    fun paraEstado(estado: EstadoCobro, monto: Double): String? = when (estado) {
        EstadoCobro.PAGADO -> yaPagaron(monto)
        EstadoCobro.VENCIDO -> "El cobro de ${monto(monto)} venció. Vuelve a cobrar."
        EstadoCobro.POR_CONCILIAR -> "Llegó un pago distinto a ${monto(monto)}. Lo estamos revisando."
        EstadoCobro.ABIERTO, EstadoCobro.DELEGADO -> null
    }
}

/**
 * Crea el cobro y lo consulta cada [pollMs] hasta que se paga, vence o se concilia; emite cada estado a [onState].
 * Punto de entrada para PAY-010/011: `ChargeFlow(api, HttpChargeClient(baseUrl)).run(ChargeRequest(...), ::render)`.
 */
class ChargeFlow(
    private val api: PaymentsApi,
    private val status: ChargeStatusSource,
    private val pollMs: Long = 2_000,
    private val maxPolls: Int = 180,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun run(req: ChargeRequest, onState: (ChargeUiState) -> Unit): ChargeUiState {
        fun emit(s: ChargeUiState) = s.also(onState)
        emit(ChargeUiState.Creando)
        val cobro = try {
            api.charge(req)
        } catch (e: Exception) {
            return emit(ChargeUiState.Error("No pude crear el cobro de ${ChargeMessages.monto(req.monto)}"))
        }
        emit(ChargeUiState.Esperando(cobro, req.monto))
        repeat(maxPolls) {
            sleep(pollMs)
            val actual = try { status.status(cobro.cobroId) } catch (e: Exception) { return@repeat }
            ChargeMessages.paraEstado(actual.estado, req.monto)?.let { msg ->
                return emit(
                    if (actual.estado == EstadoCobro.PAGADO) ChargeUiState.Pagado(req.monto, msg)
                    else ChargeUiState.Terminado(actual.estado, msg),
                )
            }
        }
        return emit(ChargeUiState.Terminado(EstadoCobro.VENCIDO, ChargeMessages.paraEstado(EstadoCobro.VENCIDO, req.monto)!!))
    }
}
