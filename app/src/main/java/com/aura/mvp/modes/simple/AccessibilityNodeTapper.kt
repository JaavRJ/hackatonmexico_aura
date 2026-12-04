package com.aura.mvp.modes.simple

import com.aura.mvp.engine.contracts.ScreenStabilizer
import com.aura.mvp.orchestration.PostActionSettler
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.system.accessibility.AuraAccessibilityService
import com.aura.mvp.system.accessibility.ScreenState
import com.aura.mvp.system.accessibility.resolveNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import timber.log.Timber

/**
 * Toque real con el servicio de accesibilidad, igual que el ejecutor del modo Normal: `executeAction`
 * comprueba que el nodo de la lectura siga siendo el mismo control (si la pantalla cambió, no toca) y
 * no hace nada con una app de banco al frente. Después espera a que la pantalla se asiente.
 */
class AccessibilityNodeTapper(stabilizer: ScreenStabilizer) : NodeTapper {

    private val settler = PostActionSettler(stabilizer)

    override var lastTapHadNoEffect: Boolean = false
        private set

    override suspend fun tap(nodeId: String, state: ScreenState, allowRetry: Boolean): Boolean {
        lastTapHadNoEffect = false
        val service = AuraAccessibilityService.instance ?: return false
        if (AuraAccessibilityService.isSuspended) return false
        val action = AgentAction.TapElement(nodeId)
        val node = state.resolveNode(nodeId)
        val innocuous = allowRetry && TapRetryPolicy.isInnocuous(node)
        // Pausa mínima para que el bloqueo táctil llegue a pintarse antes del gesto (como el ejecutor).
        delay(LOCK_PAINT_MS)
        // «Antes» justo antes de despachar (no la lectura previa a la confirmación).
        val before = fingerprintOrNull(service.captureScreenState())
        return try {
            var firstWasGesture = false
            val first = settler.runAndSettle(action) {
                val dispatched = service.executeAction(action, state, relocate = innocuous)
                val gesture = service.awaitPendingGesture()
                firstWasGesture = gesture != null
                gesture ?: dispatched
            }
            if (!first) return false // no se tocó nada: no hay nada que reintentar
            val afterFirst = fingerprintOrNull(service.captureScreenState())
            if (!TapRetryPolicy.screenUnchanged(before, afterFirst)) return true
            if (!TapRetryPolicy.mayRetry(node, allowRetry, firstWasGesture) || node == null) {
                lastTapHadNoEffect = true // acción delicada: solo se avisa
                return false
            }
            // La app ignoró el clic de accesibilidad (p. ej. un campo): un segundo intento con toque real.
            Timber.i("SimpleMode: la pantalla no cambió; reintento con toque real")
            settler.runAndSettle(action) {
                val acted = service.tapNodeAsGesture(node, state)
                service.awaitPendingGesture() ?: acted
            }
            val afterRetry = fingerprintOrNull(service.captureScreenState())
            if (TapRetryPolicy.screenUnchanged(before, afterRetry)) {
                lastTapHadNoEffect = true
                false
            } else true
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            Timber.w("SimpleMode: el toque falló (%s)", e::class.simpleName)
            settler.settleAfterFailure()
            false
        }
    }

    private fun fingerprintOrNull(state: ScreenState): Int? =
        if (state.nodes.isEmpty()) null else TapRetryPolicy.fingerprint(state)

    private companion object {
        const val LOCK_PAINT_MS = 100L
    }
}
