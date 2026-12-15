package com.aura.mvp.ui.simple

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.annotation.DrawableRes
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.mvp.engine.contracts.SimpleDatum
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.simple.SimpleIcons
import com.aura.mvp.modes.simple.SimplePresentation
import com.aura.mvp.modes.simple.SimpleTexts

// Catálogo fijo del modo Simple (T-42), con el aspecto del demo «AURA Simple»: fondo crema, tarjetas
// blancas con borde negro grueso, ícono a la izquierda, globo de voz negro y la tarjeta roja de ayuda.
// Mismo aspecto en todas las apps: la persona aprende una sola interfaz. Tarjetas de al menos 72 dp.

/** Colores del modo Simple. Alto contraste en claro y en oscuro. */
data class SimpleColors(
    val background: Color,
    val card: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val accent: Color,
    val onAccent: Color,
    val help: Color,
    val bubble: Color,
    val onBubble: Color,
    val pressed: Color,
    val onPressed: Color,
    val scrim: Color
) {
    companion object {
        val Light = SimpleColors(
            background = Color(0xFFFDFCF8), card = Color.White, ink = Color(0xFF111111), muted = Color(0xFF555555),
            line = Color(0xFF111111), accent = Color(0xFF7A1F45), onAccent = Color.White, help = Color(0xFFC4152F),
            bubble = Color(0xFF111111), onBubble = Color.White, pressed = Color(0xFFFFD23F), onPressed = Color(0xFF111111),
            scrim = Color(0x8C000000)
        )
        val Dark = SimpleColors(
            background = Color(0xFF14161B), card = Color(0xFF1D2027), ink = Color(0xFFEEF0F4), muted = Color(0xFFA3AAB6),
            line = Color(0xFFEEF0F4), accent = Color(0xFFE48AB2), onAccent = Color(0xFF1A0D13), help = Color(0xFFFF6B7D),
            bubble = Color(0xFFEEF0F4), onBubble = Color(0xFF14161B), pressed = Color(0xFFFFD23F), onPressed = Color(0xFF111111),
            scrim = Color(0xB3000000)
        )
    }
}

/** Alto mínimo de cualquier tarjeta o botón del modo Simple. */
val SIMPLE_MIN_TOUCH = 72.dp

private val CARD_SHAPE = RoundedCornerShape(18.dp)
private val CARD_BORDER = 3.dp

/** Con letra muy grande, las filas se apilan. */
@Composable
internal fun bigFont(): Boolean = LocalDensity.current.fontScale > 1.3f

/** Ícono dibujado con el color del texto (el mismo set vectorial en todo el modo Simple). */
@Composable
internal fun IconoSimple(@DrawableRes icon: Int, tint: Color, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = modifier.size(size))
}

/** Ícono de la app + «Tu banco», con la insignia AURA a la derecha. */
@Composable
fun Encabezado(@DrawableRes icon: Int, title: String, colors: SimpleColors, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically) {
            IconoSimple(icon, colors.ink, 30.dp, Modifier.padding(end = 10.dp))
            Text(title, color = colors.ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp)
        }
        Text(
            SimpleTexts.BADGE, color = colors.onAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier
                .padding(start = 8.dp)
                .clip(RoundedCornerShape(50))
                .background(colors.accent)
                .padding(horizontal = 10.dp, vertical = 4.dp)
                .clearAndSetSemantics { }
        )
    }
}

/** Globo negro con lo que AURA dice en voz alta (ícono de bocina; con [warn], el de aviso). */
@Composable
fun GloboVoz(text: String, colors: SimpleColors, modifier: Modifier = Modifier, warn: Boolean = false) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(colors.bubble)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconoSimple(if (warn) SimpleIcons.WARN else SimpleIcons.CATALOG.getValue("volumen"), colors.onBubble, 24.dp, Modifier.clearAndSetSemantics { })
        Text(text, color = colors.onBubble, fontSize = 20.sp, lineHeight = 27.sp, modifier = Modifier.padding(start = 10.dp))
    }
}

