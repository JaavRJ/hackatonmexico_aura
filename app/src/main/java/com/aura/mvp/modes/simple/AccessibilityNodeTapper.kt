package com.aura.mvp.modes.simple

import com.aura.mvp.engine.contracts.ScreenStabilizer
import com.aura.mvp.orchestration.PostActionSettler
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.system.accessibility.AuraAccessibilityService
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

    override suspend fun tap(nodeId: String, state: com.aura.mvp.system.accessibility.ScreenState): Boolean {
        val service = AuraAccessibilityService.instance ?: return false
        if (AuraAccessibilityService.isSuspended) return false
        val action = AgentAction.TapElement(nodeId)
        // Pausa mínima para que el bloqueo táctil llegue a pintarse antes del gesto (como el ejecutor).
        delay(LOCK_PAINT_MS)
        return try {
            settler.runAndSettle(action) {
                val dispatched = service.executeAction(action, state)
                service.awaitPendingGesture() ?: dispatched
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            Timber.w("SimpleMode: el toque falló (%s)", e::class.simpleName)
            settler.settleAfterFailure()
            false
        }
    }

    private companion object {
        const val LOCK_PAINT_MS = 100L
    }
}
