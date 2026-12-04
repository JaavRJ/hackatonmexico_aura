package com.aura.mvp.engine.fakes

import com.aura.mvp.engine.contracts.ScreenSignature
import com.aura.mvp.engine.contracts.ScreenSimplifier
import com.aura.mvp.engine.contracts.SimpleDatum
import com.aura.mvp.engine.contracts.SimpleOption
import com.aura.mvp.engine.contracts.SimpleResult
import com.aura.mvp.engine.contracts.SimpleScreen
import com.aura.mvp.engine.contracts.SimpleScreenCache
import com.aura.mvp.engine.contracts.SimpleScreenCallbacks
import com.aura.mvp.engine.contracts.SimpleScreenHost
import com.aura.mvp.engine.contracts.SimpleScreenState
import com.aura.mvp.engine.contracts.SimplifyLevel
import com.aura.mvp.engine.contracts.TaskResultReader
import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState

/** Fakes compartidos de la Fase 4 (contratos de engine/contracts/SimpleScreen.kt). */

/** Pantalla de banco de prueba (PLAN §3): saldo, pagar, transferir, ayuda, más ruido no clicable. */
fun sampleBankState(balance: String = "$4,820") = ScreenState(
    activePackage = "mx.banco.demo",
    activeActivity = "HomeActivity",
    nodes = listOf(
        ScreenNode("n0", text = "Mi Banco", className = "android.widget.TextView"),
        ScreenNode("n1", text = "Saldo disponible", className = "android.widget.TextView"),
        ScreenNode("n2", text = balance, className = "android.widget.TextView", viewIdResourceName = "mx.banco.demo:id/balance"),
        ScreenNode("n3", text = "Pagar servicios", className = "android.widget.Button", isClickable = true, viewIdResourceName = "mx.banco.demo:id/pay"),
        ScreenNode("n4", text = "Transferir", className = "android.widget.Button", isClickable = true, viewIdResourceName = "mx.banco.demo:id/transfer"),
        ScreenNode("n5", text = "Ayuda", className = "android.widget.Button", isClickable = true, viewIdResourceName = "mx.banco.demo:id/help"),
        ScreenNode("n6", text = "Promociones de temporada", className = "android.widget.TextView"),
        ScreenNode("n7", contentDescription = "Menú", className = "android.widget.ImageButton", isClickable = true)
    )
)

/** Lo que debería devolver un buen simplificador para [sampleBankState]. */
fun sampleBankScreen() = SimpleScreen(
    title = "Mi Banco",
    data = listOf(SimpleDatum("Tu saldo", "$4,820", "n2")),
    options = listOf(
        SimpleOption("Pagar un servicio", goal = "pagar un servicio", nodeId = "n3"),
        SimpleOption("Enviar dinero", goal = "transferir dinero", nodeId = "n4", sensitive = true),
        SimpleOption("Hablar con el banco", nodeId = "n5")
    ),
    guidedQuestion = "¿Quieres ver tu saldo o pagar algo?"
)

class FakeScreenSimplifier(
    var result: SimpleScreen? = sampleBankScreen(),
    override val isLocal: Boolean = false
) : ScreenSimplifier {
    val calls = mutableListOf<Pair<ScreenState, SimplifyLevel>>()
    override suspend fun simplify(state: ScreenState, level: SimplifyLevel): SimpleScreen? {
        calls += state to level
        return result
    }
}

/** Sin reubicar nodos: devuelve la pantalla tal cual se guardó (los fakes de pantalla no cambian sus ids). */
class InMemorySimpleScreenCache : SimpleScreenCache {
    val entries = mutableMapOf<ScreenSignature, SimpleScreen>()
    override fun get(signature: ScreenSignature, state: ScreenState) = entries[signature]
    override fun put(signature: ScreenSignature, screen: SimpleScreen, state: ScreenState) { entries[signature] = screen }
    override fun invalidate(packageName: String) { entries.keys.removeAll { it.packageName == packageName } }
}

class FakeSimpleScreenHost : SimpleScreenHost {
    val shown = mutableListOf<SimpleScreenState>()
    var callbacks: SimpleScreenCallbacks? = null
    var visible = false
    val current: SimpleScreenState? get() = shown.lastOrNull()?.takeIf { visible }
    override fun showSimpleScreen(state: SimpleScreenState, callbacks: SimpleScreenCallbacks) {
        shown += state
        this.callbacks = callbacks
        visible = true
    }
    override fun hideSimpleScreen() { visible = false }
}

/** Lector de resultado: devuelve [result] y anota qué se le pidió. */
class FakeTaskResultReader(
    var result: SimpleResult? = SimpleResult("Tienes $4,820 en tu cuenta.", listOf(SimpleDatum("Tienes en tu cuenta", "$4,820", "n2")))
) : TaskResultReader {
    val calls = mutableListOf<Pair<String, ScreenState>>()
    val done = mutableListOf<String?>()
    override suspend fun read(goal: String, state: ScreenState, done: String?): SimpleResult? {
        calls += goal to state
        this.done += done
        return result
    }
}
