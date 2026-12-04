package com.aura.mvp.ui.simple

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.mvp.R
import com.aura.mvp.engine.contracts.SimpleDatum
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.modes.simple.SimpleTexts
import com.aura.mvp.presentation.theme.AuraPalette

// Catálogo fijo del modo Simple (T-42, PLAN §3 punto 3): mismos tamaños, tipografía y colores en todas
// las apps. Tarjetas de al menos 72 dp, texto de 22 sp o más y el color solo de AuraPalette.

/** Alto mínimo de cualquier tarjeta o botón del modo Simple. */
val SIMPLE_MIN_TOUCH = 72.dp

private val CARD_SHAPE = RoundedCornerShape(18.dp)

/** Con letra muy grande, las filas se apilan. */
@Composable
internal fun bigFont(): Boolean = LocalDensity.current.fontScale > 1.3f

/** «Tu saldo» / «$4,820» en grande. TalkBack lo lee como una sola frase. */
@Composable
fun DatoGrande(datum: SimpleDatum, scheme: AuraPalette.Scheme, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(CARD_SHAPE)
            .background(Color(scheme.surfaceVariant))
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .clearAndSetSemantics { contentDescription = "${datum.label}: ${datum.value}" }
    ) {
        Text(datum.label, color = Color(scheme.onSurfaceVariant), fontSize = 20.sp)
        Text(datum.value, color = Color(scheme.onSurface), fontSize = 34.sp, fontWeight = FontWeight.Bold, lineHeight = 42.sp)
    }
}

/** Tarjeta de una acción normal. */
@Composable
fun TarjetaAccion(text: String, scheme: AuraPalette.Scheme, modifier: Modifier = Modifier, onClick: () -> Unit) {
    CardBase(
        modifier = modifier,
        background = scheme.primaryContainer, border = scheme.primary,
        description = text, onClick = onClick
    ) {
        Text(
            text, color = Color(scheme.onPrimaryContainer), fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, lineHeight = 30.sp
        )
    }
}

/** Tarjeta de una acción sensible (dinero, borrar, cerrar sesión): avisa que se pedirá confirmar. */
@Composable
fun TarjetaSensible(text: String, scheme: AuraPalette.Scheme, modifier: Modifier = Modifier, onClick: () -> Unit) {
    CardBase(
        modifier = modifier,
        background = scheme.surface, border = AuraPalette.CANCEL,
        description = SimpleTexts.sensitiveDescription(text), onClick = onClick
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text, color = Color(scheme.onSurface), fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, lineHeight = 30.sp
            )
            Text(
                "⚠ ${SimpleTexts.SENSITIVE_NOTE}", color = Color(scheme.onSurfaceVariant), fontSize = 18.sp,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

/** La tarjeta que toca según [SimpleOption.sensitive]. */
@Composable
fun TarjetaOpcion(option: SimpleOption, scheme: AuraPalette.Scheme, modifier: Modifier = Modifier, onClick: () -> Unit) {
    if (option.sensitive) TarjetaSensible(option.text, scheme, modifier, onClick)
    else TarjetaAccion(option.text, scheme, modifier, onClick)
}

/** Grado Guiado: una pregunta grande, 2 o 3 respuestas y el micrófono. */
@Composable
fun PreguntaGuiada(
    question: String,
    options: List<SimpleOption>,
    scheme: AuraPalette.Scheme,
    onOption: (SimpleOption) -> Unit,
    onVoice: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            question, color = Color(scheme.onSurface), fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp,
            modifier = Modifier.semantics { heading() }
        )
        options.forEach { option -> TarjetaOpcion(option, scheme, Modifier.fillMaxWidth()) { onOption(option) } }
        BotonVoz(scheme, Modifier.fillMaxWidth(), onVoice)
    }
}

/** Grado Ligero: 3 atajos encima de la app y la salida. */
@Composable
fun BarraAtajos(
    options: List<SimpleOption>,
    scheme: AuraPalette.Scheme,
    onOption: (SimpleOption) -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    Column(
        modifier
            .fillMaxWidth()
            .background(Color(AuraPalette.withAlpha(scheme.surface, 245)), shape)
            .border(1.dp, Color(scheme.outline), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (bigFont()) {
            options.forEach { option -> TarjetaOpcion(option, scheme, Modifier.fillMaxWidth()) { onOption(option) } }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option -> TarjetaOpcion(option, scheme, Modifier.weight(1f)) { onOption(option) } }
            }
        }
        BotonSecundario(SimpleTexts.EXIT, scheme, Modifier.fillMaxWidth(), onExit)
    }
}

/** «Decirlo con mi voz». */
@Composable
fun BotonVoz(scheme: AuraPalette.Scheme, modifier: Modifier = Modifier, onClick: () -> Unit) {
    CardBase(modifier = modifier, background = scheme.surface, border = scheme.primary, description = SimpleTexts.VOICE, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painterResource(R.drawable.ic_mic), contentDescription = null, modifier = Modifier.size(30.dp),
                colorFilter = ColorFilter.tint(Color(scheme.primary))
            )
            Spacer(Modifier.width(10.dp))
            Text(SimpleTexts.VOICE, color = Color(scheme.onSurface), fontSize = 22.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** Botón de bajo énfasis («Ver la app como es»). */
@Composable
fun BotonSecundario(text: String, scheme: AuraPalette.Scheme, modifier: Modifier = Modifier, onClick: () -> Unit) {
    CardBase(modifier = modifier, background = scheme.surface, border = scheme.outline, description = text, onClick = onClick) {
        Text(text, color = Color(scheme.onSurface), fontSize = 20.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun CardBase(
    modifier: Modifier,
    background: Int,
    border: Int,
    description: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Row(
        modifier
            .heightIn(min = SIMPLE_MIN_TOUCH)
            .clip(CARD_SHAPE)
            .background(Color(background))
            .border(2.dp, Color(border), CARD_SHAPE)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        // Lo visible no se lee por separado: TalkBack dice solo [description] y «botón».
        Box(Modifier.clearAndSetSemantics { }, contentAlignment = Alignment.Center) { content() }
    }
}

// ── Vistas previas ─────────────────────────────────────────────────────────

private val previewOptions = listOf(
    SimpleOption("Pagar un servicio", nodeId = "n3"),
    SimpleOption("Enviar dinero", nodeId = "n4", sensitive = true),
    SimpleOption("Hablar con el banco", nodeId = "n5")
)

@Preview(name = "DatoGrande", widthDp = 360)
@Composable
private fun DatoGrandePreview() = DatoGrande(SimpleDatum("Tu saldo", "$4,820"), AuraPalette.Light)

@Preview(name = "TarjetaAccion", widthDp = 360)
@Composable
private fun TarjetaAccionPreview() = TarjetaAccion("Pagar un servicio", AuraPalette.Light, Modifier.fillMaxWidth()) {}

@Preview(name = "TarjetaSensible (oscuro)", widthDp = 360, backgroundColor = 0xFF111B2A, showBackground = true)
@Composable
private fun TarjetaSensiblePreview() = TarjetaSensible("Enviar dinero", AuraPalette.Dark, Modifier.fillMaxWidth()) {}

@Preview(name = "PreguntaGuiada (letra 2.0)", widthDp = 360, fontScale = 2f, showBackground = true)
@Composable
private fun PreguntaGuiadaPreview() =
    PreguntaGuiada("¿Quieres ver tu saldo o pagar algo?", previewOptions, AuraPalette.Light, {}, {})

@Preview(name = "BarraAtajos", widthDp = 400)
@Composable
private fun BarraAtajosPreview() = BarraAtajos(previewOptions, AuraPalette.Light, {}, {})
