package com.aura.mvp.payments.order

import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.ui.PayMessages
import com.aura.mvp.payments.ui.PayUiState
import com.aura.mvp.payments.ui.PaymentFlowViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

// Espejo de POST /api/asistente/pedido (PAY-042).
@Serializable
data class LineaPedido(val id: String, val nombre: String, val cantidad: Int, val precio: Double)

@Serializable
data class Pedido(val saleId: String, val qrString: String, val negocio: String, val items: List<LineaPedido>, val total: Double)

@Serializable
data class PedidoRespuesta(val respuesta: String, val pedido: Pedido? = null)

/** Lo que el flujo de pedido pide al servidor. */
interface OrderClient {
    suspend fun pedir(usuario: String, texto: String): PedidoRespuesta
    /** Nombre del respaldo verificado de [usuario], o null si no tiene. Lanza si no se pudo consultar. */
    suspend fun respaldo(usuario: String): String?
}

sealed interface OrderUiState {
    data object Pidiendo : OrderUiState
    /** Pedido listo; nada se cobra hasta el "sí". [respaldo] null = paga la propia persona. */
    data class Tarjeta(val pedido: Pedido, val respaldo: String?) : OrderUiState
    /** Se aceptó: el estado del cobro está en [OrderFlow.pago]. */
    data class Pagando(val propio: Boolean) : OrderUiState
    data object Cancelado : OrderUiState
    data class SinPedido(val mensaje: String) : OrderUiState
}

object OrderMessages {
    fun quienPaga(respaldo: String?) = if (respaldo == null) "Lo pagas tú" else "Lo paga $respaldo"
    const val ERROR = "No pude hacer el pedido. Revisa tu internet."
    const val SIN_CELULAR = "Falta tu celular. Configúralo en AURA Pay y vuelve a pedirlo."
}

/** Frase → pedido del servidor → tarjeta → "sí" → cobro con [PaymentFlowViewModel]. */
class OrderFlow(
    private val client: OrderClient,
    api: PaymentsApi,
    private val usuario: String,
    private val celular: String?,
    private val speak: (String) -> Unit = {},
    pollMs: Long = 2_000,
    sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private val flow = PaymentFlowViewModel(api, usuario, speak, pollMs = pollMs, sleep = sleep)
    val pago: StateFlow<PayUiState> = flow.state

    private val _state = MutableStateFlow<OrderUiState>(OrderUiState.Pidiendo)
    val state: StateFlow<OrderUiState> = _state

    suspend fun pedir(texto: String) {
        _state.value = OrderUiState.Pidiendo
        val siguiente = try {
            val r = client.pedir(usuario, texto)
            val pedido = r.pedido
            if (pedido == null) OrderUiState.SinPedido(r.respuesta)
            else OrderUiState.Tarjeta(pedido, client.respaldo(usuario))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            OrderUiState.SinPedido(OrderMessages.ERROR) // sin saber quién paga no se ofrece cobrar
        }
        _state.value = siguiente
        speak(
            when (siguiente) {
                is OrderUiState.Tarjeta -> "Son ${PayMessages.monto(siguiente.pedido.total)}. " +
                    "${OrderMessages.quienPaga(siguiente.respaldo)}. ¿Confirmas?"
                is OrderUiState.SinPedido -> siguiente.mensaje
                else -> return
            },
        )
    }

    /** El "sí". Solo vale sobre la tarjeta: un segundo toque no cobra otra vez. */
    suspend fun si() {
        val tarjeta = _state.value as? OrderUiState.Tarjeta ?: return
        val propio = tarjeta.respaldo == null
        if (propio && celular == null) {
            _state.value = OrderUiState.SinPedido(OrderMessages.SIN_CELULAR)
            speak(OrderMessages.SIN_CELULAR)
            return
        }
        _state.value = OrderUiState.Pagando(propio)
        flow.onQrScanned(
            tarjeta.pedido.qrString,
            pagador = if (propio) "yo" else "respaldo",
            celular = if (propio) celular else null,
        )
    }

    fun no() {
        if (_state.value is OrderUiState.Tarjeta) _state.value = OrderUiState.Cancelado
    }

    suspend fun reintentar() = flow.retry()

    suspend fun pedirPermiso() = flow.confirmarPermiso()
}
