package com.aura.mvp.ui.simple

import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.mvp.engine.contracts.SimpleDatum
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleScreen
import com.aura.mvp.engine.contracts.SimpleScreenCallbacks
import com.aura.mvp.engine.contracts.SimpleScreenState
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.modes.simple.SimplePresentation
import com.aura.mvp.modes.simple.SimpleTexts
import com.aura.mvp.presentation.theme.AuraPalette

/** Un solo contenido por tipo de estado y grado: si solo cambia el aviso, no hay fundido. */
private fun stateKey(s: SimpleScreenState): String = when (s) {
    is SimpleScreenState.Showing -> "showing-${s.level}"
    is SimpleScreenState.Preparing -> if (s.level == SimplifyLevel.LIGHT) "preparing-bar" else "preparing"
    is SimpleScreenState.Working -> "working"
    is SimpleScreenState.Unavailable -> if (s.level == SimplifyLevel.LIGHT) "unavailable-bar" else "unavailable"
}

/** Contenido de la ventana del modo Simple según el estado (T-44). Los cambios de estado se funden, sin parpadeo. */
@Composable
fun SimpleScreenContent(state: SimpleScreenState, callbacks: SimpleScreenCallbacks) {
    val context = LocalContext.current
    val uiMode = context.resources.configuration.uiMode
    val scheme = remember(uiMode) { AuraPalette.scheme(context) }
    AnimatedContent(
        targetState = state,
        transitionSpec = {
            (fadeIn(tween(150)) togetherWith fadeOut(tween(150))).using(SizeTransform(clip = false) { _, _ -> snap() })
        },
        contentAlignment = Alignment.BottomCenter,
        contentKey = ::stateKey,
        label = "simple-state"
    ) { s ->
        // El contenido que se va no recibe toques ni lo lee TalkBack.
        val leaving = transition.targetState != EnterExitState.Visible
        Box(if (leaving) Modifier.blockInput() else Modifier) {
            when (s) {
                is SimpleScreenState.Showing ->
                    if (s.level == SimplifyLevel.LIGHT) {
                        BarraAtajos(
                            SimplePresentation.visibleOptions(s.screen, s.level), scheme,
                            onOption = callbacks::onOptionChosen, onExit = callbacks::onExit
                        )
                    } else {
                        ShowingScreen(s.screen, s.level, scheme, callbacks)
                    }
                is SimpleScreenState.Preparing -> when {
                    s.level != SimplifyLevel.LIGHT -> StatusScreen(scheme, s.appLabel, SimpleTexts.PREPARING, callbacks::onExit)
                    // Ligero: la barra de abajo (la anterior apagada si la había); la app de arriba sigue usable.
                    s.previous != null -> BarraAtajos(
                        SimplePresentation.visibleOptions(s.previous, s.level), scheme,
                        onOption = {}, onExit = callbacks::onExit, busy = true
                    )
                    else -> BarraPreparando(scheme, callbacks::onExit)
                }
                is SimpleScreenState.Working -> StatusScreen(scheme, null, s.description, null)
                is SimpleScreenState.Unavailable ->
                    if (s.level == SimplifyLevel.LIGHT) BarraNoDisponible(s.reason, scheme, callbacks::onVoice, callbacks::onExit)
                    else UnavailableScreen(s.reason, scheme, callbacks)
            }
        }
    }
}

private fun Modifier.blockInput(): Modifier = this
    .clearAndSetSemantics { }
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

/**
 * Pantalla completa con márgenes que respetan barras del sistema y recorte (mínimo 40 arriba y 28 abajo).
 * [body] con scroll solo si [scroll] (letra enorme); [bottom] fijo, siempre a la vista.
 */
@Composable
private fun FullScreen(
    scheme: AuraPalette.Scheme,
    scroll: Boolean = true,
    bottom: @Composable ColumnScope.() -> Unit,
    body: @Composable ColumnScope.() -> Unit
) {
    val floor = WindowInsets(left = 20.dp, top = 40.dp, right = 20.dp, bottom = 28.dp)
    Column(
        Modifier
            .fillMaxSize()
            .background(Color(scheme.background))
            .windowInsetsPadding(WindowInsets.safeDrawing.union(floor))
    ) {
        Column(
            Modifier.weight(1f).fillMaxWidth().then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier),
            verticalArrangement = if (scroll) Arrangement.spacedBy(12.dp) else Arrangement.Center,
            horizontalAlignment = if (scroll) Alignment.Start else Alignment.CenterHorizontally,
            content = body
        )
        Column(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = bottom
        )
    }
}

/** Tarjetas y Guiado. Orden: opciones primero, datos en franja compacta después; micrófono y salida fijos abajo. */
@Composable
private fun ShowingScreen(screen: SimpleScreen, level: SimplifyLevel, scheme: AuraPalette.Scheme, callbacks: SimpleScreenCallbacks) {
    val options = SimplePresentation.visibleOptions(screen, level)
    FullScreen(
        scheme,
        bottom = {
            BotonVoz(scheme, Modifier.fillMaxWidth(), callbacks::onVoice)
            BotonSecundario(SimpleTexts.EXIT, scheme, Modifier.fillMaxWidth(), callbacks::onExit)
        }
    ) {
        Title(screen.title, scheme)
        if (level == SimplifyLevel.GUIDED) {
            PreguntaGuiada(SimplePresentation.guidedQuestion(screen), options, scheme, onOption = callbacks::onOptionChosen)
        } else {
            Text(
                SimpleTexts.WHAT_TO_DO, color = Color(scheme.onSurfaceVariant), fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() }
            )
            options.forEach { option -> TarjetaOpcion(option, scheme, Modifier.fillMaxWidth()) { callbacks.onOptionChosen(option) } }
            val data = SimplePresentation.visibleData(screen, level)
            data.forEach { DatoGrande(it, scheme, compact = data.size > 1) }
        }
    }
}

