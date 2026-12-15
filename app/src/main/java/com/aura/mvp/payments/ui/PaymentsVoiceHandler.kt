package com.aura.mvp.payments.ui

import com.aura.mvp.engine.contracts.AuraEngine
import com.aura.mvp.engine.contracts.EngineEvent
import com.aura.mvp.engine.contracts.EngineState
import com.aura.mvp.payments.agent.TiendaTask
import com.aura.mvp.payments.api.ChargeRequest
import com.aura.mvp.payments.api.CircleInviteRequest
import com.aura.mvp.payments.api.Contacto
import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.charge.ChargeMessages
import com.aura.mvp.payments.order.OrderSession
import com.aura.mvp.payments.sell.SellIntent
import com.aura.mvp.payments.sell.SellResult
import com.aura.mvp.payments.voice.ChargeProposal
import com.aura.mvp.payments.voice.PaymentsVoiceHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Pantalla de pagos que la voz pide mostrar. MainActivity la dibuja con `PaymentsRequestHost`. */
sealed interface PaymentsRequest {
    data object Pay : PaymentsRequest
    /** Pregunta de sí/no. Nada se cobra ni se envía sin un "sí" explícito (botón Sí). */
    data class Confirm(val question: String, val onDecision: (Boolean) -> Unit) : PaymentsRequest
    /** Pide el celular de [nombre]; [onPhone] recibe null si la persona cancela. */
    data class AskPhone(val nombre: String, val onPhone: (String?) -> Unit) : PaymentsRequest
    data class Charge(val request: ChargeRequest) : PaymentsRequest
    /** Pedido por voz (PAY-043): [texto] es la frase completa; no cobra sin un "sí". */
    data class Order(val texto: String) : PaymentsRequest {
        /** Vive con la petición, no con la pantalla. */
        val session = OrderSession()
    }
}

class PaymentsRequests {
    private val _current = MutableStateFlow<PaymentsRequest?>(null)
    val current: StateFlow<PaymentsRequest?> = _current

    fun show(r: PaymentsRequest) { _current.value = r }
    fun clear() { _current.value = null }

    /** true solo si la persona toca "Sí". Cancelar la corrutina cierra la pregunta. */
    suspend fun confirm(question: String): Boolean = suspendCancellableCoroutine { cont ->
        show(PaymentsRequest.Confirm(question) { yes -> clear(); if (cont.isActive) cont.resume(yes) })
        cont.invokeOnCancellation { clear() }
    }
}

/** Solo dígitos del celular tal como lo escribió o dictó la persona; null si no parece un celular de 10 dígitos. */
fun normalizePhone(raw: String): String? =
    raw.filter { it.isDigit() }.let { d -> if (d.length == 10) d else if (d.length == 12 && d.startsWith("52")) d.drop(2) else null }

/**
 * Conecta [com.aura.mvp.payments.voice.PaymentsVoiceRouter] con AURA. Cobrar, vender e invitar muestran siempre un
 * paso de confirmación con el monto/celular antes de actuar; "a las 3" puede oírse como monto 3.
 */
class AuraPaymentsVoiceHandler(
    private val usuario: String,
    private val api: PaymentsApi,
    private val requests: PaymentsRequests,
    private val scope: CoroutineScope,
    private val speak: (String) -> Unit,
    private val openApp: () -> Unit,
    private val startGoal: (String) -> Unit,
    private val openUrl: (String) -> Unit,
    private val sellRunner: suspend (SellIntent) -> SellResult,
    private val backendAvailable: Boolean = true,
    private val baseUrl: String = "",
    private val buyDelayMs: Long = 2_500,
) : PaymentsVoiceHandler {

    override fun openPay() {
        requests.show(PaymentsRequest.Pay)
        openApp()
    }

    override fun inviteBackup(nombre: String, relacion: String?) {
        val quien = relacion?.let { "$nombre, tu $it" } ?: nombre
        speak("¿Cuál es el celular de $quien?")
        requests.show(PaymentsRequest.AskPhone(nombre) { raw ->
            val phone = raw?.let(::normalizePhone)
            if (raw == null) {
                requests.clear()
            } else if (phone == null) {
                requests.clear()
                speak("Ese celular no parece de 10 dígitos. Vuelve a pedírmelo.")
            } else {
                scope.launch {
                    if (!requests.confirm("¿Invito a $nombre con el celular $phone como tu respaldo?")) return@launch
                    try {
                        api.inviteRespaldo(CircleInviteRequest(usuario, Contacto(nombre, phone)))
                        speak("Listo, le mandé la invitación a $nombre.")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        speak("No pude invitar a $nombre. Revisa tu internet.")
                    }
                }
            }
        })
        openApp()
    }

    override fun confirmCharge(proposal: ChargeProposal) {
        if (!backendAvailable) { speak(UNAVAILABLE); return }
        speak(proposal.question())
        scope.launch {
            val yes = requests.confirm(proposal.question())
            if (yes) requests.show(PaymentsRequest.Charge(proposal.toRequest(usuario)))
        }
        openApp()
    }

    override fun sell(intent: SellIntent) {
        if (!backendAvailable) { speak(UNAVAILABLE); return }
        val q = "¿Vendo ${intent.item} en ${ChargeMessages.monto(intent.monto)} pesos?"
        speak(q)
        scope.launch {
            if (!requests.confirm(q)) return@launch
            val r = try {
                sellRunner(intent)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SellResult.Error("No pude preparar la venta")
            }
            requests.clear()
            speak(
                when (r) {
                    is SellResult.NeedBuyer -> r.mensaje
                    is SellResult.Cancelado -> r.mensaje
                    is SellResult.Pagado -> r.mensaje
                    is SellResult.Terminado -> r.mensaje
                    is SellResult.Error -> r.mensaje
                },
            )
        }
        openApp()
    }

    override fun buy(goal: String) {
        scope.launch {
            if (backendAvailable && baseUrl.isNotBlank()) {
                openUrl(TiendaTask.url(baseUrl))
                delay(buyDelayMs)
            }
            startGoal(goal)
        }
    }

    /** Con tienda nombrada ("… a Don Pepe") el pedido lo arma el servidor; si no, sigue el camino de [buy]. */
    override fun order(utterance: String, goal: String) {
        if (backendAvailable && baseUrl.isNotBlank() && CON_TIENDA.containsMatchIn(utterance)) {
            requests.show(PaymentsRequest.Order(utterance))
            openApp()
        } else {
            buy(goal)
        }
    }

    override fun ask(question: String) = speak(question)

    companion object {
        private val CON_TIENDA = Regex("""\b(?:a|en)\s+(?:la\s+(?:tienda|tiendita)\s+de\s+)?don\s+pepe\b""", RegexOption.IGNORE_CASE)
        const val UNAVAILABLE = "Esto necesita conectarse al servidor de pagos y no está disponible."
    }
}

/**
 * Motor de AURA con los pagos por delante: toda petición nueva pasa primero por [routePayments]; si era de pagos
 * se despachó y el motor no la ve. Cualquier otra cosa sigue su camino de siempre.
 */
class PaymentsAwareEngine(
    private val inner: AuraEngine,
    private val routePayments: (String) -> Boolean,
) : AuraEngine {
    override val state: StateFlow<EngineState> get() = inner.state

    override fun send(event: EngineEvent) {
        if (event is EngineEvent.Goal && runCatching { routePayments(event.text) }.getOrDefault(false)) return
        inner.send(event)
    }
}
