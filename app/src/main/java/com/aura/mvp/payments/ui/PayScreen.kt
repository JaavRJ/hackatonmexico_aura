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
import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.external.ExternalQrForwarder
import com.aura.mvp.payments.external.QrForwardMessages
import com.aura.mvp.payments.scan.QrScanner
import kotlinx.coroutines.launch

private val Ink = Color(0xFF000000)
private val Paper = Color(0xFFFFFFFF)
private val Green = Color(0xFF1B5E20) // blanco sobre este verde: 8.0:1
private val Red = Color(0xFF7F0000)   // blanco sobre este rojo: 11.6:1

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
    val ajeno by vm.codigoAjeno.collectAsState()
    fun escanear() = QrScanner.scan(context) { qr ->
        if (qr == null) onClose() else scope.launch { vm.onQrScanned(qr) }
    }
    LaunchedEffect(Unit) { escanear() }

    val (bg, fg) = when (state) {
        is PayUiState.Pagado -> Green to Color.White
        is PayUiState.NoConfirmo, is PayUiState.Rechazado, is PayUiState.Error -> Red to Color.White
        else -> Paper to Ink
    }
    Column(
        modifier = Modifier.fillMaxSize().background(bg).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val big = @Composable { t: String ->
            Text(t, color = fg, fontSize = 34.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, lineHeight = 42.sp,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        val small = @Composable { t: String -> Text(t, color = fg, fontSize = 22.sp, textAlign = TextAlign.Center) }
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
                big(PayMessages.yaPago(s.respaldo))
                PayMessages.monto(s.monto)?.let { small("Se pagaron $it.") }
                PayAction("Listo", onClose, fg, bg)
            }
            is PayUiState.NoConfirmo -> {
                big(PayMessages.noConfirmo(s.respaldo))
                PayAction("Sí, otra vez", { scope.launch { vm.retry() } }, fg, bg)
                PayAction("No, salir", onClose, fg, bg)
            }
            is PayUiState.NecesitaPermiso -> {
                big("Este pago es más grande de lo normal.")
                small(listOfNotNull(PayMessages.monto(s.monto), s.motivo).joinToString(". "))
                PayAction("Pedir permiso a ${s.respaldo}", { scope.launch { vm.confirmarPermiso() } }, fg, bg)
                PayAction("No pagar", onClose, fg, bg)
            }
            is PayUiState.Rechazado -> { big(s.mensaje); PayAction("Listo", onClose, fg, bg) }
            PayUiState.CodigoDesconocido -> {
                big(PayMessages.DESCONOCIDO)
                ajeno?.let { a ->
                    small(QrForwardMessages.ofrecer(a.respaldo))
                    PayAction("Sí, mandarlo", { speak(ExternalQrForwarder.offer(context, a.qrString, a.respaldo)) }, fg, bg)
                }
                PayAction("Escanear otro", { vm.reset(); escanear() }, fg, bg)
                PayAction("Salir", onClose, fg, bg)
            }
            is PayUiState.Error -> {
                big(s.mensaje)
                PayAction("Intentar otra vez", { scope.launch { vm.retry() } }, fg, bg)
                PayAction("Salir", onClose, fg, bg)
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
    ) { Text(text, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
}
