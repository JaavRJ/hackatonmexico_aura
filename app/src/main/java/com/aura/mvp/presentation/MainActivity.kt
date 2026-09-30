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
import com.aura.mvp.orchestration.SingleStepExecutor
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.LLMGateway
import com.aura.mvp.presentation.theme.AuraTheme
import com.aura.mvp.system.accessibility.AuraAccessibilityService
import com.aura.mvp.system.accessibility.ScreenState
import com.aura.mvp.system.accessibility.ScreenTreeSerializer
import com.aura.mvp.system.intents.AppLauncher
import com.aura.mvp.system.intents.AppLaunchResult
import com.aura.mvp.system.vision.ScreenCapture
import com.aura.mvp.system.window.ConserjeAndroidService
import com.aura.mvp.system.window.TouchLockManager
import kotlinx.coroutines.launch
import timber.log.Timber

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Arranca el FAB overlay si el permiso ya está disponible y el servicio no corre
        if (Settings.canDrawOverlays(this) && ConserjeAndroidService.overlay == null) {
            startService(Intent(this, ConserjeAndroidService::class.java))
        }

        setContent {
            AuraTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    // ── Pantalla principal ────────────────────────────────────
                    // El BottomSheet de Conserje se abre desde el FAB del sistema
                    // (ConserjeAndroidService) o desde el botón de debug de aquí.
                    MainScreen()
                }
            }
        }
    }
}

/**
 * Pantalla raíz que decide qué mostrar:
 * - Si hay permiso de overlay y el servicio está activo → pantalla de debug con botón "Abrir Conserje"
 * - Si no hay permiso de overlay → pantalla de configuración para pedir el permiso
 */
