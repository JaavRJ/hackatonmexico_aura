package com.aura.mvp.ui.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.clearAndSetSemantics
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.aura.mvp.engine.contracts.BannerKind
import com.aura.mvp.engine.contracts.OverlayHost
import com.aura.mvp.engine.contracts.ReplyCardCallbacks
import com.aura.mvp.engine.contracts.ReplyCardHost
import com.aura.mvp.engine.contracts.ReplyCardState
import com.aura.mvp.engine.contracts.ResultBanner
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleScreenCallbacks
import com.aura.mvp.engine.contracts.SimpleScreenHost
import com.aura.mvp.engine.contracts.SimpleScreenState
import com.aura.mvp.modes.simple.SimplePresentation
import com.aura.mvp.modes.simple.SimpleWindowKind
import com.aura.mvp.modes.simple.SimpleWindowPolicy
import com.aura.mvp.ui.simple.SimpleScreenContent
import com.aura.mvp.presentation.AuraTexts
import com.aura.mvp.presentation.theme.AuraPalette
import timber.log.Timber

/**
 * [OverlayHost] con Compose: cada pieza vive en su propia ventana de overlay con su propio
 * [OverlayLifecycleOwner]. Mismo tipo de ventana (TYPE_APPLICATION_OVERLAY), tamaños y posiciones
 * que tenían las versiones en Views.
 *
 * Nota: [windowType] es TYPE_APPLICATION_OVERLAY porque el contexto es el de la aplicación, no el de
 * un AccessibilityService; TYPE_ACCESSIBILITY_OVERLAY exige el token de ese servicio.
 */