/** «Tienes en tu cuenta» / «$4,820» en grande. TalkBack lo lee como una sola frase. */
@Composable
fun DatoGrande(datum: SimpleDatum, colors: SimpleColors, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(colors.card)
            .border(CARD_BORDER, colors.line, RoundedCornerShape(22.dp))
            .padding(horizontal = 16.dp, vertical = 20.dp)
            .clearAndSetSemantics { contentDescription = "${datum.label}: ${datum.value}" },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(datum.label, color = colors.ink, fontSize = 20.sp, textAlign = TextAlign.Center)
        Text(
            datum.value, color = colors.ink, fontSize = 44.sp, fontWeight = FontWeight.Bold, lineHeight = 50.sp,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp)
        )
    }
}

/** Una tarjeta: ícono, texto en palabras cotidianas y, si es sensible, «(te pido confirmar)». */
@Composable
fun TarjetaOpcion(
    option: SimpleOption,
    colors: SimpleColors,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    onClick: () -> Unit
) {
    CardBase(
        colors = colors, border = colors.line, description = SimplePresentation.optionDescription(option, readOnly),
        modifier = modifier, onClick = onClick
    ) { content ->
        IconoSimple(SimpleIcons.optionIcon(option.icon), content, 32.dp)
        Column(Modifier.padding(start = 12.dp)) {
            Text(option.text, color = content, fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 27.sp)
            if (option.sensitive && !readOnly) {
                Text("(${SimpleTexts.SENSITIVE_NOTE})", color = content, fontSize = 16.sp, fontStyle = FontStyle.Italic)
            }
        }
    }
}

/** Tarjeta roja: llamar al familiar guardado. */
@Composable
fun TarjetaAyuda(name: String, colors: SimpleColors, modifier: Modifier = Modifier, onClick: () -> Unit) {
    CardBase(
        colors = colors, border = colors.help, description = "${SimpleTexts.HELP}. ${SimpleTexts.helpDescription(name)}",
        modifier = modifier, contentColor = colors.help, onClick = onClick
    ) { content ->
        IconoSimple(SimpleIcons.HELP, content, 32.dp)
        Column(Modifier.padding(start = 12.dp)) {
            Text(SimpleTexts.HELP, color = content, fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 27.sp)
            Text(SimpleTexts.helpDescription(name), color = content, fontSize = 16.sp)
        }
    }
}

/** «Decirlo con mi voz» (con ícono de micrófono): borde más delgado para no confundirse con una tarjeta de la app. */
@Composable
fun BotonVoz(colors: SimpleColors, modifier: Modifier = Modifier, onClick: () -> Unit) {
    CardBase(
        colors = colors, border = colors.muted, borderWidth = 2.dp, description = SimpleTexts.VOICE,
        modifier = modifier, onClick = onClick
    ) { content ->
        IconoSimple(SimpleIcons.CATALOG.getValue("hablar"), content, 30.dp)
        Text(
            SimpleTexts.VOICE, color = content, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}

/** Botón negro lleno («Regresar» con su flecha, «Sí, continuar»). */
@Composable
fun BotonPrincipal(
    text: String,
    colors: SimpleColors,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    onClick: () -> Unit
) {
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = SIMPLE_MIN_TOUCH)
            .clip(CARD_SHAPE)
            .background(colors.ink)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            icon?.let { IconoSimple(it, colors.background, 26.dp, Modifier.padding(end = 10.dp)) }
            Text(text, color = colors.background, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
    }
}

/** Botón con borde («No, regresar»). */
@Composable
fun BotonSecundario(text: String, colors: SimpleColors, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = SIMPLE_MIN_TOUCH)
            .clip(CARD_SHAPE)
            .background(colors.card)
            .border(CARD_BORDER, colors.line, CARD_SHAPE)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = colors.ink, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

/** «Ver la app normal», subrayado y abajo, como en el demo. Área de toque de 56 dp. */
@Composable
fun EnlaceSalir(colors: SimpleColors, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            SimpleTexts.EXIT, color = colors.muted, fontSize = 18.sp, textDecoration = TextDecoration.Underline,
            textAlign = TextAlign.Center
        )
    }
}

