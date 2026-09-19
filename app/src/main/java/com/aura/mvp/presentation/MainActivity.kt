package com.aura.mvp.presentation

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.mvp.BuildConfig
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.LLMGateway
import com.aura.mvp.presentation.theme.AuraTheme
import com.aura.mvp.system.accessibility.AuraAccessibilityService
import com.aura.mvp.system.accessibility.ScreenState
import com.aura.mvp.system.accessibility.ScreenTreeSerializer
import kotlinx.coroutines.launch
import timber.log.Timber

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AuraTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    EtapaZeroTestScreen()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EtapaZeroTestScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isServiceActive by remember { mutableStateOf(false) }
    var userGoal by remember { mutableStateOf("Abre Ajustes y activa el Wi-Fi") }
    var lastScreenState by remember { mutableStateOf<ScreenState?>(null) }
    var lastActionDecision by remember { mutableStateOf<AgentAction?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var logMessage by remember { mutableStateOf("Listo para probar Etapa 0.") }

    // Periodically check service status
    LaunchedEffect(Unit) {
        while (true) {
            isServiceActive = AuraAccessibilityService.instance != null
            kotlinx.coroutines.delay(1000)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AURA — Spike Test Etapa 0", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Accessibility Service Status Header
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (isServiceActive) Color(0xFF1E3A2B) else Color(0xFF3E1E1E)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (isServiceActive) "Servicio Accesibilidad: ACTIVO" else "Servicio Accesibilidad: INACTIVO",
                            fontWeight = FontWeight.Bold,
                            color = if (isServiceActive) Color(0xFF4CAF50) else Color(0xFFFF5252),
                            fontSize = 16.sp
                        )
                        Text(
                            text = if (isServiceActive) "AURA listo para inspeccionar y navegar" else "Toca para abrir Ajustes de Accesibilidad",
                            color = Color.LightGray,
                            fontSize = 12.sp
                        )
                    }

                    if (!isServiceActive) {
                        Button(onClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }) {
                            Text("Activar")
                        }
                    }
                }
            }

            // 2. Goal Input
            OutlinedTextField(
                value = userGoal,
                onValueChange = { userGoal = it },
                label = { Text("Objetivo de prueba") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = false
            )

            // 3. Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    modifier = Modifier.weight(1f),
                    enabled = isServiceActive && !isLoading,
                    onClick = {
                        val service = AuraAccessibilityService.instance
                        val root = service?.getScreenRoot()
                        if (root != null) {
                            val state = ScreenTreeSerializer().serialize(root)
                            lastScreenState = state
                            logMessage = "Arbol capturado: ${state.nodes.size} elementos (pkg: ${state.activePackage})"
                        } else {
                            logMessage = "Error: no se pudo obtener root node."
                        }
                    }
                ) {
                    Text("1. Leer Arbol", fontSize = 13.sp)
                }

                Button(
                    modifier = Modifier.weight(1f),
                    enabled = isServiceActive && lastScreenState != null && !isLoading,
                    onClick = {
                        val apiKey = BuildConfig.GROQ_API_KEY
                        if (apiKey.isBlank()) {
                            logMessage = "Error: GROQ_API_KEY no configurada en local.properties!"
                            return@Button
                        }

                        scope.launch {
                            isLoading = true
                            logMessage = "Consultando Groq API..."
                            try {
                                val gateway = LLMGateway(apiKey)
                                val action = gateway.decideNextStep(
                                    goal = userGoal,
                                    screenState = lastScreenState!!
                                )
                                lastActionDecision = action
                                logMessage = if (action != null) {
                                    "Respuesta Groq: ${action::class.simpleName}"
                                } else {
                                    "Error: Groq no devolvió una acción válida"
                                }
                            } catch (e: Exception) {
                                logMessage = "Error LLM: ${e.message}"
                                Timber.e(e)
                            } finally {
                                isLoading = false
                            }
                        }
                    }
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text("2. Groq (Llama 3)", fontSize = 13.sp)
                    }
                }
            }

            // 4. Console Log & Decision Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("ESTADO DE PRUEBA", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                    Text(logMessage, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))

                    lastActionDecision?.let { action ->
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        Text("DECISIÓN DE ACCIÓN:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFF00E5FF))
                        Text(action.toString(), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            // 5. Serialized Tree Display
            lastScreenState?.let { state ->
                Text(
                    "Elementos detectados en pantalla (${state.nodes.size}):",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(Color(0xFF121212), RoundedCornerShape(8.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(state.nodes) { node ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "${node.nodeId}: ${node.text ?: node.contentDescription ?: node.className?.substringAfterLast('.')}",
                                color = Color.White,
                                fontSize = 12.sp
                            )
                            val flags = buildList {
                                if (node.isClickable) add("click")
                                if (node.isEditable) add("edit")
                                if (node.isScrollable) add("scroll")
                            }.joinToString(",")
                            if (flags.isNotEmpty()) {
                                Text("[$flags]", color = Color(0xFF00E5FF), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

