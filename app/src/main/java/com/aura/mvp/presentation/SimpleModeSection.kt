package com.aura.mvp.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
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
import androidx.compose.ui.unit.dp
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.system.settings.AssistantPreferences

/** Textos de la sección «Pantallas más simples» (Fase 4). */
object SimpleModeTexts {
    const val TITLE = "Pantallas más simples"
    const val HOW = "Toca la burbuja de AURA y luego «Ver esta pantalla más simple». AURA te muestra la app con pocas tarjetas grandes y hace los toques por ti."
    const val LEVEL_TITLE = "Qué tan simple"
    const val LIGHT = "Ligero"
    const val LIGHT_HELP = "Ves la app como es y abajo 3 atajos grandes."
    const val CARDS = "Tarjetas"
    const val CARDS_HELP = "AURA tapa la app con los datos importantes y de 3 a 5 tarjetas."
    const val GUIDED = "Guiado"
    const val GUIDED_HELP = "Una pregunta a la vez, en voz alta, con 2 o 3 respuestas."
    const val PRIVACY = "Para hacerlo, AURA manda el texto de la pantalla a la nube; no funciona en «Solo en el teléfono» ni en apps de banco."
}

/** Sección «Pantallas más simples»: cómo abrirlo y el grado («Qué tan simple»). */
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
            Text(SimpleModeTexts.PRIVACY, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}