/** «Preparando» y «Trabajando»: pantalla digna que puede quedarse puesta mientras AURA trabaja por debajo. */
@Composable
private fun StatusScreen(scheme: AuraPalette.Scheme, appLabel: String?, text: String, onExit: (() -> Unit)?) {
    FullScreen(
        scheme, scroll = false,
        bottom = { if (onExit != null) BotonSecundario(SimpleTexts.EXIT, scheme, Modifier.fillMaxWidth(), onExit) }
    ) {
        Column(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (appLabel != null) {
                Text(
                    appLabel, color = Color(scheme.onBackground), fontSize = 34.sp, fontWeight = FontWeight.Bold,
                    lineHeight = 42.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.size(36.dp))
            }
            CircularProgressIndicator(Modifier.size(64.dp), color = Color(scheme.primary), strokeWidth = 6.dp)
            Spacer(Modifier.size(28.dp))
            Text(text, color = Color(scheme.onSurface), fontSize = 24.sp, lineHeight = 32.sp, textAlign = TextAlign.Center)
            if (appLabel == null) {
                Spacer(Modifier.size(10.dp))
                Text(
                    SimpleTexts.WORKING_NOTE, color = Color(scheme.onSurfaceVariant), fontSize = 18.sp,
                    lineHeight = 24.sp, textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun UnavailableScreen(reason: String, scheme: AuraPalette.Scheme, callbacks: SimpleScreenCallbacks) {
    FullScreen(
        scheme, scroll = false,
        bottom = {
            BotonVoz(scheme, Modifier.fillMaxWidth(), callbacks::onVoice)
            BotonSecundario(SimpleTexts.EXIT, scheme, Modifier.fillMaxWidth(), callbacks::onExit)
        }
    ) {
        Text(
            reason, color = Color(scheme.onSurface), fontSize = 24.sp, lineHeight = 32.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
}

@Composable
private fun Title(text: String, scheme: AuraPalette.Scheme) {
    Text(
        text, color = Color(scheme.onBackground), fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp,
        maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.semantics { heading() }
    )
}

// ── Vistas previas ─────────────────────────────────────────────────────────

private val previewScreen = SimpleScreen(
    title = "Mi Banco",
    data = listOf(SimpleDatum("Tu saldo", "$4,820"), SimpleDatum("Último movimiento", "Pinned message Día de la presentación final: 15 de diciembre Las presentaciones serán en el auditorio")),
    options = listOf(
        SimpleOption("Pagar un servicio", nodeId = "n3"),
        SimpleOption("Enviar dinero", nodeId = "n4", sensitive = true),
        SimpleOption("Hablar con el banco", nodeId = "n5")
    ),
    guidedQuestion = "¿Quieres ver tu saldo o pagar algo?"
)

private val noCallbacks = object : SimpleScreenCallbacks {
    override fun onOptionChosen(option: SimpleOption) = Unit
    override fun onVoice() = Unit
    override fun onExit() = Unit
}

@Preview(name = "Tarjetas", widthDp = 360, heightDp = 760)
@Composable
private fun CardsPreview() = SimpleScreenContent(SimpleScreenState.Showing(previewScreen, SimplifyLevel.CARDS), noCallbacks)

@Preview(name = "Guiado", widthDp = 360, heightDp = 760)
@Composable
private fun GuidedPreview() = SimpleScreenContent(SimpleScreenState.Showing(previewScreen, SimplifyLevel.GUIDED), noCallbacks)

@Preview(name = "Preparando", widthDp = 360, heightDp = 760)
@Composable
private fun PreparingPreview() = SimpleScreenContent(SimpleScreenState.Preparing("Mi Banco"), noCallbacks)

@Preview(name = "Ligero preparando", widthDp = 360, heightDp = 200)
@Composable
private fun LightPreparingPreview() = SimpleScreenContent(SimpleScreenState.Preparing("Mi Banco", SimplifyLevel.LIGHT), noCallbacks)

@Preview(name = "Ligero preparando con barra", widthDp = 360, heightDp = 360)
@Composable
private fun LightPreparingKeepPreview() =
    SimpleScreenContent(SimpleScreenState.Preparing("Mi Banco", SimplifyLevel.LIGHT, previewScreen), noCallbacks)

@Preview(name = "Trabajando", widthDp = 360, heightDp = 760)
@Composable
private fun WorkingPreview() = SimpleScreenContent(SimpleScreenState.Working("Abriendo «Pagar un servicio»…"), noCallbacks)

@Preview(name = "Tarjetas (letra 2.0, oscuro)", widthDp = 360, heightDp = 760, fontScale = 2f, uiMode = 0x20)
@Composable
private fun CardsBigPreview() = SimpleScreenContent(SimpleScreenState.Showing(previewScreen, SimplifyLevel.CARDS), noCallbacks)

@Preview(name = "No se pudo", widthDp = 360, heightDp = 760)
@Composable
private fun UnavailablePreview() = SimpleScreenContent(SimpleScreenState.Unavailable(SimpleTexts.FAILED), noCallbacks)
