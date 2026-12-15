package com.aura.mvp.ui.simple

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aura.mvp.engine.contracts.SimpleDatum
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleResult
import com.aura.mvp.engine.contracts.SimpleScreen
import com.aura.mvp.engine.contracts.SimpleScreenCallbacks
import com.aura.mvp.engine.contracts.SimpleScreenState
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.simple.SimpleIcons
import com.aura.mvp.modes.simple.SimplePresentation
import com.aura.mvp.modes.simple.SimpleTexts

/** Contenido de la ventana del modo Simple según el estado (T-44). Working no dibuja nada. */
@Composable
fun SimpleScreenContent(state: SimpleScreenState, callbacks: SimpleScreenCallbacks) {
    val night = (LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val colors = if (night) SimpleColors.Dark else SimpleColors.Light
    when (state) {
        is SimpleScreenState.Showing ->
            if (state.level == SimplifyLevel.LIGHT) {
                val confirming = state.confirming
                if (confirming != null) BarraConfirmacion(confirming, colors, callbacks::onConfirm)
                else BarraAtajos(
                    SimplePresentation.visibleOptions(state), state.helpName, colors, readOnly = state.readOnly,
                    onOption = callbacks::onOptionChosen, onHelp = callbacks::onHelp, onExit = callbacks::onExit
                )
            } else {
                FullScreen(colors, overlay = state.confirming?.let { option ->
                    { HojaConfirmacion(option, colors, callbacks::onConfirm) }
                }) { ShowingBody(state, colors, callbacks) }
            }
        is SimpleScreenState.Result -> FullScreen(colors) { ResultBody(state, colors, callbacks) }
        is SimpleScreenState.Preparing -> FullScreen(colors) { PreparingBody(state, colors, callbacks) }
        is SimpleScreenState.Unavailable -> FullScreen(colors) { UnavailableBody(state, colors, callbacks) }
        is SimpleScreenState.Working -> Unit
    }
}

/**
 * Tapa la app. [overlay] (la hoja de confirmación) va abajo sobre un velo que no deja tocar las tarjetas.
 */
@Composable
private fun FullScreen(colors: SimpleColors, overlay: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    // La franja de la barra de estado se deja transparente: así se ve la de la app de abajo, con sus íconos
    // (hora, batería) en el color que contrasta. Con fondo propio salían blancos sobre crema.
    val statusBar = statusBarHeight()
    Box(Modifier.fillMaxSize().padding(top = statusBar).background(colors.background)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                // La ventana también cubre la barra de navegación.
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 28.dp)
                // Con la hoja abierta, TalkBack no debe llegar a las tarjetas de atrás.
                .then(if (overlay != null) Modifier.clearAndSetSemantics { } else Modifier),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) { content() }
        if (overlay != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(colors.scrim)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                    .clearAndSetSemantics { },
            )
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) { overlay() }
        }
    }
}

/** Alto de la barra de estado; la ventana flotante no siempre recibe los insets del sistema. */
@Composable
private fun statusBarHeight(): Dp {
    val context = LocalContext.current
    val density = LocalDensity.current
    return remember(context, density) {
        @android.annotation.SuppressLint("DiscouragedApi", "InternalInsetResource")
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        val px = if (id > 0) context.resources.getDimensionPixelSize(id) else 0
        with(density) { if (px > 0) px.toDp() else 28.dp }
    }
}

@Composable
private fun ShowingBody(state: SimpleScreenState.Showing, colors: SimpleColors, callbacks: SimpleScreenCallbacks) {
    val screen = state.screen
    Encabezado(SimpleIcons.screenIcon(screen.icon), screen.title, colors)
    GloboVoz(SimplePresentation.greeting(screen, state.level, state.readOnly), colors)
    if (state.level == SimplifyLevel.CARDS) screen.data.forEach { DatoGrande(it, colors) }
    SimplePresentation.visibleOptions(state).forEach { option ->
        TarjetaOpcion(option, colors, Modifier.fillMaxWidth(), readOnly = state.readOnly) { callbacks.onOptionChosen(option) }
    }
    state.helpName?.let { TarjetaAyuda(it, colors, Modifier.fillMaxWidth(), callbacks::onHelp) }
    BotonVoz(colors, Modifier.fillMaxWidth().padding(top = 4.dp), callbacks::onVoice)
    EnlaceSalir(colors, onClick = callbacks::onExit)
}

