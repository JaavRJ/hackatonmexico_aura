package com.aura.mvp.payments.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Primera vez (o ajustes): elegir rol y escribir el celular. [onDone] se llama tras guardar. */
@Composable
fun RoleScreen(prefs: RolePrefs, onDone: (Role, String) -> Unit, modifier: Modifier = Modifier) {
    var role by remember { mutableStateOf(prefs.role) }
    var celular by remember { mutableStateOf(prefs.celular.orEmpty()) }
    var error by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("¿Cómo vas a usar AURA Pay?")
        RoleButton("Voy a pagar", role == Role.PAGADOR) { role = Role.PAGADOR }
        RoleButton("Soy tutor", role == Role.TUTOR) { role = Role.TUTOR }
        OutlinedTextField(
            value = celular,
            onValueChange = { celular = it; error = false },
            label = { Text("Celular (10 dígitos)") },
            isError = error,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
        )
        if (error) Text("Escribe un celular de 10 dígitos.")
        Button(
            onClick = {
                val r = role
                val c = RolePrefs.normalizeCelular(celular)
                if (r == null || c == null) error = true
                else if (prefs.save(r, c)) onDone(r, c)
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text("Continuar") }
    }
}

@Composable
private fun RoleButton(text: String, selected: Boolean, onClick: () -> Unit) {
    val m = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    if (selected) Button(onClick, m) { Text(text) } else OutlinedButton(onClick, m) { Text(text) }
}
