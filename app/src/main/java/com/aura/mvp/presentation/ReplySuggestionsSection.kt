package com.aura.mvp.presentation

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.aura.mvp.system.notifications.AuraNotificationListener
import com.aura.mvp.system.notifications.ChatNotifications
import com.aura.mvp.system.settings.AssistantPreferences

/** Abre los ajustes del acceso a notificaciones: el detalle de AURA (Android 11+) o, si falla, la lista general. */
private fun openNotificationAccess(context: Context) {
    val flags = Intent.FLAG_ACTIVITY_NEW_TASK
    if (Build.VERSION.SDK_INT >= 30) {
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(context, AuraNotificationListener::class.java).flattenToString()
            ).addFlags(flags)
        if (runCatching { context.startActivity(detail) }.isSuccess) return
    }
    runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(flags)) }
}

/** Sección «Respuestas a tus mensajes»: interruptor, estado del permiso y privacidad. */
@Composable
fun ReplySuggestionsSection(prefs: AssistantPreferences, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var enabled by remember { mutableStateOf(prefs.suggestReplies) }
    var hasAccess by remember { mutableStateOf(ChatNotifications.hasAccess(context)) }

    // Se revalida al volver de los ajustes del sistema.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) hasAccess = ChatNotifications.hasAccess(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val ui = ReplySuggestionsLogic.ui(hasAccess, enabled)

    OutlinedCard(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(ReplySuggestionsTexts.TITLE, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })

            // Etiqueta e interruptor como una sola unidad para TalkBack.
            Row(
                Modifier.fillMaxWidth().heightIn(min = 68.dp).toggleable(
                    value = enabled, role = Role.Switch,
                    onValueChange = { enabled = it; prefs.suggestReplies = it }
                ).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(ReplySuggestionsTexts.SWITCH_LABEL, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = enabled, onCheckedChange = null)
            }
            Text(ui.switchNote, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)

            HorizontalDivider()
            Text(ui.statusLabel, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            ui.explanation?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            ui.removeHelp?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
            if (ui.permissionButtonIsPrimary) {
                Button(onClick = { openNotificationAccess(context) }, modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp)) {
                    Text(ui.permissionButton)
                }
            } else {
                OutlinedButton(onClick = { openNotificationAccess(context) }, modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp)) {
                    Text(ui.permissionButton)
                }
            }

            HorizontalDivider()
            Text(ReplySuggestionsTexts.PRIVACY_TITLE, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            listOf(ReplySuggestionsTexts.PRIVACY_READ, ReplySuggestionsTexts.PRIVACY_WHERE, ReplySuggestionsTexts.PRIVACY_SEND).forEach {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Text(ReplySuggestionsTexts.APPS, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}
