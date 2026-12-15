package com.aura.mvp.payments.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.mvp.BuildConfig
import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.external.NegocioAltaLink
import com.aura.mvp.payments.scan.QrScanner
import com.aura.mvp.payments.ui.halo.HaloPagado
import com.aura.mvp.payments.ui.halo.HaloPasos
import com.aura.mvp.presentation.theme.AuraType
import kotlinx.coroutines.launch

private val Ink = com.aura.mvp.presentation.theme.AuraBrand.Pay.ink
private val Paper = com.aura.mvp.presentation.theme.AuraBrand.Pay.paper
private val Green = Color(0xFF1B5E20) // blanco sobre este verde: 8.0:1

/** Botón grande "Pagar" para la pantalla principal de AURA (cubre modo Simple y Normal). */
@Composable
fun PayButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 96.dp),
        shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Color.White),
        contentPadding = PaddingValues(20.dp),
    ) { Text("Pagar", fontSize = 32.sp, fontWeight = FontWeight.Bold) }
}

/** Pantalla completa de pago: escanear, esperar al respaldo, resultado. [speak] = VoiceOutputManager::speak. */
@Composable
fun PayScreen(api: PaymentsApi, usuario: String, speak: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vm = remember { PaymentFlowViewModel(api, usuario, speak) }
    val state by vm.state.collectAsState()
    fun escanear() = QrScanner.scan(context) { qr ->
        if (qr == null) onClose() else scope.launch { vm.onQrScanned(qr) }
    }
    LaunchedEffect(Unit) { escanear() }

    val brand = com.aura.mvp.presentation.theme.AuraBrand.Pay
    val (bg, fg) = when (state) {
        is PayUiState.Pagado -> com.aura.mvp.presentation.theme.AuraBrand.Ok to Color.White
        is PayUiState.NoConfirmo, is PayUiState.Rechazado, is PayUiState.Error -> com.aura.mvp.presentation.theme.AuraBrand.Help to Color.White
        else -> Paper to Ink
    }
    val paso = when (state) {
        PayUiState.Inactivo, PayUiState.CodigoDesconocido -> 0
        is PayUiState.Pagado -> 3
        else -> 1
    }
    Column(
        modifier = Modifier.fillMaxSize().background(bg).safeDrawingPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Hola, $usuario", style = AuraType.monto(26), color = fg, modifier = Modifier.fillMaxWidth())
        HaloPasos(listOf("Escanear", "Respaldo", "Listo"), paso, acento = if (fg == Ink) brand.accent else fg, tinta = fg,
            modifier = Modifier.padding(top = 12.dp))
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val big = @Composable { t: String ->
                Text(t, style = AuraType.monto(32), color = fg, textAlign = TextAlign.Center, lineHeight = 40.sp,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            val small = @Composable { t: String -> Text(t, style = AuraType.texto(22), color = fg, textAlign = TextAlign.Center) }
            when (val s = state) {
                PayUiState.Inactivo -> small("Abriendo la cámara…")
                PayUiState.Enviando -> { CircularProgressIndicator(color = fg); big("Un momento…") }
                is PayUiState.Esperando -> {
                    CircularProgressIndicator(color = fg)
                    big(PayMessages.esperando(s.respaldo))
                    val detalle = listOfNotNull(PayMessages.monto(s.monto), s.comercio).joinToString(" en ")
                    if (detalle.isNotEmpty()) small(detalle)
                    small("Le avisamos para que confirme tu pago.")
                }
                is PayUiState.Pagado -> {
                    HaloPagado(Color.White)
                    big(PayMessages.yaPago(s.respaldo))
                    PayMessages.monto(s.monto)?.let { small("Se pagaron $it.") }
                }
                is PayUiState.NoConfirmo -> big(PayMessages.noConfirmo(s.respaldo))
                is PayUiState.NecesitaPermiso -> {
                    big("Este pago es más grande de lo normal.")
                    small(listOfNotNull(PayMessages.monto(s.monto), s.motivo).joinToString(". "))
                }
                is PayUiState.Rechazado -> big(s.mensaje)
                PayUiState.CodigoDesconocido -> big("Esta tienda no está en AURA")
                is PayUiState.Error -> big(s.mensaje)
            }
        }
        // Acciones abajo, en la zona del pulgar.
        Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (val s = state) {
                is PayUiState.Pagado -> PayAction("Listo", onClose, fg, bg)
                is PayUiState.NoConfirmo -> {
                    PayAction("Sí, otra vez", { scope.launch { vm.retry() } }, fg, bg)
                    PayAction("No, salir", onClose, fg, bg)
                }
                is PayUiState.NecesitaPermiso -> {
                    PayAction("Pedir permiso a ${s.respaldo}", { scope.launch { vm.confirmarPermiso() } }, fg, bg)
                    PayAction("No pagar", onClose, fg, bg)
                }
                is PayUiState.Rechazado -> PayAction("Listo", onClose, fg, bg)
                PayUiState.CodigoDesconocido -> {
                    PayAction("Invitar a esta tienda a AURA", {
                        context.startActivity(NegocioAltaLink.compartir(NegocioAltaLink.enlace(BuildConfig.PAY_BASE_URL)))
                    }, fg, bg)
                    PayAction("Escanear otro", { vm.reset(); escanear() }, fg, bg)
                    PayAction("Salir", onClose, fg, bg)
                }
                is PayUiState.Error -> {
                    PayAction("Intentar otra vez", { scope.launch { vm.retry() } }, fg, bg)
                    PayAction("Salir", onClose, fg, bg)
                }
                else -> {}
            }
        }
    }
}

@Composable
private fun PayAction(text: String, onClick: () -> Unit, fg: Color, bg: Color) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp),
        shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = fg, contentColor = bg),
    ) { Text(text, style = AuraType.texto(24, bold = true)) }
}