/** Hoja inferior de confirmación de una tarjeta sensible («Esto mueve tu dinero», con ícono de aviso). */
@Composable
fun HojaConfirmacion(option: SimpleOption, colors: SimpleColors, onDecision: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
            .background(colors.card)
            .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        IconoSimple(SimpleIcons.WARN, colors.ink, 38.dp, Modifier.clearAndSetSemantics { })
        Text(
            SimplePresentation.confirmTitle(option), color = colors.ink, fontSize = 26.sp, fontWeight = FontWeight.Bold,
            lineHeight = 31.sp, modifier = Modifier.semantics { heading() }
        )
        Text(SimpleTexts.confirmBody(option.text), color = colors.ink, fontSize = 19.sp, lineHeight = 25.sp)
        BotonPrincipal(SimpleTexts.CONFIRM_YES, colors, Modifier.padding(top = 4.dp)) { onDecision(true) }
        BotonSecundario(SimpleTexts.CONFIRM_NO, colors) { onDecision(false) }
    }
}

/** Grado Ligero: atajos grandes encima de la app (la app sigue a la vista) y la salida. */
@Composable
fun BarraAtajos(
    options: List<SimpleOption>,
    helpName: String?,
    colors: SimpleColors,
    onOption: (SimpleOption) -> Unit,
    onHelp: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false
) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(shape)
            .background(colors.background)
            .border(CARD_BORDER, colors.line, shape)
            .padding(start = 10.dp, end = 10.dp, top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (bigFont()) {
            options.forEach { TarjetaOpcion(it, colors, Modifier.fillMaxWidth(), readOnly) { onOption(it) } }
            helpName?.let { TarjetaAyuda(it, colors, Modifier.fillMaxWidth(), onHelp) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option ->
                    Atajo(
                        SimpleIcons.optionIcon(option.icon), option.text, SimplePresentation.optionDescription(option, readOnly),
                        colors.line, colors.ink, colors, Modifier.weight(1f)
                    ) { onOption(option) }
                }
                helpName?.let { name ->
                    Atajo(
                        SimpleIcons.HELP, "Ayuda", "${SimpleTexts.HELP}. ${SimpleTexts.helpDescription(name)}",
                        colors.help, colors.help, colors, Modifier.weight(1f), onHelp
                    )
                }
            }
        }
        EnlaceSalir(colors, onClick = onExit)
    }
}

/** Ligero, con la confirmación en la misma barra (la ventana no tapa la app). */
@Composable
fun BarraConfirmacion(option: SimpleOption, colors: SimpleColors, onDecision: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(shape)
            .background(colors.card)
            .border(CARD_BORDER, colors.line, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically) {
            IconoSimple(SimpleIcons.WARN, colors.ink, 28.dp, Modifier.padding(end = 8.dp))
            Text(SimplePresentation.confirmTitle(option), color = colors.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Text(SimpleTexts.confirmBody(option.text), color = colors.ink, fontSize = 18.sp)
        if (bigFont()) {
            BotonPrincipal(SimpleTexts.CONFIRM_YES, colors) { onDecision(true) }
            BotonSecundario(SimpleTexts.CONFIRM_NO, colors) { onDecision(false) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotonSecundario(SimpleTexts.CONFIRM_NO, colors, Modifier.weight(1f)) { onDecision(false) }
                BotonPrincipal(SimpleTexts.CONFIRM_YES, colors, Modifier.weight(1f)) { onDecision(true) }
            }
        }
    }
}

@Composable
private fun Atajo(
    @DrawableRes icon: Int,
    text: String,
    description: String,
    border: Color,
    content: Color,
    colors: SimpleColors,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Column(
        modifier
            .heightIn(min = 96.dp)
            .clip(CARD_SHAPE)
            .background(if (pressed) colors.pressed else colors.card)
            .border(CARD_BORDER, border, CARD_SHAPE)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconoSimple(icon, if (pressed) colors.onPressed else content, 30.dp)
                Text(
                    text, color = if (pressed) colors.onPressed else content, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, lineHeight = 21.sp, maxLines = 3
                )
            }
        }
    }
}

