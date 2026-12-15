package com.aura.mvp.payments.ui

import com.aura.mvp.payments.api.EstadoPago
import com.aura.mvp.payments.api.EstadoVinculo
import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.api.ResultadoScan
import com.aura.mvp.payments.api.ScanRequest
import com.aura.mvp.payments.api.ScanResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

sealed interface PayUiState {
    data object Inactivo : PayUiState
    data object Enviando : PayUiState
    data class Esperando(val respaldo: String, val monto: Double?, val comercio: String?) : PayUiState
    data class Pagado(val respaldo: String, val monto: Double?) : PayUiState
    data class NoConfirmo(val respaldo: String) : PayUiState
    data class NecesitaPermiso(val respaldo: String, val monto: Double?, val motivo: String?) : PayUiState
    data class Rechazado(val mensaje: String) : PayUiState
    data object CodigoDesconocido : PayUiState
    data class Error(val mensaje: String) : PayUiState
}

/** QR que AURA no puede pagar (PAY-016): se conserva para ofrecer reenviarlo al [respaldo] (null = "tu respaldo"). */
data class CodigoAjeno(val qrString: String, val respaldo: String?)

object PayMessages {
    fun monto(m: Double?): String? = m?.let {
        if (it % 1.0 == 0.0) "\$${it.toLong()}" else "\$" + String.format(Locale.US, "%.2f", it)
    }
    fun esperando(r: String) = "Esperando a $r…"
    fun yaPago(r: String) = "¡$r ya pagó!"
    fun noConfirmo(r: String) = "$r no confirmó. ¿Lo intento otra vez?"
    const val DESCONOCIDO = "Este código no es un cobro que AURA pueda pagar."
    const val LIMITE = "AURA no envió este pago porque pasa tu límite."
    const val ERROR = "No pude conectarme. Revisa tu internet e intenta otra vez."
    const val PAGADO_PROPIO = "¡Listo, ya quedó pagado!"
    const val SIN_CONFIRMAR_PROPIO = "No llegó tu confirmación. ¿Lo intento otra vez?"
}

/**
 * Estados de "Pagar": QR escaneado → POST /api/pay/scan → espera al respaldo (GET /api/pay/{id} cada [pollMs])
 * → "¡<Respaldo> ya pagó!" dicho en voz alta con [speak]. [onQrScanned] termina al llegar a un estado final.
 */
class PaymentFlowViewModel(
    private val api: PaymentsApi,
    private val usuario: String,
    private val speak: (String) -> Unit = {},
    private val pollMs: Long = 2_000,
    private val maxPolls: Int = 90,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private val _state = MutableStateFlow<PayUiState>(PayUiState.Inactivo)
    val state: StateFlow<PayUiState> = _state

    private var lastQr: String? = null
    private var pagador = "respaldo"
    private var celular: String? = null

    private val _codigoAjeno = MutableStateFlow<CodigoAjeno?>(null)
    /** Presente solo mientras [state] es [PayUiState.CodigoDesconocido]. */
    val codigoAjeno: StateFlow<CodigoAjeno?> = _codigoAjeno

    /** [pagador] "yo" manda el cobro al [celular] de la propia persona (PAY-037). */
    suspend fun onQrScanned(qr: String, conPermiso: Boolean = false, pagador: String = "respaldo", celular: String? = null) {
        lastQr = qr
        this.pagador = pagador
        this.celular = celular
        _state.value = PayUiState.Enviando
        val r = try {
            api.scan(ScanRequest(usuario, qr, conPermiso, pagador, celular))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = PayUiState.Error(PayMessages.ERROR)
            return
        }
        when {
            !r.conocido || r.resultado == ResultadoScan.DESCONOCIDO -> {
                _codigoAjeno.value = CodigoAjeno(qr, r.respaldo ?: respaldoVerificado())
                _state.value = PayUiState.CodigoDesconocido
            }
            r.resultado == ResultadoScan.NECESITA_PERMISO ->
                _state.value = PayUiState.NecesitaPermiso(r.respaldo ?: "tu respaldo", r.monto, r.motivo)
            r.pagoId == null -> _state.value = PayUiState.Error(PayMessages.ERROR)
            else -> esperar(r.pagoId, r)
        }
    }

    /** "¿Lo intento otra vez?" / reintento tras un error. */
    suspend fun retry() { lastQr?.let { onQrScanned(it, pagador = pagador, celular = celular) } }

    /** La persona aceptó pasar el máximo por pago. */
    suspend fun confirmarPermiso() { lastQr?.let { onQrScanned(it, true, pagador, celular) } }

    fun reset() {
        _state.value = PayUiState.Inactivo; lastQr = null; pagador = "respaldo"; celular = null; _codigoAjeno.value = null
    }

    private suspend fun respaldoVerificado(): String? = try {
        api.circle(usuario).respaldos.firstOrNull { it.estado == EstadoVinculo.VERIFICADO }?.nombre
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun esperar(pagoId: String, r: ScanResponse) {
        val respaldo = r.respaldo ?: "Tu respaldo"
        _state.value = PayUiState.Esperando(respaldo, r.monto, r.comercio)
        repeat(maxPolls) {
            sleep(pollMs)
            val p = try {
                api.pago(pagoId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null // un fallo de red no cancela el pago: se sigue esperando
            }
            when (p?.estado) {
                EstadoPago.PAGADO -> {
                    _state.value = PayUiState.Pagado(respaldo, p.monto)
                    speak(if (pagador == "yo") PayMessages.PAGADO_PROPIO else PayMessages.yaPago(respaldo))
                    return
                }
                EstadoPago.VENCIDO -> { noConfirmo(respaldo); return }
                EstadoPago.RECHAZADO_POR_REGLA -> {
                    _state.value = PayUiState.Rechazado(PayMessages.LIMITE)
                    speak(PayMessages.LIMITE)
                    return
                }
                else -> Unit
            }
        }
        noConfirmo(respaldo)
    }

    private fun noConfirmo(respaldo: String) {
        _state.value = PayUiState.NoConfirmo(respaldo)
        speak(if (pagador == "yo") PayMessages.SIN_CONFIRMAR_PROPIO else PayMessages.noConfirmo(respaldo))
    }
}
