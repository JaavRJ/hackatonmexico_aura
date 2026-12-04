package com.aura.mvp.presentation

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.system.settings.AssistantPreferences

/** Textos de la sección «Pantallas más simples» (Fase 4). */
object SimpleModeTexts {
    const val TITLE = "Pantallas más simples"
    const val HOW = "Toca la burbuja de AURA y luego «Ver esta pantalla más simple». AURA te muestra la app con pocas tarjetas grandes; tocas una y AURA hace todo y te dice el resultado."
    const val LEVEL_TITLE = "Qué tan simple"
    const val LIGHT = "Ligero"
    const val LIGHT_HELP = "Ves la app como es y abajo atajos grandes."
    const val CARDS = "Tarjetas"
    const val CARDS_HELP = "AURA tapa la app con tarjetas grandes y te dice en voz alta qué puedes hacer."
    const val GUIDED = "Guiado"
    const val GUIDED_HELP = "Una pregunta a la vez, en voz alta, con 2 o 3 respuestas."
    const val FAMILY_TITLE = "Pedir ayuda a mi familia"
    const val FAMILY_HELP = "Si guardas a un familiar, aparece una tarjeta roja para llamarle con un toque."
    const val FAMILY_NAME = "Nombre (por ejemplo, Laura)"
    const val FAMILY_PHONE = "Teléfono"
    const val FAMILY_SAVE = "Guardar familiar"
    const val FAMILY_DELETE = "Quitar familiar"
    fun familySaved(name: String, phone: String) = "La tarjeta roja llama a $name ($phone)."
    const val PRIVACY = "Para hacerlo, AURA manda el texto de la pantalla a la nube; no funciona en «Solo en el teléfono». En apps de banco, IMSS y SAT solo te lee la pantalla y no toca nada (el texto de esa pantalla también va a la nube)."
}

/** Sección «Pantallas más simples»: cómo abrirlo, el grado («Qué tan simple») y el familiar de la tarjeta roja. */
@Composable
fun SimpleModeSection(prefs: AssistantPreferences, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    var level by remember { mutableStateOf(prefs.simplifyLevel) }
    OutlinedCard(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(SimpleModeTexts.TITLE, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(SimpleModeTexts.HOW, style = MaterialTheme.typography.bodyLarge)
            Text(SimpleModeTexts.LEVEL_TITLE, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            Column(Modifier.selectableGroup()) {
                listOf(
                    Triple(SimplifyLevel.LIGHT, SimpleModeTexts.LIGHT, SimpleModeTexts.LIGHT_HELP),
                    Triple(SimplifyLevel.CARDS, SimpleModeTexts.CARDS, SimpleModeTexts.CARDS_HELP),
                    Triple(SimplifyLevel.GUIDED, SimpleModeTexts.GUIDED, SimpleModeTexts.GUIDED_HELP)
                ).forEach { (value, title, help) ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 68.dp)
                            .selectable(selected = level == value, role = Role.RadioButton, onClick = {
                                level = value
                                prefs.simplifyLevel = value
                            })
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RadioButton(selected = level == value, onClick = null)
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                            Text(help, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
            FamilyContact(prefs)
            Text(SimpleModeTexts.PRIVACY, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun FamilyContact(prefs: AssistantPreferences) {
    val colors = MaterialTheme.colorScheme
    var saved by remember { mutableStateOf(prefs.familyContact) }
    var name by remember { mutableStateOf(saved?.first.orEmpty()) }
    var phone by remember { mutableStateOf(saved?.second.orEmpty()) }
    // Se pide al guardar; si la persona dice que no, la tarjeta abre el marcador con el número listo.
    val callPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val validPhone = phone.count { it.isDigit() } >= PHONE_MIN_DIGITS
    Text(SimpleModeTexts.FAMILY_TITLE, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
    Text(SimpleModeTexts.FAMILY_HELP, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    OutlinedTextField(
        value = name, onValueChange = { name = it.take(40) }, singleLine = true,
        label = { Text(SimpleModeTexts.FAMILY_NAME) }, modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = phone, onValueChange = { phone = it.filter { c -> c.isDigit() || c in "+ -()" }.take(20) }, singleLine = true,
        label = { Text(SimpleModeTexts.FAMILY_PHONE) }, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
    )
    Button(
        onClick = {
            prefs.familyContact = name.trim() to phone.trim()
            saved = prefs.familyContact
            callPermission.launch(Manifest.permission.CALL_PHONE)
        },
        enabled = name.isNotBlank() && validPhone,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)
    ) { Text(SimpleModeTexts.FAMILY_SAVE) }
    saved?.let { (savedName, savedPhone) ->
        Text(SimpleModeTexts.familySaved(savedName, savedPhone), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(
            onClick = {
                prefs.familyContact = null
                saved = null
                name = ""
                phone = ""
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)
        ) { Text(SimpleModeTexts.FAMILY_DELETE) }
    }
}

private const val PHONE_MIN_DIGITS = 7
