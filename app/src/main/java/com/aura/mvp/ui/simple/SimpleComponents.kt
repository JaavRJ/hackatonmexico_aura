package com.aura.mvp.ui.simple

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.mvp.R
import com.aura.mvp.engine.contracts.SimpleDatum
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.modes.simple.SimplePresentation
import com.aura.mvp.modes.simple.SimpleTexts
import com.aura.mvp.presentation.theme.AuraPalette

// Catálogo fijo del modo Simple (T-42, PLAN §3 punto 3): mismos tamaños, tipografía y colores en todas
// las apps. Tarjetas de al menos 72 dp, texto de 22 sp o más y el color solo de AuraPalette.

/** Alto mínimo de cualquier tarjeta o botón del modo Simple. */
val SIMPLE_MIN_TOUCH = 72.dp

private val CARD_SHAPE = RoundedCornerShape(18.dp)

/**
 * Texto que nunca parte palabras. Calcula la letra ANTES de dibujar (con [rememberTextMeasurer] y el ancho
 * disponible): baja de 1 en 1 sp hasta [minSp] mientras una línea corte a media palabra o no quepa en
 * [maxLines]. Así no hay parpadeo ni saltos de alto.
 */
@Composable
fun FitText(
    text: String,
    color: Color,
    startSp: Float,
    modifier: Modifier = Modifier,
    minSp: Float = 18f,
    maxLines: Int = Int.MAX_VALUE,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null
) {
    val measurer = rememberTextMeasurer()
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier) {
        val widthPx = constraints.maxWidth
        val bounded = constraints.hasBoundedWidth
        val size = remember(text, widthPx, fontScale, startSp, minSp, maxLines, fontWeight) {
            if (!bounded) startSp else {
                var s = startSp
                while (s > minSp) {
                    val r = measurer.measure(
                        text, TextStyle(fontSize = s.sp, lineHeight = (s * 1.3f).sp, fontWeight = fontWeight),
                        overflow = TextOverflow.Ellipsis, maxLines = maxLines, constraints = Constraints(maxWidth = widthPx)
                    )
                    val ends = (0 until r.lineCount - 1).map { r.getLineEnd(it, visibleEnd = false) }
                    if (!r.didOverflowHeight && !r.didOverflowWidth && !SimplePresentation.splitsWord(text, ends)) break
                    s -= 1f
                }
                maxOf(s, minSp)
            }
        }
        Text(
            text, color = color, fontSize = size.sp, lineHeight = (size * 1.3f).sp, fontWeight = fontWeight,
            textAlign = textAlign, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
            modifier = if (textAlign == TextAlign.Center) Modifier.fillMaxWidth() else Modifier
        )
    }
}

