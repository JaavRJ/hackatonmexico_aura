package com.aura.mvp.payments.ui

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.mvp.BuildConfig
import com.aura.mvp.payments.api.PaymentsApi
import com.aura.mvp.payments.charge.ChargeScreen
import com.aura.mvp.payments.charge.HttpChargeClient
import com.aura.mvp.payments.order.HttpOrderClient
import com.aura.mvp.payments.order.OrderScreen

/** Dibuja la pantalla de pagos pedida por voz (PAY-021). [onDone] la cierra y vuelve al inicio. */
@Composable
fun PaymentsRequestHost(
    request: PaymentsRequest,
    api: PaymentsApi,
    usuario: String,
    speak: (String) -> Unit,
    onDone: () -> Unit,
) {
    when (request) {
        PaymentsRequest.Pay -> PayScreen(api, usuario, speak, onDone)
        is PaymentsRequest.Charge ->
            ChargeScreen(request.request, api, remember { HttpChargeClient(BuildConfig.PAY_BASE_URL) }, speak, onDone)
        is PaymentsRequest.Confirm -> ConfirmScreen(request.question) { request.onDecision(it) }
        is PaymentsRequest.AskPhone -> PhoneScreen(request.nombre) { request.onPhone(it) }
        is PaymentsRequest.Order -> {
            val context = LocalContext.current
            val client = remember { HttpOrderClient(BuildConfig.PAY_BASE_URL) }
            OrderScreen(request.session, request.texto, client, api, usuario, remember { RolePrefs.from(context).celular }, speak, onDone)
        }
    }
}

@Composable
private fun ConfirmScreen(question: String, onDecision: (Boolean) -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Color.White).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(question, color = Color.Black, fontSize = 34.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, lineHeight = 42.sp)
        BigButton("Sí", Color(0xFF1B5E20)) { onDecision(true) }
        BigButton("No", Color(0xFF7F0000)) { onDecision(false) }
    }
}

@Composable
private fun PhoneScreen(nombre: String, onPhone: (String?) -> Unit) {
    var phone by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().background(Color.White).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("¿Cuál es el celular de $nombre?", color = Color.Black, fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        OutlinedTextField(
            value = phone, onValueChange = { phone = it }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            label = { Text("Celular de 10 dígitos") },
            modifier = Modifier.fillMaxWidth(),
        )
        BigButton("Continuar", Color(0xFF1B5E20)) { onPhone(phone) }
        BigButton("Cancelar", Color(0xFF7F0000)) { onPhone(null) }
    }
}

@Composable
private fun BigButton(text: String, color: Color, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp),
        shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
    ) { Text(text, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
}