@Composable
private fun ResultBody(state: SimpleScreenState.Result, colors: SimpleColors, callbacks: SimpleScreenCallbacks) {
    Encabezado(SimpleIcons.screenIcon(state.icon), state.title, colors)
    state.result.data.forEach { DatoGrande(it, colors) }
    GloboVoz(state.result.phrase, colors, warn = !state.success)
    BotonPrincipal(SimpleTexts.BACK, colors, Modifier.padding(top = 4.dp), SimpleIcons.CATALOG.getValue("regresar"), callbacks::onBack)
    EnlaceSalir(colors, onClick = callbacks::onExit)
}

@Composable
private fun PreparingBody(state: SimpleScreenState.Preparing, colors: SimpleColors, callbacks: SimpleScreenCallbacks) {
    Encabezado(SimpleIcons.DEFAULT_SCREEN, state.appLabel, colors)
    GloboVoz(state.message ?: SimpleTexts.PREPARING, colors)
    Box(Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(56.dp), color = colors.accent, strokeWidth = 5.dp)
    }
    EnlaceSalir(colors, onClick = callbacks::onExit)
}

@Composable
private fun UnavailableBody(state: SimpleScreenState.Unavailable, colors: SimpleColors, callbacks: SimpleScreenCallbacks) {
    GloboVoz(state.reason, colors)
    BotonVoz(colors, Modifier.fillMaxWidth(), callbacks::onVoice)
    state.helpName?.let { TarjetaAyuda(it, colors, Modifier.fillMaxWidth(), callbacks::onHelp) }
    EnlaceSalir(colors, onClick = callbacks::onExit)
}

// ── Vistas previas ─────────────────────────────────────────────────────────

private val previewScreen = SimpleScreen(
    title = "Tu banco",
    icon = "banco",
    greeting = "Estás en tu banco. ¿Qué quieres hacer?",
    data = listOf(SimpleDatum("Tu saldo", "$4,820")),
    options = previewOptions + SimpleOption("Hablar con el banco", nodeId = "n6", icon = "atencion"),
    guidedQuestion = "¿Quieres ver cuánto dinero tienes o mandar dinero?"
)

private val noCallbacks = object : SimpleScreenCallbacks {
    override fun onOptionChosen(option: SimpleOption) = Unit
    override fun onConfirm(approved: Boolean) = Unit
    override fun onVoice() = Unit
    override fun onBack() = Unit
    override fun onHelp() = Unit
    override fun onExit() = Unit
}

@Preview(name = "Tarjetas", widthDp = 360, heightDp = 800)
@Composable
private fun CardsPreview() =
    SimpleScreenContent(SimpleScreenState.Showing(previewScreen, SimplifyLevel.CARDS, helpName = "Laura"), noCallbacks)

@Preview(name = "Tarjetas (oscuro)", widthDp = 360, heightDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CardsDarkPreview() =
    SimpleScreenContent(SimpleScreenState.Showing(previewScreen, SimplifyLevel.CARDS, helpName = "Laura"), noCallbacks)

@Preview(name = "Confirmando", widthDp = 360, heightDp = 800)
@Composable
private fun ConfirmingPreview() = SimpleScreenContent(
    SimpleScreenState.Showing(previewScreen, SimplifyLevel.CARDS, helpName = "Laura", confirming = previewOptions[1]),
    noCallbacks
)

@Preview(name = "Guiado", widthDp = 360, heightDp = 800)
@Composable
private fun GuidedPreview() =
    SimpleScreenContent(SimpleScreenState.Showing(previewScreen, SimplifyLevel.GUIDED, helpName = "Laura"), noCallbacks)

@Preview(name = "Resultado", widthDp = 360, heightDp = 800)
@Composable
private fun ResultPreview() = SimpleScreenContent(
    SimpleScreenState.Result(
        "Tu banco", "banco",
        SimpleResult("Tienes $4,820.50 en tu cuenta.", listOf(SimpleDatum("Tienes en tu cuenta", "$4,820.50"))),
        success = true
    ),
    noCallbacks
)

@Preview(name = "Preparando", widthDp = 360, heightDp = 800)
@Composable
private fun PreparingPreview() = SimpleScreenContent(SimpleScreenState.Preparing("Banco Demo"), noCallbacks)

@Preview(name = "No se pudo", widthDp = 360, heightDp = 800)
@Composable
private fun UnavailablePreview() =
    SimpleScreenContent(SimpleScreenState.Unavailable(SimpleTexts.FAILED, helpName = "Laura"), noCallbacks)
