package com.aura.mvp.modes.simple

import com.aura.mvp.engine.contracts.ScreenSignature
import com.aura.mvp.engine.contracts.ScreenSigner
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
class AccessibilityNodeTapper(
    stabilizer: ScreenStabilizer,
    private val signer: ScreenSigner
) : NodeTapper {

    private val settler = PostActionSettler(stabilizer)

    override var lastTapHadNoEffect: Boolean = false
        private set

    override suspend fun tap(nodeId: String, state: ScreenState): Boolean {
        lastTapHadNoEffect = false
        val service = AuraAccessibilityService.instance ?: return false
        if (AuraAccessibilityService.isSuspended) return false
        val action = AgentAction.TapElement(nodeId)
        val before = signatureOrNull(state)
        // Pausa mínima para que el bloqueo táctil llegue a pintarse antes del gesto (como el ejecutor).
        delay(LOCK_PAINT_MS)
        return try {
            val first = settler.runAndSettle(action) {
                val dispatched = service.executeAction(action, state, relocate = true)
                service.awaitPendingGesture() ?: dispatched
            }
            val after = signatureOrNull(service.captureScreenState())
            if (!TapRetryPolicy.screenUnchanged(before, after)) return first || after != null
            // Pantalla idéntica: la app ignoró el clic de accesibilidad. Segundo intento con un toque real.
            val target = state.resolveNode(nodeId) ?: return false
            Timber.i("SimpleMode: la pantalla no cambió; reintento con toque real")
            var retried = false
            settler.runAndSettle(action) {
                retried = service.tapNodeAsGesture(target, state)
                service.awaitPendingGesture() ?: retried
            }
            val afterRetry = signatureOrNull(service.captureScreenState())
            if (TapRetryPolicy.screenUnchanged(before, afterRetry)) {
                lastTapHadNoEffect = retried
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

    private fun signatureOrNull(state: ScreenState): ScreenSignature? =
        if (state.nodes.isEmpty()) null else runCatching { signer.signatureOf(state) }.getOrNull()

    private companion object {
        const val LOCK_PAINT_MS = 100L
    }
}
