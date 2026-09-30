package com.aura.mvp.presentation

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.lifecycleScope
import com.aura.mvp.BuildConfig
import com.aura.mvp.orchestration.SingleStepExecutor
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.LLMGateway
import com.aura.mvp.presentation.theme.AuraTheme
import com.aura.mvp.system.window.ConserjeAndroidService
import com.aura.mvp.system.window.TouchLockManager
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Activity transparente que aloja el BottomSheet del Conserje.
 *
 * Se lanza desde [ConserjeAndroidService] cuando el usuario toca el FAB flotante,
 * sin importar qué app esté en primer plano. El fondo es 100% transparente;
 * el BottomSheet de Compose se desliza desde abajo sobre el contenido existente.
 *
 * Ciclo de vida:
 *  - Aparece → muestra BottomSheet (Frame 2)
 *  - Usuario habla/escribe → confirmación (Frame 3) → llama a SingleStepExecutor
 *  - finish() mientras el executor corre (el overlay de progreso lo maneja ConserjeAndroidService)
 */
class ConserjeActivity : ComponentActivity() {

    private val executor by lazy {
        SingleStepExecutor(LLMGateway(BuildConfig.GROQ_API_KEY))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            // Fondo completamente transparente — el tema del manifest lo habilita
            AuraTheme {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    ConserjeBottomSheet(
                        onGoalReady = { goal -> handleGoal(goal) },
                        onDismiss = { finish() }
                    )
                }
            }
        }
    }

    private fun handleGoal(goal: String) {
        Timber.i("ConserjeActivity: goal recibido = '$goal'")

        val overlay = ConserjeAndroidService.overlay
        val touchLock = TouchLockManager(applicationContext)

        // Cierra el BottomSheet (la Activity se va)
        finish()

        // Frame 4: muestra el banner de progreso y activa el bloqueo táctil
        overlay?.hideFab()
        overlay?.showProgressBanner("Trabajando en eso...") {
            // × Cancelar — detiene la ejecución y regresa el FAB
            touchLock.unlockTouches()
            overlay.hideProgressBanner()
            overlay.showFab()
            Timber.i("ConserjeActivity: ejecución cancelada por el usuario")
        }
        touchLock.lockTouches("AURA trabajando... espera un momento")

        // Ejecuta el paso del agente en el scope de la aplicación (no de la Activity)
        lifecycleScope.launch {
            executor.executeOneStep(
                goal = goal,
                onComplete = { action, success ->
                    // Frame 5: libera el bloqueo y muestra resultado
                    touchLock.unlockTouches()
                    overlay?.hideProgressBanner()
                    overlay?.showFab()

                    val message = when {
                        action is AgentAction.RequestClarification -> action.message
                        action is AgentAction.DiagnoseAndLaunchApp -> {
                            if (success) "Abriendo la aplicación..." else "No encontré esa aplicación."
                        }
                        success -> "¡Listo!"
                        else -> "No pude completar esa acción. Intenta de nuevo."
                    }
                    overlay?.showResultBanner(message)
                    Timber.i("ConserjeActivity: completado — $message")
                },
                onError = { reason ->
                    touchLock.unlockTouches()
                    overlay?.hideProgressBanner()
                    overlay?.showFab()
                    overlay?.showResultBanner("Error: $reason")
                    Timber.e("ConserjeActivity: error — $reason")
                }
            )
        }
    }
}
