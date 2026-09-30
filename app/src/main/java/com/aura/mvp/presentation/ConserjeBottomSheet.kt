package com.aura.mvp.presentation

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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

/** Estados internos del BottomSheet de AURA. */
private enum class ConserjeState {
    LISTENING,    // Micrófono activo, escuchando al usuario
    PROCESSING,   // Transcripción lista, ejecutando
    TYPING        // Modo escritura — usuario escribe en lugar de hablar
}

/**
 * BottomSheet principal de AURA — "El Conserje".
 *
 * Diseño según mockup: fondo blanco, texto oscuro, botón micrófono azul grande.
 * Gestiona el flujo Frame 2 → Frame 3.
 *
 * @param onGoalReady  Llamado con la instrucción final del usuario cuando está lista para ejecutarse.
 * @param onDismiss    Llamado cuando el usuario cierra el sheet.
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
        if (granted) {
            startVoiceListening(voiceManager,
                onPartial = { transcription = it },
                onFinal = { text ->
                    transcription = text
                    confirmationText = text
                    state = ConserjeState.PROCESSING
                    voiceManager.stopListening()
                }
            )
        } else {
            state = ConserjeState.TYPING
        }
    }

    // Inicia la escucha al abrir
    LaunchedEffect(Unit) {
        if (hasAudioPermission && voiceManager.isAvailable()) {
            startVoiceListening(voiceManager,
                onPartial = { transcription = it },
                onFinal = { text ->
                    transcription = text
                    confirmationText = text
                    state = ConserjeState.PROCESSING
                    voiceManager.stopListening()
                }
            )
        } else if (!hasAudioPermission) {
            state = ConserjeState.TYPING
        }
    }

    DisposableEffect(Unit) {
        onDispose { voiceManager.stopListening() }
    }

    // ── Dispara onGoalReady cuando llega al estado PROCESSING ────────────────
    LaunchedEffect(state, confirmationText) {
        if (state == ConserjeState.PROCESSING && confirmationText.isNotBlank()) {
            onGoalReady(confirmationText)
        }
    }

    // ── UI — BottomSheet blanco, coincide con mockup ──────────────────────────
    ModalBottomSheet(
        onDismissRequest = {
            voiceManager.stopListening()
            onDismiss()
        },
        containerColor = Color.White,
        contentColor = Color(0xFF1A1A1A),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 2.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0xFFD0D0D0))
            )
        },
        windowInsets = WindowInsets(0)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 32.dp),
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
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1A1A1A)
                )
                TextButton(onClick = {
                    voiceManager.stopListening()
                    onDismiss()
                }) {
                    Text("× Cerrar", color = Color(0xFF888888), fontSize = 14.sp)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // ── Área de transcripción / confirmación ──────────────────────────
            when (state) {
                ConserjeState.LISTENING -> {
                    if (transcription.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFFF5F5F5))
                                .padding(14.dp)
                        ) {
                            Text(
                                text = transcription,
                                fontSize = 17.sp,
                                color = Color(0xFF333333),
                                textAlign = TextAlign.Start
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }

                ConserjeState.PROCESSING -> {
                    // Frame 3 — Banner verde de confirmación
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF2E7D32)),
                        shape = RoundedCornerShape(14.dp),
                        elevation = CardDefaults.cardElevation(0.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = "✓",
                                fontSize = 20.sp,
                                color = Color.White,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Entendido.\n$confirmationText...",
                                fontSize = 17.sp,
                                color = Color.White,
                                fontWeight = FontWeight.Medium,
                                lineHeight = 24.sp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                }

                ConserjeState.TYPING -> { /* se maneja abajo */ }
            }

            // ── Micrófono o campo de texto ────────────────────────────────────
            when (state) {
                ConserjeState.LISTENING -> {
                    MicButton(
                        isListening = true,
                        isEnabled = true,
                        onClick = {
                            // Tap en mic mientras escucha → envía lo que lleva
                            voiceManager.stopListening()
                            val text = transcription.ifBlank { return@MicButton }
                            confirmationText = text
                            state = ConserjeState.PROCESSING
                        }
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    TextButton(onClick = {
                        voiceManager.stopListening()
                        state = ConserjeState.TYPING
                    }) {
                        Text(
                            text = "[ Escribir ]",
                            color = Color(0xFF1565C0),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                ConserjeState.PROCESSING -> {
                    MicButton(isListening = false, isEnabled = false, onClick = {})
                }

                ConserjeState.TYPING -> {
                    OutlinedTextField(
                        value = typedText,
                        onValueChange = { typedText = it },
                        placeholder = {
                            Text(
                                "Escribe lo que necesitas aquí...",
                                color = Color(0xFFAAAAAA),
                                fontSize = 16.sp
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF1565C0),
                            unfocusedBorderColor = Color(0xFFCCCCCC),
                            focusedTextColor = Color(0xFF1A1A1A),
                            unfocusedTextColor = Color(0xFF1A1A1A),
                            cursorColor = Color(0xFF1565C0)
                        ),
                        textStyle = LocalTextStyle.current.copy(fontSize = 17.sp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (typedText.isNotBlank()) {
                                keyboardController?.hide()
                                confirmationText = typedText
                                state = ConserjeState.PROCESSING
                            }
                        }),
                        minLines = 2,
                        maxLines = 5,
                        shape = RoundedCornerShape(12.dp)
                    )

                    Spacer(modifier = Modifier.height(14.dp))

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
                            .height(54.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF1565C0),
                            disabledContainerColor = Color(0xFFCCCCCC)
                        )
                    ) {
                        Text("Enviar", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    TextButton(onClick = {
                        typedText = ""
                        transcription = ""
                        state = ConserjeState.LISTENING
                        if (hasAudioPermission) {
                            startVoiceListening(voiceManager,
                                onPartial = { transcription = it },
                                onFinal = { text ->
                                    transcription = text
                                    confirmationText = text
                                    state = ConserjeState.PROCESSING
                                    voiceManager.stopListening()
                                }
                            )
                        } else {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }) {
                        Text("[ Usar micrófono ]", color = Color(0xFF1565C0), fontSize = 15.sp)
                    }
                }
            }
        }
    }
}

// ── Botón de micrófono animado ────────────────────────────────────────────────

@Composable
private fun MicButton(
    isListening: Boolean,
    isEnabled: Boolean,
    onClick: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "mic_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening) 1.07f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    val bgColor = if (isListening) Color(0xFF1565C0) else Color(0xFF9E9E9E)
    val label = if (isListening) "Te estoy\nescuchando..." else "Procesando..."

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(110.dp)
                .scale(if (isListening) pulseScale else 1f)
        ) {
            // Anillo exterior difuso (efecto glow)
            if (isListening) {
                Box(
                    modifier = Modifier
                        .size(110.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1565C0).copy(alpha = 0.18f))
                )
            }
            // Círculo principal del botón
            Button(
                onClick = onClick,
                enabled = isEnabled,
                modifier = Modifier.size(90.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = bgColor,
                    disabledContainerColor = bgColor
                ),
                contentPadding = PaddingValues(0.dp),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 6.dp,
                    pressedElevation = 2.dp
                )
            ) {
                Text(
                    text = if (isListening) "🎙️" else "⏳",
                    fontSize = 34.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = label,
            fontSize = 15.sp,
            color = if (isListening) Color(0xFF1565C0) else Color(0xFF9E9E9E),
            textAlign = TextAlign.Center,
            fontWeight = if (isListening) FontWeight.Medium else FontWeight.Normal
        )
    }
}

// ── Helper ────────────────────────────────────────────────────────────────────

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
        }
    )
}
