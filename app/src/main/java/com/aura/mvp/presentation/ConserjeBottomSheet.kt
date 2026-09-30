package com.aura.mvp.presentation

import android.Manifest
import android.content.pm.PackageManager
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.aura.mvp.system.voice.VoiceInputManager
import timber.log.Timber

/**
 * Estados internos del BottomSheet de AURA.
 */
private enum class ConserjeState {
    /** Micrófono activo, escuchando al usuario. */
    LISTENING,
    /** Transcripción lista, consultando al LLM y ejecutando acción. */
    PROCESSING,
    /** Modo escritura — el usuario prefiere escribir su instrucción. */
    TYPING
}

/**
 * BottomSheet principal de AURA — "El Conserje".
 *
 * Gestiona el flujo Frame 2 → Frame 3:
 * - Escucha voz con transcripción en tiempo real.
 * - Opción de escribir en lugar de hablar.
 * - Confirmación visual verde antes de ejecutar.
 * - Delega la ejecución al [onGoalReady] callback.
 *
 * @param onGoalReady  Llamado con la instrucción final del usuario (texto) cuando está listo para ejecutarse.
 * @param onDismiss    Llamado cuando el usuario cierra el BottomSheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConserjeBottomSheet(
    onGoalReady: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var state by remember { mutableStateOf(ConserjeState.LISTENING) }
    var transcription by remember { mutableStateOf("") }
    var typedText by remember { mutableStateOf("") }
    var confirmationText by remember { mutableStateOf("") }

    val voiceManager = remember { VoiceInputManager(context) }

    // ── Permiso de micrófono ──────────────────────────────────────────────────
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
        if (granted) startVoiceListening(voiceManager, onPartial = { transcription = it }, onFinal = { text ->
            transcription = text
            state = ConserjeState.PROCESSING
            confirmationText = text
            voiceManager.stopListening()
        })
    }

    // Inicia escucha al abrir el sheet
    LaunchedEffect(Unit) {
        if (hasAudioPermission && voiceManager.isAvailable()) {
            startVoiceListening(
                voiceManager,
                onPartial = { transcription = it },
                onFinal = { text ->
                    transcription = text
                    state = ConserjeState.PROCESSING
                    confirmationText = text
                    voiceManager.stopListening()
                }
            )
        } else if (!hasAudioPermission) {
            state = ConserjeState.TYPING // fallback sin permiso
        }
    }

    // Limpia el reconocedor al cerrar
    DisposableEffect(Unit) {
        onDispose { voiceManager.stopListening() }
    }

    // ── UI ────────────────────────────────────────────────────────────────────
    ModalBottomSheet(
        onDismissRequest = {
            voiceManager.stopListening()
            onDismiss()
        },
        containerColor = Color(0xFF0A192F), // Navy oscuro del tema AURA
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 4.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0xFF37515F))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // ── Header ────────────────────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "¿En qué te ayudo hoy?",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                TextButton(onClick = {
                    voiceManager.stopListening()
                    onDismiss()
                }) {
                    Text("× Cerrar", color = Color(0xFF90CAF9), fontSize = 15.sp)
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // ── Transcripción / Texto escrito ─────────────────────────────────
            when (state) {
                ConserjeState.LISTENING, ConserjeState.TYPING -> {
                    val displayText = if (state == ConserjeState.TYPING) typedText else transcription
                    if (displayText.isNotBlank()) {
                        Text(
                            text = displayText,
                            fontSize = 17.sp,
                            color = Color(0xFFB0BEC5),
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }

                ConserjeState.PROCESSING -> {
                    // Banner verde de confirmación (Frame 3)
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B5E20)),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("✓", fontSize = 20.sp, color = Color(0xFF81C784))
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Entendido.\n$confirmationText",
                                fontSize = 16.sp,
                                color = Color.White,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))

                    // Dispara la ejecución una sola vez
                    LaunchedEffect(confirmationText) {
                        if (confirmationText.isNotBlank()) {
                            onGoalReady(confirmationText)
                        }
                    }
                }
            }

            // ── Botón micrófono / campo de texto ──────────────────────────────
            when (state) {
                ConserjeState.LISTENING -> {
                    MicrophoneButton(isListening = true, isEnabled = true) {
                        // Toque en micrófono mientras escucha → detiene y envía lo captado
                        voiceManager.stopListening()
                        val text = transcription.ifBlank { "..." }
                        confirmationText = text
                        state = ConserjeState.PROCESSING
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Link para cambiar a modo escritura
                    TextButton(onClick = {
                        voiceManager.stopListening()
                        state = ConserjeState.TYPING
                    }) {
                        Text(
                            text = "[ Escribir ]",
                            color = Color(0xFF90CAF9),
                            fontSize = 16.sp
                        )
                    }
                }

                ConserjeState.PROCESSING -> {
                    MicrophoneButton(isListening = false, isEnabled = false) {}
                }

                ConserjeState.TYPING -> {
                    // Campo de texto + botón enviar
                    OutlinedTextField(
                        value = typedText,
                        onValueChange = { typedText = it },
                        placeholder = { Text("Escribe tu instrucción aquí...", color = Color(0xFF546E7A)) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF00E5FF),
                            unfocusedBorderColor = Color(0xFF37515F),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            cursorColor = Color(0xFF00E5FF)
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (typedText.isNotBlank()) {
                                keyboardController?.hide()
                                confirmationText = typedText
                                state = ConserjeState.PROCESSING
                            }
                        }),
                        minLines = 2,
                        maxLines = 4
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = {
                            if (typedText.isNotBlank()) {
                                keyboardController?.hide()
                                confirmationText = typedText
                                state = ConserjeState.PROCESSING
                            }
                        },
                        enabled = typedText.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0))
                    ) {
                        Text("Enviar instrucción", fontSize = 16.sp)
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    TextButton(onClick = {
                        typedText = ""
                        state = ConserjeState.LISTENING
                        if (hasAudioPermission) {
                            startVoiceListening(
                                voiceManager,
                                onPartial = { transcription = it },
                                onFinal = { text ->
                                    transcription = text
                                    state = ConserjeState.PROCESSING
                                    confirmationText = text
                                    voiceManager.stopListening()
                                }
                            )
                        } else {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }) {
                        Text("[ Usar micrófono ]", color = Color(0xFF90CAF9), fontSize = 15.sp)
                    }
                }
            }
        }
    }
}

// ── Botón de micrófono animado ────────────────────────────────────────────────

@Composable
private fun MicrophoneButton(
    isListening: Boolean,
    isEnabled: Boolean,
    onClick: () -> Unit
) {
    // Animación de pulso cuando está escuchando
    val infiniteTransition = rememberInfiniteTransition(label = "mic_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening) 1.08f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    val bgColor by animateColorAsState(
        targetValue = if (isListening) Color(0xFF1565C0) else Color(0xFF37474F),
        animationSpec = tween(300),
        label = "mic_color"
    )

    val label = if (isListening) "Te estoy\nescuchando..." else "Procesando..."

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(100.dp)
                .scale(if (isListening) pulseScale else 1f)
                .clip(CircleShape)
                .background(bgColor)
        ) {
            Button(
                onClick = onClick,
                enabled = isEnabled,
                modifier = Modifier.size(100.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent
                ),
                contentPadding = PaddingValues(0.dp)
            ) {
                Text(
                    text = if (isListening) "🎙️" else "⏳",
                    fontSize = 36.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = label,
            fontSize = 15.sp,
            color = if (isListening) Color(0xFF90CAF9) else Color(0xFF78909C),
            textAlign = TextAlign.Center
        )
    }
}

// ── Helper: inicia la escucha de voz ─────────────────────────────────────────

private fun startVoiceListening(
    voiceManager: VoiceInputManager,
    onPartial: (String) -> Unit,
    onFinal: (String) -> Unit
) {
    voiceManager.startListening(
        onPartial = onPartial,
        onFinal = onFinal,
        onError = { code ->
            Timber.w("ConserjeBottomSheet: error de voz código $code")
            // En caso de error de reconocimiento, simplemente no hace nada
            // (el usuario puede intentar de nuevo o cambiar a modo escritura)
        }
    )
}
