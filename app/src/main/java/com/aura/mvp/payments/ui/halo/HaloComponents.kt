package com.aura.mvp.payments.ui.halo

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.mvp.presentation.theme.AuraType

/** Forma del medidor: círculo para quien paga, cuadro de esquinas rectas para quien cobra. */
enum class MedidorForma { Circulo, Cuadro }

private fun DrawScope.palomita(color: Color, ancho: Float) {
    val p = Path().apply {
        moveTo(size.width * 0.26f, size.height * 0.52f)
        lineTo(size.width * 0.43f, size.height * 0.69f)
        lineTo(size.width * 0.76f, size.height * 0.33f)
    }
    drawPath(p, color, style = Stroke(ancho, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.reloj(color: Color, ancho: Float) {
    drawCircle(color, radius = size.minDimension * 0.34f, style = Stroke(ancho))
    val c = center
    drawLine(color, c, Offset(c.x, c.y - size.height * 0.2f), ancho, StrokeCap.Round)
    drawLine(color, c, Offset(c.x + size.width * 0.14f, c.y + size.height * 0.08f), ancho, StrokeCap.Round)
}

/** Indicador de pasos: palomita = hecho, reloj = ahora, número = falta. Cada paso dice "(hecho)"/"(ahora)" a TalkBack. */
@Composable
fun HaloPasos(labels: List<String>, actual: Int, acento: Color, tinta: Color, modifier: Modifier = Modifier) {
    val estados = pasosEstado(labels.size, actual)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { i, label ->
            val e = estados[i]
            val desc = if (e == PasoEstado.Falta) "Paso ${i + 1}: $label" else "Paso ${i + 1}: $label ${e.descripcion}"
            Row(Modifier.semantics(mergeDescendants = true) { contentDescription = desc }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(26.dp)) {
                        val w = 2.4.dp.toPx()
                        when (e) {
                            PasoEstado.Hecho -> { drawCircle(acento); palomita(Color.White, w) }
                            PasoEstado.Ahora -> { drawCircle(acento, style = Stroke(w)); reloj(acento, w * 0.8f) }
                            PasoEstado.Falta -> drawCircle(tinta, style = Stroke(w * 0.6f), alpha = 0.55f)
                        }
                    }
                    if (e == PasoEstado.Falta) Text("${i + 1}", style = AuraType.texto(13, bold = true), color = tinta)
                }
                Spacer(Modifier.width(6.dp))
                Text(label, style = AuraType.texto(15, bold = e == PasoEstado.Ahora), color = tinta)
            }
        }
    }
}

/** Medidor de lo que queda (0..1): anillo o marco cuadrado. [centro] va dentro. */
@Composable
fun HaloMedidor(fraccion: Float, forma: MedidorForma, acento: Color, fondo: Color, descripcion: String, modifier: Modifier = Modifier.size(150.dp)) {
    val f = medidorFraccion(fraccion)
    Canvas(modifier.semantics { contentDescription = descripcion }) {
        val w = 14.dp.toPx(); val inset = w / 2
        val s = Size(size.width - w, size.height - w)
        val tl = Offset(inset, inset)
        when (forma) {
            MedidorForma.Circulo -> {
                drawArc(fondo, 0f, 360f, false, tl, s, style = Stroke(w))
                drawArc(acento, -90f, 360f * f, false, tl, s, style = Stroke(w, cap = StrokeCap.Round))
            }
            MedidorForma.Cuadro -> {
                val r = CornerRadius(6.dp.toPx())
                drawRoundRect(fondo, tl, s, r, Stroke(w))
                val perim = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(tl.x, tl.y, tl.x + s.width, tl.y + s.height, r)) }
                val m = androidx.compose.ui.graphics.PathMeasure().apply { setPath(perim, false) }
                val seg = Path()
                m.getSegment(0f, m.length * f, seg, true)
                drawPath(seg, acento, style = Stroke(w, cap = StrokeCap.Butt))
            }
        }
    }
}

@Composable
private fun sinAnimacion(): Boolean {
    val ctx = LocalContext.current
    return remember { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** Anillo que se cierra con una palomita al pagar. Sin animación si el sistema pide menos movimiento. */
@Composable
fun HaloPagado(color: Color, modifier: Modifier = Modifier.size(120.dp)) {
    val quieto = sinAnimacion()
    val prog = remember { Animatable(if (quieto) 1f else 0f) }
    LaunchedEffect(quieto) { if (!quieto) prog.animateTo(1f, tween(700)) }
    Canvas(modifier.semantics { contentDescription = "Pagado" }) {
        val w = 10.dp.toPx(); val inset = w / 2
        drawArc(color, -90f, 360f * prog.value, false, Offset(inset, inset), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
        if (prog.value >= 1f) palomita(color, w)
    }
}
