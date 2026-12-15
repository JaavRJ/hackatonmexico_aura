package com.aura.mvp.payments.order

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.ui.PayMessages
import com.aura.mvp.payments.ui.PayUiState
import com.aura.mvp.payments.ui.halo.HaloPagado
import com.aura.mvp.payments.ui.halo.HaloPasos
import com.aura.mvp.presentation.theme.AuraType

private val Ink = com.aura.mvp.presentation.theme.AuraBrand.Pay.ink
private val Paper = com.aura.mvp.presentation.theme.AuraBrand.Pay.paper
private val Accent = com.aura.mvp.presentation.theme.AuraBrand.Pay.accent // blanco encima: 8.4:1
private val Ok = com.aura.mvp.presentation.theme.AuraBrand.Ok     // blanco encima: 8.0:1
private val Help = com.aura.mvp.presentation.theme.AuraBrand.Help   // blanco encima: 8.0:1

/** Pedido por voz: tarjeta → "Sí" → espera → pagado. [speak] = VoiceOutputManager::speak. */
@Composable
fun OrderScreen(
    session: OrderSession,
    texto: String,
    client: OrderClient,
    api: PaymentsApi,
    usuario: String,
    celular: String?,
    speak: (String) -> Unit,
    onClose: () -> Unit,
) {
    val flow = remember(session) { session.abrir(texto) { OrderFlow(client, api, usuario, celular, speak) } }
    val state by flow.state.collectAsState()
    val pago by flow.pago.collectAsState()
    fun salir() { session.cerrar(); onClose() }

    val (bg, fg) = when {
        state !is OrderUiState.Pagando -> Paper to Ink
        pago is PayUiState.Pagado -> Ok to Color.White
        pago is PayUiState.NoConfirmo || pago is PayUiState.Rechazado || pago is PayUiState.Error -> Help to Color.White
        else -> Paper to Ink
    }
    Column(
        Modifier.fillMaxSize().background(bg).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Pasos Pedido · Pago · Listo.
        val paso = when {
            state !is OrderUiState.Pagando -> 0
            pago is PayUiState.Pagado -> 3
            else -> 1
        }
        HaloPasos(listOf("Pedido", "Pago", "Listo"), paso, acento = if (fg == Ink) Accent else fg, tinta = fg)
        @Composable fun big(t: String) = Text(
            t, color = fg, style = AuraType.monto(36), lineHeight = 44.sp,
            textAlign = TextAlign.Center, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        @Composable fun small(t: String) = Text(t, color = fg, fontSize = 24.sp, lineHeight = 32.sp, textAlign = TextAlign.Center)

        when (val s = state) {
            OrderUiState.Pidiendo -> big("Preparando tu pedido…")
            is OrderUiState.Tarjeta -> {
                s.pedido.items.forEach { small("${it.cantidad} × ${it.nombre}") }
                big("Total ${PayMessages.monto(s.pedido.total)}")
                small(OrderMessages.quienPaga(s.respaldo))
                Principal("Sí") { session.lanzar { it.si() } }
                Secundario("No", fg) { flow.no(); salir() }
            }
            is OrderUiState.SinPedido -> { big(s.mensaje); Secundario("Salir", fg, ::salir) }
            OrderUiState.Cancelado -> { big("No se cobró nada."); Secundario("Salir", fg, ::salir) }
            is OrderUiState.Pagando -> when (val p = pago) {
                PayUiState.Inactivo, PayUiState.Enviando -> big("Enviando…")
                is PayUiState.Esperando -> {
                    big(if (s.propio) "Acepta el cobro en tu banco" else PayMessages.esperando(p.respaldo))
                    PayMessages.monto(p.monto)?.let { small(it) }
                    Secundario("Salir", fg, ::salir)
                }
                is PayUiState.Pagado -> {
                    HaloPagado(Color.White)
                    big(if (s.propio) PayMessages.PAGADO_PROPIO else PayMessages.yaPago(p.respaldo))
                    PayMessages.monto(p.monto)?.let { small("Se pagaron $it.") }
                    Secundario("Listo", fg, ::salir)
                }
                is PayUiState.NoConfirmo -> {
                    big(if (s.propio) PayMessages.SIN_CONFIRMAR_PROPIO else PayMessages.noConfirmo(p.respaldo))
                    Secundario("Sí, otra vez", fg) { session.lanzar { it.reintentar() } }
                    Secundario("No, salir", fg, ::salir)
                }
                is PayUiState.NecesitaPermiso -> {
                    big("Este pago es más grande de lo normal.")
                    small(listOfNotNull(PayMessages.monto(p.monto), p.motivo).joinToString(". "))
                    Principal("Pedir permiso a ${p.respaldo}") { session.lanzar { it.pedirPermiso() } }
                    Secundario("No pagar", fg, ::salir)
                }
                is PayUiState.Rechazado -> { big(p.mensaje); Secundario("Listo", fg, ::salir) }
                PayUiState.CodigoDesconocido -> { big(PayMessages.DESCONOCIDO); Secundario("Salir", fg, ::salir) }
                is PayUiState.Error -> {
                    big(p.mensaje)
                    Secundario("Intentar otra vez", fg) { session.lanzar { it.reintentar() } }
                    Secundario("Salir", fg, ::salir)
                }
            }
        }
    }
}

@Composable
private fun Principal(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
        shape = RoundedCornerShape(com.aura.mvp.presentation.theme.AuraBrand.Pay.cornerDp.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White),
    ) { Text(text, fontSize = 32.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
}

@Composable
private fun Secundario(text: String, fg: Color, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp),
        shape = RoundedCornerShape(24.dp),
    ) { Text(text, color = fg, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
}