class ComposeOverlayHost(
    override val context: Context,
    private val windowType: Int = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
    /** WindowManager y tipo para la ventana del modo Simple (accesibilidad); null = el de aplicación. */
    private val simpleWindowTarget: () -> Pair<WindowManager, Int>? = { null },
) : OverlayHost, ReplyCardHost, SimpleScreenHost {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    // Con el modo Simple puesto, su ventana (de accesibilidad) queda por encima de las de aplicación: avisos y
    // confirmaciones usan la misma capa (y se añaden después, así que quedan encima y tocables).
    private val overAuraTarget: () -> Pair<WindowManager, Int>? = { if (simpleActive) simpleWindowTarget() else null }
    private val banner = ComposeWindow(overAuraTarget)
    private val confirmation = ComposeWindow(overAuraTarget)
    private val replyCard = ComposeWindow()
    private var replyState by mutableStateOf<ReplyCardState?>(null)
    private var replyCallbacks by mutableStateOf<ReplyCardCallbacks?>(null)
    private val simpleWindow = ComposeWindow(simpleWindowTarget)
    private var simpleState by mutableStateOf<SimpleScreenState?>(null)
    private var simpleCallbacks by mutableStateOf<SimpleScreenCallbacks?>(null)
    /** true entre el primer [showSimpleScreen] y [hideSimpleScreen] (aunque la ventana se quite un rato). */
    private var simpleActive = false
    /** El modo Simple activo está en Ligero (barra abajo). */
    private var simpleLight = false
    /** Tipo de la ventana del modo Simple que está puesta (null = ninguna). */
    private var simpleKind: SimpleWindowKind? = null

    override fun showBanner(banner: ResultBanner, onTap: () -> Unit) {
        val params = WindowManager.LayoutParams(
            context.resources.displayMetrics.widthPixels - dp(32),
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            // Con la barra Ligera abajo, el aviso va arriba para no taparla.
            gravity = (if (simpleActive && simpleLight) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
            y = dp(80)
        }
        this.banner.show(params) { ResultBannerContent(banner) { mainHandler.post(onTap) } }
    }

    override fun hideBanner() = banner.hide()

    override fun showConfirmation(question: String, onDecision: (Boolean) -> Unit) =
        showConfirmation(question, AuraTexts.CONFIRM, AuraTexts.CANCEL, onDecision)

    override fun showConfirmation(
        question: String,
        confirmLabel: String,
        cancelLabel: String,
        onDecision: (Boolean) -> Unit
    ) {
        // Ventana compacta arriba: sin velo ni pantalla completa.
        val params = WindowManager.LayoutParams(
            context.resources.displayMetrics.widthPixels - dp(24),
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(80)
        }
        confirmation.show(params, afterShown = { it.announceForAccessibility(question) }) {
            ConfirmationContent(question, confirmLabel, cancelLabel) { approved ->
                // Se quita la ventana después del click, no dentro de él (como hacían las Views).
                mainHandler.post {
                    hideConfirmation()
                    onDecision(approved)
                }
            }
        }
    }

    override fun hideConfirmation() = confirmation.hide()

    override fun showReplyCard(state: ReplyCardState, callbacks: ReplyCardCallbacks) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { showReplyCard(state, callbacks) }
            return
        }
        val previous = replyState
        // Los clics llegan al coordinador fuera del manejador del clic (como la confirmación).
        // Cada showReplyCard crea su envoltorio: solo el vigente deja pasar, y solo la primera
        // elección o cierre (evita clics dobles).
        val wrapper = object : ReplyCardCallbacks {
            var used = false
            fun deliver(final: Boolean, action: () -> Unit) {
                mainHandler.post {
                    if (replyState == null || replyCallbacks !== this) return@post
                    if (final) {
                        if (used) return@post
                        used = true
                    }
                    action()
                }
            }
            override fun onReplyChosen(text: String) = deliver(true) { callbacks.onReplyChosen(text) }
            override fun onVoiceReply() = deliver(false) { callbacks.onVoiceReply() }
            override fun onDismiss() = deliver(true) { callbacks.onDismiss() }
        }
        replyCallbacks = wrapper
        replyState = state
        if (replyCard.isShown) {
            // Mismo contenido observable: no se recrea la ventana.
            ReplyCardModel.transitionAnnouncement(previous, state)?.let { replyCard.announce(it) }
            return
        }
        val params = WindowManager.LayoutParams(
            context.resources.displayMetrics.widthPixels - dp(24),
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // Bajo el heads-up de WhatsApp (~5 s) para que no tape la tarjeta.
            y = dp(112)
        }
        replyCard.show(params, afterShown = { it.announceForAccessibility(ReplyCardModel.announcement(state)) }) {
            val s = replyState
            val c = replyCallbacks
            if (s != null && c != null) ReplyCardContent(s, c)
        }
    }

    override fun hideReplyCard() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { hideReplyCard() }
            return
        }
        replyCard.hide()
        replyState = null
        replyCallbacks = null
    }

    // ── Modo Simple (T-44) ───────────────────────────────────────────────────────

    override fun showSimpleScreen(state: SimpleScreenState, callbacks: SimpleScreenCallbacks) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { showSimpleScreen(state, callbacks) }
            return
        }
        // Los clics llegan al modo fuera del manejador del clic y solo desde el envoltorio vigente
        // (un clic de una pantalla anterior se descarta). Los toques dobles los filtra el modo.
        val wrapper = object : SimpleScreenCallbacks {
            fun deliver(action: () -> Unit) {
                mainHandler.post { if (simpleCallbacks === this) action() }
            }
            override fun onOptionChosen(option: SimpleOption) = deliver { callbacks.onOptionChosen(option) }
            override fun onVoice() = deliver { callbacks.onVoice() }
            override fun onExit() = deliver { callbacks.onExit() }
        }
        simpleCallbacks = wrapper
        simpleState = state
        simpleActive = true
        when (state) {
            is SimpleScreenState.Showing -> simpleLight = state.level == com.aura.mvp.engine.contracts.SimplifyLevel.LIGHT
            is SimpleScreenState.Preparing -> simpleLight = state.level == com.aura.mvp.engine.contracts.SimplifyLevel.LIGHT
            is SimpleScreenState.Unavailable -> simpleLight = state.level == com.aura.mvp.engine.contracts.SimplifyLevel.LIGHT
            is SimpleScreenState.Working -> Unit
        }
        val kind = SimpleWindowPolicy.kindFor(state, simpleKind)
        if (kind == SimpleWindowKind.NONE) {
            simpleWindow.hide()
            simpleKind = null
            return
        }
        if (simpleWindow.isShown && simpleKind == kind) {
            // Misma ventana: solo cambia el contenido.
            simpleWindow.announce(SimplePresentation.announcement(state))
            return
        }
        simpleKind = kind
        val params = if (kind == SimpleWindowKind.FULL_SCREEN) {
            WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
        } else {
            WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                // Sobre la navegación por gestos.
                y = dp(16)
            }
        }
        simpleWindow.show(params, afterShown = { it.announceForAccessibility(SimplePresentation.announcement(state)) }) {
            val s = simpleState
            val c = simpleCallbacks
            if (s != null && c != null) SimpleScreenContent(s, c)
        }
    }

    /**
     * Mientras un gesto de AURA cruza hacia la app, la ventana del modo Simple se vuelve intocable
     * (FLAG_NOT_TOUCHABLE) pero sigue puesta: así el toque llega a la app y la app no se ve.
     */
    fun setSimpleTouchable(touchable: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { setSimpleTouchable(touchable) }
            return
        }
        simpleWindow.updateFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, set = !touchable)
    }

    override fun hideSimpleScreen() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { hideSimpleScreen() }
            return
        }
        simpleWindow.hide()
        simpleKind = null
        simpleState = null
        simpleCallbacks = null
        simpleActive = false
        simpleLight = false
    }

    /** Quita solo la ventana (el modo sigue activo): avisos y confirmaciones siguen en la capa de accesibilidad. */
    override fun suspendSimpleScreen() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { suspendSimpleScreen() }
            return
        }
        simpleWindow.hide()
        simpleKind = null
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    /** Una ventana con un ComposeView y su ciclo de vida propio. */
    private inner class ComposeWindow(private val target: () -> Pair<WindowManager, Int>? = { null }) {
        private var wm: WindowManager = windowManager
        private var view: ComposeView? = null
        private var owner: OverlayLifecycleOwner? = null

        fun show(
            params: WindowManager.LayoutParams,
            afterShown: (View) -> Unit = {},
            content: @Composable () -> Unit,
        ) {
            hide()
            target()?.let { (manager, type) -> wm = manager; params.type = type } ?: run { wm = windowManager }
            val newOwner = OverlayLifecycleOwner()
            val composeView = ComposeView(context).apply {
                setViewTreeLifecycleOwner(newOwner)
                setViewTreeSavedStateRegistryOwner(newOwner)
                setViewTreeViewModelStoreOwner(newOwner)
                setContent { CompositionLocalProvider(LocalIndication provides ripple()) { content() } }
            }
            try {
                wm.addView(composeView, params)
                newOwner.resume()
                view = composeView
                owner = newOwner
                afterShown(composeView)
            } catch (e: Exception) {
                Timber.e(e, "ComposeOverlayHost: no se pudo mostrar la ventana")
                newOwner.destroy()
            }
        }

        val isShown: Boolean get() = view != null

        /** Pone o quita [flag] en la ventana puesta (si hay). */
        fun updateFlags(flag: Int, set: Boolean) {
            val v = view ?: return
            val lp = v.layoutParams as? WindowManager.LayoutParams ?: return
            val updated = if (set) lp.flags or flag else lp.flags and flag.inv()
            if (updated == lp.flags) return
            lp.flags = updated
            // Ventana de aplicación (sin servicio): Android 12+ solo deja pasar toques bajo ventanas con opacidad <= 0.8.
            if (flag == WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE && lp.type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) {
                lp.alpha = if (set) 0.8f else 1f
            }
            runCatching { wm.updateViewLayout(v, lp) }
        }

        fun announce(text: String) { view?.let { v -> v.post { v.announceForAccessibility(text) } } }

        fun hide() {
            view?.let { runCatching { wm.removeView(it) } }
            owner?.destroy()
            view = null
            owner = null
        }
    }
}

