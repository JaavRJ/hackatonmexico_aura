package com.aura.mvp.ui.simple

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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

/** Contenido de la ventana del modo Simple según el estado (T-44). Working no dibuja nada. */
@Composable
fun SimpleScreenContent(state: SimpleScreenState, callbacks: SimpleScreenCallbacks) {
    val context = LocalContext.current
    val uiMode = context.resources.configuration.uiMode
    val scheme = remember(uiMode) { AuraPalette.scheme(context) }
    when (state) {
        is SimpleScreenState.Showing ->
            if (state.level == SimplifyLevel.LIGHT) {
                BarraAtajos(
                    SimplePresentation.visibleOptions(state.screen, state.level), scheme,
                    onOption = callbacks::onOptionChosen, onExit = callbacks::onExit
                )
            } else {
                FullScreen(scheme) { ShowingBody(state.screen, state.level, scheme, callbacks) }
            }
        is SimpleScreenState.Preparing -> FullScreen(scheme) { PreparingBody(state.appLabel, scheme, callbacks) }
        is SimpleScreenState.Unavailable -> FullScreen(scheme) { UnavailableBody(state.reason, scheme, callbacks) }
        is SimpleScreenState.Working -> Unit
    }
}

@Composable
private fun FullScreen(scheme: AuraPalette.Scheme, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(scheme.background))) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                // Margen fijo: la ventana cubre la barra de estado y la de navegación.
                .padding(start = 20.dp, end = 20.dp, top = 48.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) { content() }
    }
}

@Composable
private fun ShowingBody(screen: SimpleScreen, level: SimplifyLevel, scheme: AuraPalette.Scheme, callbacks: SimpleScreenCallbacks) {
    val options = SimplePresentation.visibleOptions(screen, level)
    Title(screen.title, scheme)
    if (level == SimplifyLevel.GUIDED) {
        PreguntaGuiada(
            SimplePresentation.guidedQuestion(screen), options, scheme,
            onOption = callbacks::onOptionChosen, onVoice = callbacks::onVoice
        )
    } else {
        screen.data.forEach { DatoGrande(it, scheme) }
        Text(
            SimpleTexts.WHAT_TO_DO, color = Color(scheme.onSurfaceVariant), fontSize = 21.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 4.dp).semantics { heading() }
        )
        options.forEach { option -> TarjetaOpcion(option, scheme, Modifier.fillMaxWidth()) { callbacks.onOptionChosen(option) } }
        BotonVoz(scheme, Modifier.fillMaxWidth(), callbacks::onVoice)
    }
    Spacer(Modifier.size(6.dp))
    BotonSecundario(SimpleTexts.EXIT, scheme, Modifier.fillMaxWidth(), callbacks::onExit)
}

@Composable
private fun PreparingBody(appLabel: String, scheme: AuraPalette.Scheme, callbacks: SimpleScreenCallbacks) {
    Title(appLabel, scheme)
    Column(
        Modifier.fillMaxWidth().padding(vertical = 40.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator(Modifier.size(56.dp), color = Color(scheme.primary), strokeWidth = 5.dp)
        Spacer(Modifier.size(18.dp))
        Text(SimpleTexts.PREPARING, color = Color(scheme.onSurface), fontSize = 24.sp, textAlign = TextAlign.Center)
    }
    BotonSecundario(SimpleTexts.EXIT, scheme, Modifier.fillMaxWidth(), callbacks::onExit)
}

@Composable
private fun UnavailableBody(reason: String, scheme: AuraPalette.Scheme, callbacks: SimpleScreenCallbacks) {
    Text(
        reason, color = Color(scheme.onSurface), fontSize = 24.sp, lineHeight = 32.sp,
        modifier = Modifier.padding(vertical = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }
    )
    BotonVoz(scheme, Modifier.fillMaxWidth(), callbacks::onVoice)
    BotonSecundario(SimpleTexts.EXIT, scheme, Modifier.fillMaxWidth(), callbacks::onExit)
}

@Composable
private fun Title(text: String, scheme: AuraPalette.Scheme) {
    Text(
        text, color = Color(scheme.onBackground), fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp,
        modifier = Modifier.semantics { heading() }
    )
}

// ── Vistas previas ─────────────────────────────────────────────────────────

private val previewScreen = SimpleScreen(
    title = "Mi Banco",
    data = listOf(SimpleDatum("Tu saldo", "$4,820")),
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

@Preview(name = "No se pudo", widthDp = 360, heightDp = 760)
@Composable
private fun UnavailablePreview() = SimpleScreenContent(SimpleScreenState.Unavailable(SimpleTexts.FAILED), noCallbacks)
