package com.aura.mvp.payments.charge

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.mvp.payments.api.ChargeRequest
import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.api.TipoCharge
import com.aura.mvp.payments.ui.halo.HaloPagado
import com.aura.mvp.payments.ui.halo.HaloPasos
import com.aura.mvp.presentation.theme.AuraType

/**
 * Entry point de "Cóbrame 45" (PAY-010/011): crea el cobro, muestra el QR a pantalla completa (o el link / aviso de
 * push), consulta el estado y dice [speak] "Ya te pagaron 45" al pagarse. [speak] = VoiceOutputManager::speak.
 */
@Composable
fun ChargeScreen(
    request: ChargeRequest,
    api: PaymentsApi,
    client: HttpChargeClient,
    speak: (String) -> Unit,
    onClose: () -> Unit,
) {
    var state by remember { mutableStateOf<ChargeUiState>(ChargeUiState.Creando) }
    LaunchedEffect(request) {
        val final = ChargeFlow(api, client).run(request) { state = it }
        if (final is ChargeUiState.Pagado) speak(final.mensaje)
    }
    val brand = com.aura.mvp.presentation.theme.AuraBrand.Negocios
    val bg = if (state is ChargeUiState.Pagado) com.aura.mvp.presentation.theme.AuraBrand.Ok else brand.paper
    val fg = if (state is ChargeUiState.Pagado) Color.White else brand.ink
    Column(
        Modifier.fillMaxSize().background(bg).padding(24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Pasos Monto · Cobro · Pagado. Sin medidor de tiempo: ChargeResponse aún no trae `expira`.
        val paso = when (state) { ChargeUiState.Creando -> 0; is ChargeUiState.Pagado -> 3; else -> 1 }
        HaloPasos(listOf("Monto", "Cobro", "Pagado"), paso, acento = if (state is ChargeUiState.Pagado) fg else brand.ink, tinta = fg,
            modifier = Modifier.padding(bottom = 20.dp))
        when (val s = state) {
            ChargeUiState.Creando -> Text("Creando cobro...", color = fg, fontSize = 28.sp)
            is ChargeUiState.Esperando -> {
                Text("Cobro de ${ChargeMessages.monto(s.monto)}", color = fg, style = AuraType.monto(32), textAlign = TextAlign.Center)
                when (request.tipo) {
                    TipoCharge.QR -> {
                        val qr by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, s.cobro.cobroId) {
                            value = runCatching { client.qr(s.cobro.cobroId)?.asImageBitmap() }.getOrNull()
                        }
                        qr?.let { Image(it, "Código QR del cobro", Modifier.fillMaxWidth().aspectRatio(1f).padding(16.dp)) }
                    }
                    TipoCharge.LINK -> Text(s.cobro.url.orEmpty(), color = fg, fontSize = 20.sp, textAlign = TextAlign.Center)
                    TipoCharge.PUSH -> Text("Le llegó el cobro a su banco", color = fg, fontSize = 22.sp)
                }
            }
            is ChargeUiState.Pagado -> {
                HaloPagado(fg)
                Text(s.mensaje, color = fg, style = AuraType.monto(40), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
            }
            is ChargeUiState.Terminado -> Text(s.mensaje, color = fg, fontSize = 28.sp, textAlign = TextAlign.Center)
            is ChargeUiState.Error -> Text(s.mensaje, color = fg, fontSize = 28.sp, textAlign = TextAlign.Center)
        }
        Button(
            onClick = onClose, modifier = Modifier.padding(top = 24.dp).heightIn(min = 72.dp),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(brand.cornerDp.dp),
            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = brand.accent, contentColor = brand.onAccent),
        ) { Text("Cerrar", fontSize = 24.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
    }
}