@Composable
private fun ResultBannerContent(banner: ResultBanner, onTap: () -> Unit) {
    val background = when (banner.kind) {
        BannerKind.NEUTRAL -> AuraPalette.INFO
        BannerKind.SUCCESS -> AuraPalette.SUCCESS
        BannerKind.ERROR -> AuraPalette.ERROR
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(background))
            .clickable(role = Role.Button, onClick = onTap)
            .semantics(mergeDescendants = true) { contentDescription = banner.contentDescription }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            modifier = Modifier.clearAndSetSemantics { },
            text = banner.displayText,
            color = Color(AuraPalette.ON_SEMANTIC),
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ConfirmationContent(
    question: String,
    confirmLabel: String = AuraTexts.CONFIRM,
    cancelLabel: String = AuraTexts.CANCEL,
    onDecision: (Boolean) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scheme = remember { AuraPalette.scheme(context) }
    val maxHeight = with(LocalDensity.current) { (context.resources.displayMetrics.heightPixels * 0.55f).toDp() }
    val stacked = LocalDensity.current.fontScale > 1.4f
    val shape = RoundedCornerShape(20.dp)

    Box(Modifier.fillMaxWidth().heightIn(max = maxHeight).verticalScroll(rememberScrollState())) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Color(AuraPalette.withAlpha(scheme.surface, 205)), shape)
                .border(1.dp, Color(scheme.onSurfaceVariant), shape)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Text(
                text = question,
                color = Color(scheme.onSurface),
                fontSize = 21.sp,
                modifier = Modifier.padding(bottom = 10.dp).semantics { heading() }
            )
            if (stacked) {
                Column {
                    DecisionButton(confirmLabel, AuraPalette.CONFIRM, Modifier.fillMaxWidth()) { onDecision(true) }
                    DecisionButton(cancelLabel, AuraPalette.CANCEL, Modifier.fillMaxWidth()) { onDecision(false) }
                }
            } else {
                Row {
                    DecisionButton(confirmLabel, AuraPalette.CONFIRM, Modifier.weight(1f)) { onDecision(true) }
                    DecisionButton(cancelLabel, AuraPalette.CANCEL, Modifier.weight(1f)) { onDecision(false) }
                }
            }
        }
    }
}

/**
 * Réplica del Button de la vista anterior (tema Material de plataforma): alto mínimo 68 dp contando
 * los 6 dp de margen interno arriba y abajo, 4 dp a los lados, esquina de 2 dp, 20 sp sin mayúsculas.
 */
@Composable
private fun DecisionButton(label: String, color: Int, modifier: Modifier, onClick: () -> Unit) {
    // Los 68 dp completos son tocables; el margen de 6 dp solo es dibujo.
    Box(
        modifier
            .padding(3.dp)
            .heightIn(min = 68.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color(color))
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = Color(AuraPalette.ON_SEMANTIC),
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
        }
    }
}
