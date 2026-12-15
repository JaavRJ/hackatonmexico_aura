package com.aura.mvp.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import com.aura.mvp.R
import com.aura.mvp.presentation.theme.CancelRed
import com.aura.mvp.presentation.theme.ConfirmGreen
import com.aura.mvp.system.settings.AssistantPreferences

@Composable
fun AssistantOptions(help: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember { AssistantPreferences(context) }
    var turbo by remember { mutableStateOf(preferences.turbo) }
    var spoken by remember { mutableStateOf(preferences.spokenResults) }
    var app by remember { mutableStateOf(preferences.messagingApp) }
    var seconds by remember { mutableIntStateOf(preferences.silenceSeconds) }
    var confirmTurbo by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp)) {
                Text("Volver al inicio")
            }
            Text(if (help) "Ayuda de AURA" else "Configura AURA", style = MaterialTheme.typography.headlineLarge)
            if (help) {
                HelpCard("1. Prepara AURA", "Activa Ayuda en tus aplicaciones y Botón flotante desde el inicio. Si falta un permiso, toca su botón para activarlo en los ajustes del teléfono.")
                HelpCard("2. Pide lo que necesitas", "Toca Hablar con AURA o el botón flotante. Habla con calma o toca Prefiero escribir. Puedes pedir: Abre WhatsApp o Busca videos de cocina en YouTube.")
                HelpCard("3. Revisa antes de continuar", "Antes de enviar un mensaje u otra acción final, aparece una pregunta arriba con Confirmar en verde y Cancelar en rojo. Revisa el destino y el contenido en la aplicación antes de confirmar. Si cancelas, el borrador puede permanecer en la otra aplicación.")
                HelpCard("4. Recupera el control", "Toca Cancelar en la barra superior cuando quieras detener AURA. Las acciones ya realizadas no se deshacen. Si el botón no responde, cinco toques rápidos en la esquina superior derecha liberan la pantalla y detienen la tarea.")
                HelpCard("Si algo falla", "Comprueba tu conexión para tareas dentro de otras apps. Puedes abrir aplicaciones y cambiar la linterna sin conexión a internet. Si falla el micrófono, toca Prefiero escribir. Toca un aviso de error para corregir tu petición.")
                HelpCard("Aplicaciones bancarias", "AURA se suspende en aplicaciones bancarias detectadas. Si tu banco lo solicita, entra en Administrar Ayuda en tus aplicaciones y desactívala. Puedes volver a activarla al terminar.")
                HelpCard("Qué información utiliza", "AURA usa el micrófono al escuchar y lee el texto y los controles de la pantalla para navegar. Las tareas que requieren el modelo envían tu petición y el contenido de pantalla al proveedor configurado. Evita incluir contraseñas o datos bancarios en tus peticiones.")
                HelpCard("Sus límites", "AURA puede equivocarse al interpretar una pantalla. Revisa destinatarios, mensajes e importes. La confirmación protege las acciones que AURA logra identificar; la compatibilidad depende de cada aplicación.")
            } else {
                OptionSwitch("Modo turbo", "Omite las confirmaciones finales habituales. Pagos, borrados y otras acciones detectadas como sensibles siguen pidiendo confirmación.", turbo) {
                    if (it) confirmTurbo = true else { turbo = false; preferences.turbo = false }
                }
                OptionSwitch("Leer los resultados en voz alta", "Los resultados también aparecen por escrito.", spoken) {
                    spoken = it; preferences.spokenResults = it
                }
                Text("Aplicación de mensajería preferida", style = MaterialTheme.typography.titleMedium)
                Text("Se usa cuando tu petición no menciona una aplicación. La elección se aplica solo a AURA.")
                listOf("Preguntar siempre", "WhatsApp", "Telegram", "Signal", "Messenger", "SMS").forEach { name ->
                    OutlinedButton(onClick = { app = name; preferences.messagingApp = name },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
                        LabelConPalomita(if (app == name) "$name · Seleccionada" else name, app == name)
                    }
                }
                Text("Tiempo para terminar de hablar", style = MaterialTheme.typography.titleMedium)
                Text("AURA espera $seconds segundos sin palabras nuevas antes de revisar tu petición. El motor de voz de tu teléfono también puede detener la escucha.")
                listOf(3, 5, 8, 10).forEach { value ->
                    OutlinedButton(onClick = { seconds = value; preferences.silenceSeconds = value },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
                        LabelConPalomita("$value segundos", seconds == value)
                    }
                }
                Text("Los cambios se guardan automáticamente.", style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
    if (confirmTurbo) AlertDialog(onDismissRequest = { confirmTurbo = false },
        title = { Text("¿Activar modo turbo?") },
        text = { Text("AURA podrá enviar mensajes, publicar o iniciar llamadas sin una revisión final. Los pagos y borrados detectados mantienen su confirmación. Puedes desactivar este modo cuando quieras.") },
        confirmButton = {
            Button(onClick = { turbo = true; preferences.turbo = true; confirmTurbo = false },
                colors = ButtonDefaults.buttonColors(containerColor = ConfirmGreen, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 64.dp)) { Text("Activar turbo") }
        },
        dismissButton = {
            Button(onClick = { confirmTurbo = false },
                colors = ButtonDefaults.buttonColors(containerColor = CancelRed, contentColor = Color.White),
                modifier = Modifier.heightIn(min = 64.dp)) { Text(AuraTexts.CANCEL) }
        })
}

@Composable
private fun OptionSwitch(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Switch(checked = checked, onCheckedChange = onChange,
                    modifier = Modifier.heightIn(min = 64.dp).semantics { contentDescription = title },
                    thumbContent = null)
                LabelConPalomita(
                    text = if (checked) "Activado" else "Desactivado",
                    checked = checked,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    color = if (checked) colors.secondary else colors.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun HelpCard(title: String, body: String) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** La palabra, con el ícono de palomita (`ic_check`) antes cuando [checked]: nunca un carácter de texto. */
@Composable
private fun LabelConPalomita(
    text: String,
    checked: Boolean,
    style: androidx.compose.ui.text.TextStyle = androidx.compose.ui.text.TextStyle.Default,
    fontWeight: androidx.compose.ui.text.font.FontWeight? = null,
    color: Color = Color.Unspecified
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (checked) {
            Icon(
                painterResource(R.drawable.ic_check), contentDescription = null,
                tint = if (color == Color.Unspecified) LocalContentColor.current else color,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = style, fontWeight = fontWeight, color = color)
    }
}