@Composable
fun MainScreen() {
    val context = LocalContext.current
    var showConserjeSheet by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Conecta el FAB del sistema con el BottomSheet de Compose
    LaunchedEffect(Unit) {
        ConserjeAndroidService.overlay?.onFabClick = {
            showConserjeSheet = true
        }
    }

    // ── BottomSheet del Conserje ──────────────────────────────────────────────
    if (showConserjeSheet) {
        val touchLock = remember { TouchLockManager(context) }
        val executor = remember { SingleStepExecutor(LLMGateway(BuildConfig.GROQ_API_KEY)) }

        ConserjeBottomSheet(
            onGoalReady = { goal ->
                showConserjeSheet = false

                // Frame 4: activa el bloqueo táctil y el banner de progreso
                val overlay = ConserjeAndroidService.overlay
                overlay?.hideFab()
                overlay?.showProgressBanner("Trabajando en eso...") {
                    // × Cancelar → regresa al BottomSheet
                    touchLock.unlockTouches()
                    overlay.hideProgressBanner()
                    overlay.showFab()
                    showConserjeSheet = true
                }
                touchLock.lockTouches("AURA trabajando... espera un momento")

                scope.launch {
                    executor.executeOneStep(
                        goal = goal,
                        onComplete = { action, success ->
                            // Frame 5: libera el bloqueo y muestra resultado
                            touchLock.unlockTouches()
                            overlay?.hideProgressBanner()
                            overlay?.showFab()

                            val resultMsg = when {
                                !success -> "No pude completar esa acción. Intenta de nuevo."
                                action is AgentAction.RequestClarification -> action.message
                                else -> "¡Listo! Acción completada."
                            }
                            overlay?.showResultBanner(resultMsg)
                        },
                        onError = { reason ->
                            touchLock.unlockTouches()
                            overlay?.hideProgressBanner()
                            overlay?.showFab()
                            overlay?.showResultBanner("Error: $reason")
                        }
                    )
                }
            },
            onDismiss = { showConserjeSheet = false }
        )
    }

    // ── Pantalla de debug (se mantiene) ──────────────────────────────────────
    EtapaZeroTestScreen(
        onOpenConserje = { showConserjeSheet = true }
    )
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EtapaZeroTestScreen(onOpenConserje: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isServiceActive by remember { mutableStateOf(false) }
    var userGoal by remember { mutableStateOf("Abre Ajustes y activa el Wi-Fi") }
    var lastScreenState by remember { mutableStateOf<ScreenState?>(null) }
    var lastActionDecision by remember { mutableStateOf<AgentAction?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var logMessage by remember { mutableStateOf("Listo para probar Etapa 0 y 1.") }
    var showOverlayPermissionDialog by remember { mutableStateOf(false) }

    var showBankModeDialog by remember { mutableStateOf(false) }

    // Periodically check service status
    LaunchedEffect(Unit) {
        while (true) {
            isServiceActive = AuraAccessibilityService.instance != null
            kotlinx.coroutines.delay(1000)
        }
    }

    if (showOverlayPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showOverlayPermissionDialog = false },
            title = { Text("Permiso de Bloqueo de Pantalla", fontWeight = FontWeight.Bold) },
            text = {
                Text("Para proteger tu teléfono con el aura azul mientras AURA navega, Android requiere activar el permiso 'Aparecer sobre otras apps'.\n\nAl tocar 'Abrir Configuración', se abrirá la opción directa de AURA. Solo activa el interruptor y regresa a la app.")
            },
            confirmButton = {
                Button(onClick = {
                    showOverlayPermissionDialog = false
                    val lockManager = TouchLockManager(context)
                    context.startActivity(lockManager.getOverlaySettingsIntent())
                }) {
                    Text("Abrir Configuración")
                }
            },
            dismissButton = {
                TextButton(onClick = { showOverlayPermissionDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (showBankModeDialog) {
        AlertDialog(
            onDismissRequest = { showBankModeDialog = false },
            title = {
                Text(
                    "Modo Banco",
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Las apps de banco (Nu, BBVA, etc.) bloquean el acceso cuando detectan que AURA esta activa, por seguridad.",
                        fontSize = 15.sp
                    )
                    Text(
                        "Para usar tu app de banco sin problemas:",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        "1. Toca el boton de abajo para ir a la configuracion de accesibilidad.\n" +
                        "2. Busca AURA en la lista y DESACTIVALA.\n" +
                        "3. Usa tu app de banco con normalidad.\n" +
                        "4. Cuando termines, regresa aqui y vuelve a activar AURA.",
                        fontSize = 14.sp,
                        color = Color.LightGray
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBankModeDialog = false
                        // Open directly to AURA's entry in Accessibility Settings
                        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0))
                ) {
                    Text("Ir a Ajustes de Accesibilidad", fontSize = 15.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBankModeDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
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

                    // Modo Banco — visible solo cuando el servicio esta activo
                    if (isServiceActive) {
                        HorizontalDivider(color = Color(0xFF2E4A3E))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Modo Banco",
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF90CAF9),
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "Desactiva AURA para usar Nu, BBVA u otro banco",
                                    color = Color.LightGray,
                                    fontSize = 12.sp
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = { showBankModeDialog = true },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color(0xFF90CAF9)
                                )
                            ) {
                                Text("Ir al banco", fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            // ── Botón de acceso directo al Conserje (para debug) ──────────────
            if (onOpenConserje != null) {
                Button(
                    onClick = onOpenConserje,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0))
                ) {
                    Text("🎙️  Abrir Conserje", fontSize = 17.sp, fontWeight = FontWeight.Bold)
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

                                // Auto-resolve coordinates from the element's bounding box
                                val resolvedAction = if (action is AgentAction.TapElement && action.elementId != null) {
                                    val targetNode = lastScreenState?.nodes?.find { it.nodeId == action.elementId }
                                    if (targetNode != null && targetNode.bounds.size == 4) {
                                        val cx = (targetNode.bounds[0] + targetNode.bounds[2]) / 2f
                                        val cy = (targetNode.bounds[1] + targetNode.bounds[3]) / 2f
                                        action.copy(x = cx, y = cy)
                                    } else action
                                } else action

                                lastActionDecision = resolvedAction
                                logMessage = if (resolvedAction != null) {
                                    "Respuesta Groq: ${resolvedAction::class.simpleName}"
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

            // Etapa 1 System Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 3. Execute Decision Button
                Button(
                    modifier = Modifier.weight(1f),
                    enabled = lastActionDecision != null && !isLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                    onClick = {
                        val service = AuraAccessibilityService.instance
                        val action = lastActionDecision ?: run {
                            logMessage = "No hay acción para ejecutar. Toca primero el paso 2."
                            return@Button
                        }
                        when (action) {
                            is AgentAction.DiagnoseAndLaunchApp -> {
                                val launcher = AppLauncher(context)
                                val result = launcher.launchApp(action.appName)
                                logMessage = when (result) {
                                    is AppLaunchResult.Launched -> "Lanzada app por decisión del LLM: ${result.appLabel}"
                                    is AppLaunchResult.RedirectedToStore -> "App '${action.appName}' no instalada. Abriendo Play Store..."
                                    is AppLaunchResult.Failed -> "Error de launcher: ${result.reason}"
                                }
                            }
                            is AgentAction.GoalReached -> {
                                logMessage = "Objetivo cumplido según el LLM: ${action.summary}"
                            }
                            is AgentAction.RequestClarification -> {
                                logMessage = "El LLM pide aclaración: ${action.message}"
                            }
                            is AgentAction.ToggleSystemSetting -> {
                                val settingsManager = com.aura.mvp.system.settings.SystemSettingsManager(context)
                                val success = settingsManager.toggleSetting(action.setting, action.state)
                                val stateStr = if (action.state) "encendida" else "apagada"
                                logMessage = if (success) {
                                    "Ajuste aplicado con éxito: ${action.setting.name} $stateStr"
                                } else {
                                    "Fallo al alternar ajuste: ${action.setting.name}"
                                }
                            }
                            else -> {
                                if (service == null) {
                                    logMessage = "Error: El Servicio de Accesibilidad está INACTIVO. Toca 'Activar' arriba."
                                    return@Button
                                }
                                val success = service.executeAction(action, lastScreenState)
                                logMessage = if (success) {
                                    "Acción ejecutada en pantalla: $action"
                                } else {
                                    "Fallo al ejecutar acción: $action"
                                }
                            }
                        }
                    }
                ) {
                    Text("3. Ejecutar Acción", fontSize = 12.sp)
                }

                // 4. AppLauncher Button
                Button(
                    modifier = Modifier.weight(1f),
                    enabled = !isLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    onClick = {
                        val launcher = AppLauncher(context)
                        val result = launcher.launchApp(userGoal)
                        logMessage = when (result) {
                            is AppLaunchResult.Launched -> "Lanzada app: ${result.appLabel} (${result.packageName})"
                            is AppLaunchResult.RedirectedToStore -> "App no instalada. Abriendo Play Store..."
                            is AppLaunchResult.Failed -> "Error de launcher: ${result.reason}"
                        }
                    }
                ) {
                    Text("Lanzar App", fontSize = 12.sp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 5. TouchLock Test Button (locks screen for 4 seconds)
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val lockManager = TouchLockManager(context)
                        if (!lockManager.hasOverlayPermission()) {
                            showOverlayPermissionDialog = true
                        } else {
                            lockManager.lockTouches("AURA: Prueba de bloqueo táctil (4 seg)...")
                            logMessage = "Pantalla BLOQUEADA por 4 seg con borde Aura. Intenta tocar la pantalla."
                            scope.launch {
                                kotlinx.coroutines.delay(4000)
                                lockManager.unlockTouches()
                                logMessage = "Pantalla DESBLOQUEADA. Control devuelto al usuario."
                            }
                        }
                    }
                ) {
                    Text("Bloqueo Táctil (4s)", fontSize = 11.sp)
                }

                // 6. ScreenCapture Test Button
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    enabled = isServiceActive,
                    onClick = {
                        scope.launch {
                            logMessage = "Tomando captura de pantalla via Accessibility..."
                            val capture = ScreenCapture().captureScreen()
                            logMessage = if (capture != null) {
                                "Captura OK: ${capture.width}x${capture.height} px (base64: ${capture.base64.length / 1024} KB)"
                            } else {
                                "Captura no soportada o error (requiere Android 11+)"
                            }
                        }
                    }
                ) {
                    Text("Captura Vision", fontSize = 11.sp)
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

