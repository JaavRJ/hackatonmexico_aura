package com.aura.mvp.presentation

import androidx.activity.compose.BackHandler
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.aura.mvp.BuildConfig
import com.aura.mvp.R
import com.aura.mvp.engine.AuraContainer
import com.aura.mvp.payments.PaymentsModule
import com.aura.mvp.presentation.theme.AuraTheme
import com.aura.mvp.system.accessibility.AuraAccessibilityService
import com.aura.mvp.system.window.ConserjeAndroidService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AuraContainer.startPayments()
        setContent { AuraTheme { MainScreen() } }
    }

    override fun onResume() {
        super.onResume()
        if (Settings.canDrawOverlays(this)) {
            startService(Intent(this, ConserjeAndroidService::class.java))
        }
    }
}

@Composable
fun MainScreen() {
    val context = LocalContext.current
    var section by remember { mutableStateOf("inicio") }
    BackHandler(enabled = section != "inicio") { section = "inicio" }
    val rolePrefs = remember { com.aura.mvp.payments.ui.RolePrefs.from(context) }
    var rolConfigured by remember { mutableStateOf(rolePrefs.isConfigured) }
    if (!rolConfigured || section == "rol") {
        BackHandler(enabled = rolConfigured) { section = "inicio" }
        com.aura.mvp.payments.ui.RoleScreen(rolePrefs, onDone = { _, _ -> rolConfigured = true; section = "inicio" })
        return
    }
    val usuarioPagos = PaymentsModule.resolveUsuario(rolePrefs.celular)
    val voicePayment by AuraContainer.paymentsRequests.current.collectAsState()
    voicePayment?.let { req ->
        com.aura.mvp.payments.ui.PaymentsRequestHost(
            request = req,
            api = com.aura.mvp.payments.PaymentsModule.api,
            usuario = usuarioPagos,
            speak = { AuraContainer.voiceOutput.speak(it) },
            onDone = { AuraContainer.paymentsRequests.clear() }
        )
        return
    }
    if (section == "pagar" && rolePrefs.role == com.aura.mvp.payments.ui.Role.TUTOR) {
        TutorEntry(rolePrefs.celular.orEmpty(), onBack = { section = "inicio" })
        return
    }
    if (section == "pagar") {
        com.aura.mvp.payments.ui.PayScreen(
            api = com.aura.mvp.payments.PaymentsModule.api,
            usuario = usuarioPagos,
            speak = { AuraContainer.voiceOutput.speak(it) },
            onClose = { section = "inicio" }
        )
        return
    }
    if (section != "inicio") {
        AssistantOptions(help = section == "ayuda", onBack = { section = "inicio" })
        return
    }
    var accessibilityReady by remember { mutableStateOf(AuraAccessibilityService.instance != null) }
    var overlayReady by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var microphoneReady by remember { mutableStateOf(false) }
    var diagnostics by remember { mutableStateOf<String?>(null) }
    fun openAssistant(goal: String? = null) {
        context.startService(Intent(context, ConserjeAndroidService::class.java).apply {
            action = ConserjeAndroidService.ACTION_OPEN_ASSISTANT
            if (goal != null) putExtra(ConserjeAndroidService.EXTRA_GOAL, goal)
        })
    }
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        microphoneReady = it
        openAssistant() // If denied, the assistant already offers text input.
    }
    LaunchedEffect(Unit) {
        while (true) {
            accessibilityReady = AuraAccessibilityService.instance != null
            overlayReady = Settings.canDrawOverlays(context)
            microphoneReady = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            delay(500L)
        }
    }
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = CircleShape, color = colors.primaryContainer, modifier = Modifier.size(52.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_mic), contentDescription = null, tint = colors.primary, modifier = Modifier.size(28.dp))
                    }
                }
                Column {
                    Text("AURA", style = MaterialTheme.typography.titleLarge)
                    Text("Tu ayuda, siempre cerca", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
            com.aura.mvp.payments.ui.PayButton(onClick = { section = "pagar" })
            Box(
                modifier = Modifier.fillMaxWidth().background(
                    Brush.verticalGradient(listOf(colors.primaryContainer, colors.secondaryContainer)), RoundedCornerShape(28.dp)
                ).padding(24.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Tu teléfono,\na tu ritmo.", style = MaterialTheme.typography.headlineLarge, color = colors.onPrimaryContainer)
                    Text("Dime qué necesitas. Te ayudo a abrir tus aplicaciones y encontrar lo que buscas.",
                        style = MaterialTheme.typography.bodyLarge, color = colors.onPrimaryContainer)
                    Button(
                        onClick = {
                            if (microphoneReady) openAssistant()
                            else microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        enabled = accessibilityReady && overlayReady,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp),
                        shape = RoundedCornerShape(20.dp), contentPadding = PaddingValues(16.dp)
                    ) {
                        Icon(painterResource(R.drawable.ic_mic), contentDescription = null, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Hablar con AURA", style = MaterialTheme.typography.labelLarge)
                    }
                    Text("También puedes escribir tu petición.", style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (accessibilityReady && overlayReady) "Todo listo para ayudarte" else "Prepara AURA en dos pasos",
                    style = MaterialTheme.typography.titleMedium)
                SetupCard("1", "Ayuda en tus aplicaciones", "Permite que AURA lea los botones y navegue contigo.",
                    accessibilityReady, "Activar ayuda") {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                SetupCard("2", "Botón flotante", "Accede a AURA mientras usas otras aplicaciones.",
                    overlayReady, "Activar botón") {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Puedes decirme…", style = MaterialTheme.typography.titleMedium)
                listOf("Abre WhatsApp", "Busca videos de cocina en YouTube", "Enciende la linterna").forEach { example ->
                    OutlinedButton(onClick = { openAssistant(example) }, enabled = accessibilityReady && overlayReady,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp), shape = RoundedCornerShape(18.dp)) {
                        Text(example, modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            LocalModelSection(AuraContainer.localModelManager, AuraContainer.assistantPreferences)
            ReplySuggestionsSection(AuraContainer.assistantPreferences)
            SimpleModeSection(AuraContainer.assistantPreferences)
            OutlinedButton(onClick = { section = "rol" }, modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp)) {
                Text("Rol y celular de AURA Pay")
            }
            OutlinedButton(onClick = { section = "configuracion" }, modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp)) {
                Text("Configurar AURA")
            }
            OutlinedButton(onClick = { section = "ayuda" }, modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp)) {
                Text("Ayuda y cómo usar AURA")
            }
            Text("Cuando AURA esté trabajando, puedes tocar Cancelar para recuperar el control.",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Text("Si tu app de banco pide desactivar AURA, puedes hacerlo en Administrar Ayuda en tus aplicaciones y volver a activarla al terminar.",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp)) {
                Text("Administrar Ayuda en tus aplicaciones")
            }
            if (BuildConfig.DEBUG) {
                TextButton(onClick = {
                    val state = AuraAccessibilityService.instance?.captureScreenState()
                    diagnostics = if (state == null) "Servicio de accesibilidad inactivo."
                    else "Aplicación: ${state.activePackage ?: "sin pantalla externa"}\nElementos: ${state.nodes.size}\n" +
                        state.nodes.joinToString("\n") { "${it.nodeId}: ${it.text ?: it.contentDescription ?: it.className}" }
                }, modifier = Modifier.heightIn(min = 64.dp)) { Text("Diagnóstico de desarrollo") }
                diagnostics?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun SetupCard(number: String, title: String, description: String, ready: Boolean, action: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    OutlinedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(color = if (ready) colors.secondaryContainer else colors.surfaceVariant, shape = CircleShape) {
                    Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        if (ready) Icon(painterResource(R.drawable.ic_check), contentDescription = "Listo", modifier = Modifier.size(22.dp))
                        else Text(number, fontWeight = FontWeight.Bold)
                    }
                }
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            }
            Text(description, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (ready) Text("Activado", color = colors.secondary, fontWeight = FontWeight.SemiBold)
            else Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) { Text(action) }
        }
    }
}

/** Tutor: pide el celular de la persona supervisada, busca su vínculo en el círculo y abre [com.aura.mvp.payments.ui.TutorScreen]. */
@Composable
private fun TutorEntry(tutorCelular: String, onBack: () -> Unit) {
    BackHandler { onBack() }
    var supervisado by remember { mutableStateOf("") }
    var vinculo by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val client = remember { com.aura.mvp.payments.ui.HttpTutorClient(BuildConfig.PAY_BASE_URL) }
    val v = vinculo
    if (v != null) {
        com.aura.mvp.payments.ui.TutorScreen(client, v, tutorCelular)
        return
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("¿A quién supervisas?", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = supervisado, onValueChange = { supervisado = it; error = null }, singleLine = true,
            label = { Text("Celular de la persona (10 dígitos)") }, modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            enabled = !loading,
            onClick = {
                val u = com.aura.mvp.payments.ui.RolePrefs.normalizeCelular(supervisado)
                if (u == null) { error = "Escribe un celular de 10 dígitos."; return@Button }
                loading = true
                scope.launch {
                    try {
                        val r = PaymentsModule.api.circle(u)
                        val id = PaymentsModule.vinculoDe(r.respaldos, tutorCelular)
                        if (id == null) error = "Tu celular no está en el círculo de esa persona." else vinculo = id
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e
                    } catch (_: Exception) { error = "No se pudo consultar el círculo. Intenta de nuevo." }
                    loading = false
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text("Continuar") }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Volver") }
    }
}