/**
 * Base de las tarjetas: fondo de tarjeta, borde grueso, ícono y texto a la izquierda. Al presionarla se
 * pinta amarilla (como el demo). TalkBack lee solo [description] y «botón».
 */
@Composable
private fun CardBase(
    colors: SimpleColors,
    border: Color,
    description: String,
    modifier: Modifier,
    borderWidth: androidx.compose.ui.unit.Dp = CARD_BORDER,
    contentColor: Color = colors.ink,
    onClick: () -> Unit,
    content: @Composable RowScope.(Color) -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier
            .heightIn(min = SIMPLE_MIN_TOUCH)
            .clip(CARD_SHAPE)
            .background(if (pressed) colors.pressed else colors.card)
            .border(borderWidth, border, CARD_SHAPE)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            content(if (pressed) colors.onPressed else contentColor)
        }
    }
}

// ── Vistas previas ─────────────────────────────────────────────────────────

internal val previewOptions = listOf(
    SimpleOption("Ver cuánto dinero tengo", nodeId = "n3", icon = "dinero"),
    SimpleOption("Mandar dinero", nodeId = "n4", sensitive = true, icon = "enviar"),
    SimpleOption("Pagar luz, agua o teléfono", nodeId = "n5", icon = "pagar")
)

@Preview(name = "Encabezado y globo", widthDp = 360, showBackground = true, backgroundColor = 0xFFFDFCF8)
@Composable
private fun EncabezadoPreview() = Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Encabezado(SimpleIcons.CATALOG.getValue("banco"), "Tu banco", SimpleColors.Light)
    GloboVoz("Hola. Estás en tu banco. ¿Qué quieres hacer?", SimpleColors.Light)
}

@Preview(name = "DatoGrande", widthDp = 360, showBackground = true, backgroundColor = 0xFFFDFCF8)
@Composable
private fun DatoGrandePreview() = Box(Modifier.padding(14.dp)) {
    DatoGrande(SimpleDatum("Tienes en tu cuenta", "$4,820.50"), SimpleColors.Light)
}

@Preview(name = "Tarjetas", widthDp = 360, showBackground = true, backgroundColor = 0xFFFDFCF8)
@Composable
private fun TarjetasPreview() = Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
    previewOptions.forEach { TarjetaOpcion(it, SimpleColors.Light, Modifier.fillMaxWidth()) {} }
    TarjetaAyuda("Laura", SimpleColors.Light, Modifier.fillMaxWidth()) {}
    BotonVoz(SimpleColors.Light, Modifier.fillMaxWidth()) {}
}

@Preview(name = "Tarjetas (oscuro, letra 2.0)", widthDp = 360, fontScale = 2f, showBackground = true, backgroundColor = 0xFF14161B)
@Composable
private fun TarjetasOscuroPreview() = Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
    previewOptions.take(2).forEach { TarjetaOpcion(it, SimpleColors.Dark, Modifier.fillMaxWidth()) {} }
    TarjetaAyuda("Laura", SimpleColors.Dark, Modifier.fillMaxWidth()) {}
}

@Preview(name = "Confirmación", widthDp = 360, showBackground = true, backgroundColor = 0xFF777777)
@Composable
private fun HojaConfirmacionPreview() = HojaConfirmacion(previewOptions[1], SimpleColors.Light, {})

@Preview(name = "BarraAtajos", widthDp = 400, showBackground = true, backgroundColor = 0xFFDDE2E8)
@Composable
private fun BarraAtajosPreview() = BarraAtajos(previewOptions.take(2), "Laura", SimpleColors.Light, {}, {}, {})

@Preview(name = "BarraConfirmacion", widthDp = 400, showBackground = true, backgroundColor = 0xFFDDE2E8)
@Composable
private fun BarraConfirmacionPreview() = Box(Modifier.width(400.dp)) { BarraConfirmacion(previewOptions[1], SimpleColors.Light, {}) }