/** «Tu saldo» / «$4,820». Compacto: etiqueta chica y valor de hasta 2 líneas con elipsis. TalkBack lo lee como una frase. */
@Composable
fun DatoGrande(datum: SimpleDatum, scheme: AuraPalette.Scheme, modifier: Modifier = Modifier, compact: Boolean = true) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(CARD_SHAPE)
            .background(Color(scheme.surfaceVariant))
            .padding(horizontal = 16.dp, vertical = if (compact) 8.dp else 12.dp)
            .clearAndSetSemantics { contentDescription = "${datum.label}: ${datum.value}" }
    ) {
        Text(
            datum.label, color = Color(scheme.onSurfaceVariant), fontSize = if (compact) 15.sp else 18.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Text(
            datum.value, color = Color(scheme.onSurface), fontSize = if (compact) 22.sp else 28.sp,
            fontWeight = FontWeight.Bold, lineHeight = if (compact) 28.sp else 36.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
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
        FitText(
            text, Color(scheme.onPrimaryContainer), startSp = 22f, maxLines = 3,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center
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
            FitText(
                text, Color(scheme.onSurface), startSp = 22f, maxLines = 3,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center
            )
            FitText(
                "⚠ ${SimpleTexts.SENSITIVE_NOTE}", Color(scheme.onSurfaceVariant), startSp = 18f, minSp = 16f,
                maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp)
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

/** Grado Guiado: una pregunta grande y 2 o 3 respuestas grandes. El micrófono y la salida los fija la pantalla abajo. */
@Composable
fun PreguntaGuiada(
    question: String,
    options: List<SimpleOption>,
    scheme: AuraPalette.Scheme,
    onOption: (SimpleOption) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            question, color = Color(scheme.onSurface), fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 38.sp,
            modifier = Modifier.padding(bottom = 6.dp).semantics { heading() }
        )
        options.forEach { option ->
            TarjetaOpcion(option, scheme, Modifier.fillMaxWidth().heightIn(min = 96.dp)) { onOption(option) }
        }
    }
}

/** Contenedor de la barra de abajo del grado Ligero: la app de arriba sigue visible y usable. */
@Composable
private fun BarraBase(scheme: AuraPalette.Scheme, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    Column(
        modifier
            .fillMaxWidth()
            .background(Color(AuraPalette.withAlpha(scheme.surface, 245)), shape)
            .border(1.dp, Color(scheme.outline), shape)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content
    )
}

/** Indicador pequeño de «Preparando…» (el texto lo lee TalkBack como aviso amable). */
@Composable
private fun IndicadorPreparando(scheme: AuraPalette.Scheme, text: String) {
    // Sin región viva: el anuncio de «Preparando…» ya lo hace la ventana.
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(Modifier.size(22.dp), color = Color(scheme.primary), strokeWidth = 3.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, color = Color(scheme.onSurfaceVariant), fontSize = 18.sp)
    }
}

/**
 * Grado Ligero: atajos encima de la app (3 o 2 columnas según el largo de las palabras) y la salida.
 * Con [busy] la barra se queda a la vista, apagada y con un indicador, mientras se prepara la siguiente.
 */
@Composable
fun BarraAtajos(
    options: List<SimpleOption>,
    scheme: AuraPalette.Scheme,
    onOption: (SimpleOption) -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = SimplePresentation.lightColumns(options, maxWidth.value, LocalDensity.current.fontScale)
        BarraBase(scheme) {
            if (busy) IndicadorPreparando(scheme, SimpleTexts.PREPARING_SHORT)
            Column(
                // Apagadas: TalkBack ni las lee ni se pueden tocar mientras se prepara la nueva.
                Modifier.alpha(if (busy) 0.5f else 1f).then(if (busy) Modifier.clearAndSetSemantics { } else Modifier),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                options.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { option ->
                            TarjetaOpcion(option, scheme, Modifier.weight(1f)) { if (!busy) onOption(option) }
                        }
                    }
                }
            }
            BotonSecundario(SimpleTexts.EXIT, scheme, Modifier.fillMaxWidth(), onExit)
        }
    }
}

/** Ligero, preparando sin barra previa: indicador y salida, pequeño; la app de arriba sigue a la vista. */
@Composable
fun BarraPreparando(scheme: AuraPalette.Scheme, onExit: () -> Unit, modifier: Modifier = Modifier) {
    BarraBase(scheme, modifier) {
        IndicadorPreparando(scheme, SimpleTexts.PREPARING_SHORT)
        BotonSecundario(SimpleTexts.EXIT, scheme, Modifier.fillMaxWidth(), onExit)
    }
}

/** Ligero, «no se pudo»: el motivo, el micrófono y la salida en la barra de abajo. */
@Composable
fun BarraNoDisponible(reason: String, scheme: AuraPalette.Scheme, onVoice: () -> Unit, onExit: () -> Unit, modifier: Modifier = Modifier) {
    BarraBase(scheme, modifier) {
        Text(
            reason, color = Color(scheme.onSurface), fontSize = 20.sp, lineHeight = 26.sp,
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
        )
        BotonVoz(scheme, Modifier.fillMaxWidth(), onVoice)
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
    PreguntaGuiada("¿Quieres ver tu saldo o pagar algo?", previewOptions, AuraPalette.Light, {})

@Preview(name = "BarraAtajos", widthDp = 400)
@Composable
private fun BarraAtajosPreview() = BarraAtajos(previewOptions, AuraPalette.Light, {}, {})

@Preview(name = "BarraAtajos palabras largas", widthDp = 360)
@Composable
private fun BarraAtajosLargasPreview() = BarraAtajos(
    listOf("Chats", "Notificaciones", "Comentarios").map { SimpleOption(it, nodeId = it) }, AuraPalette.Light, {}, {}
)
