package com.aura.mvp.presentation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.StatFs
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.aura.mvp.engine.contracts.LocalModelManager
import com.aura.mvp.engine.contracts.ModelPreference
import com.aura.mvp.system.settings.AssistantPreferences

private fun freeBytes(context: Context): Long = try {
    StatFs((context.getExternalFilesDir(null) ?: context.filesDir).path).availableBytes
} catch (_: Exception) {
    0L
}

/** Sección «Usar AURA sin internet»: descarga, estado y borrado del ayudante, y dónde se entienden las peticiones. */
@Composable
fun LocalModelSection(manager: LocalModelManager, prefs: AssistantPreferences, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val status by manager.status.collectAsState()
    val ui = LocalModelLogic.ui(status, manager.spec.sizeBytes)
    var preference by remember { mutableStateOf(prefs.modelPreference) }
    var wifiOnly by remember { mutableStateOf(prefs.wifiOnlyDownload) }
    var confirmingDownload by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    fun begin() {
        confirmingDownload = false
        manager.startDownload(wifiOnly)
    }
    // Si la persona niega las notificaciones, la descarga empieza igual.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { begin() }
    fun requestStart() {
        val needsPermission = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else begin()
    }

    val localOnlyEnabled = LocalModelLogic.canChooseLocalOnly(status)
    val sizeText = LocalModelLogic.formatSize(manager.spec.sizeBytes)

    OutlinedCard(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(LocalModelTexts.TITLE, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(LocalModelTexts.EXPLANATION, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)

            // Región viva educada: solo el texto de estado (cambia cada 10 % al descargar).
            Text(ui.label, style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            ui.progress?.let { fraction ->
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
                        contentDescription = LocalModelTexts.PROGRESS_DESCRIPTION
                        progressBarRangeInfo = ProgressBarRangeInfo(ui.progressStep ?: fraction, 0f..1f)
                    }
                )
            }
            ui.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }

            if (ui.canDownload && !confirmingDownload) {
                Button(onClick = { confirmingDownload = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
                    Text(LocalModelTexts.DOWNLOAD)
                }
            }
            if (ui.canDownload && confirmingDownload) {
                val free = remember { freeBytes(context) }
                val enough = LocalModelLogic.hasEnoughSpace(free, manager.spec.sizeBytes)
                Text(
                    if (enough) LocalModelTexts.freeSpace(LocalModelLogic.formatSize(free))
                    else LocalModelTexts.notEnoughSpace(LocalModelLogic.formatSize(free), sizeText),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (enough) colors.onSurfaceVariant else colors.error
                )
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                        value = wifiOnly, role = Role.Checkbox,
                        onValueChange = { wifiOnly = it; prefs.wifiOnlyDownload = it }
                    ).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Checkbox(checked = wifiOnly, onCheckedChange = null)
                    Text(LocalModelTexts.WIFI_ONLY, style = MaterialTheme.typography.bodyLarge)
                }
                Button(onClick = { requestStart() }, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
                    Text(LocalModelTexts.START_DOWNLOAD)
                }
                OutlinedButton(onClick = { confirmingDownload = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(LocalModelTexts.NOT_NOW)
                }
            }
            if (ui.canRetry) {
                Button(onClick = { manager.startDownload(wifiOnly) }, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
                    Text(LocalModelTexts.RETRY)
                }
            }
            if (ui.canCancel) {
                OutlinedButton(onClick = { manager.cancelDownload() }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(LocalModelTexts.CANCEL)
                }
            }
            if (ui.canDelete) {
                OutlinedButton(onClick = { confirmingDelete = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(LocalModelTexts.DELETE)
                }
            }

            HorizontalDivider()
            Text(LocalModelTexts.CHOICE_TITLE, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            ChoiceRow(LocalModelTexts.CLOUD_AND_PHONE, LocalModelTexts.CLOUD_AND_PHONE_HELP, null,
                selected = preference == ModelPreference.LOCAL_AND_CLOUD, enabled = true) {
                preference = ModelPreference.LOCAL_AND_CLOUD; prefs.modelPreference = preference
            }
            ChoiceRow(LocalModelTexts.PHONE_ONLY, LocalModelTexts.PHONE_ONLY_HELP,
                if (localOnlyEnabled) null else LocalModelTexts.PHONE_ONLY_REASON,
                selected = preference == ModelPreference.LOCAL_ONLY, enabled = localOnlyEnabled) {
                preference = ModelPreference.LOCAL_ONLY; prefs.modelPreference = preference
            }
            notice?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
    }

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(LocalModelTexts.DELETE_TITLE) },
            text = { Text(LocalModelTexts.deleteBody(sizeText)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingDelete = false
                    manager.deleteModel()
                    if (preference == ModelPreference.LOCAL_ONLY) {
                        preference = ModelPreference.LOCAL_AND_CLOUD
                        prefs.modelPreference = preference
                        notice = LocalModelTexts.REVERTED
                    }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text(LocalModelTexts.DELETE_CONFIRM) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(LocalModelTexts.CANCEL)
                }
            }
        )
    }
}

@Composable
private fun ChoiceRow(title: String, help: String, reason: String?, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) colors.onSurface else colors.onSurfaceVariant)
            Text(help, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            // La razón se lee junto con la opción (el selectable une su contenido) y usa un color con contraste normal.
            reason?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface) }
        }
    }
}
