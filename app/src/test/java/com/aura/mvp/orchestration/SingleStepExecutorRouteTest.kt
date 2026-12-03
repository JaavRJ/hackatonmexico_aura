package com.aura.mvp.orchestration

import com.aura.mvp.engine.contracts.GoalRoute
import com.aura.mvp.engine.contracts.GoalRoutePolicy
import com.aura.mvp.engine.contracts.ScreenStabilizer
import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.LLMGateway
import com.aura.mvp.system.accessibility.AuraAccessibilityService
import com.aura.mvp.system.accessibility.ScreenNode
import com.aura.mvp.system.accessibility.ScreenState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.launch
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Los tres caminos de [GoalRoutePolicy] en [SingleStepExecutor], con una política falsa. */
@OptIn(ExperimentalCoroutinesApi::class)
class SingleStepExecutorRouteTest {
    private val service = mockk<AuraAccessibilityService>(relaxed = true)
    private val llm = mockk<LLMGateway>()
    private val stabilizer = object : ScreenStabilizer {
        override suspend fun awaitStable(quietMs: Long, timeoutMs: Long): Boolean = true
    }
    private val accion = AgentAction.DiagnoseAndLaunchApp("whatsapp")

    private val completadas = mutableListOf<Pair<AgentAction, Boolean>>()
    private val errores = mutableListOf<String>()
    private val estados = mutableListOf<String>()
    private val antes = mutableListOf<AgentAction>()
    private val aclaraciones = mutableListOf<String>()

    @BeforeEach fun preparar() {
        fijarServicio(service)
        fijarSuspendida(false)
        every { service.packageName } returns "com.aura.mvp"
        every { service.executeAction(any(), any()) } returns true
        coEvery { service.awaitPendingGesture() } returns true
        every { service.captureScreenState() } returns
            ScreenState(activePackage = "com.otra", nodes = listOf(ScreenNode("n0", text = "Hola")))
    }

    @AfterEach fun limpiar() {
        fijarServicio(null)
        fijarSuspendida(false)
    }

    private suspend fun SingleStepExecutor.ejecutar(goal: String = "haz algo") = processGoal(
        goal = goal,
        onClarificationNeeded = { aclaraciones += it },
        onBeforeActionExecution = { antes += it },
        onStepStatus = { estados += it },
        onComplete = { a, ok -> completadas += a to ok },
        onError = { errores += it },
    )

    private fun ejecutor(policy: GoalRoutePolicy) = SingleStepExecutor(llm, stabilizer, policy)

    private fun ejecutor(bloque: suspend (String, (String) -> Unit) -> GoalRoute) =
        ejecutor(object : GoalRoutePolicy {
            override suspend fun route(goal: String, onStatus: (String) -> Unit) = bloque(goal, onStatus)
        })

    // `instance` e `isSuspended` tienen setter privado (solo el servicio real los toca): se fijan por reflexión.
    private fun fijarServicio(valor: AuraAccessibilityService?) = fijar("instance", valor)
    private fun fijarSuspendida(valor: Boolean) = fijar("isSuspended", valor)
    private fun fijar(campo: String, valor: Any?) {
        AuraAccessibilityService::class.java.getDeclaredField(campo).apply { isAccessible = true }.set(null, valor)
    }

    @Test fun `Local ejecuta la accion y completa`() = runTest {
        ejecutor { _, _ -> GoalRoute.Local(accion, GoalRoute.Source.LOCAL_MODEL) }.ejecutar()
        assertEquals(listOf(accion), antes)
        assertEquals(listOf(accion to true), completadas)
        verify(exactly = 1) { service.executeAction(accion, null) }
        coVerify(exactly = 0) { llm.decideNextStep(any(), any(), any()) }
        assertTrue(errores.isEmpty())
    }

    @Test fun `Cloud entra al ciclo de navegacion`() = runTest {
        coEvery { llm.decideNextStep(any(), any(), any()) } returns AgentAction.RequestClarification("¿Cuál?")
        ejecutor { _, _ -> GoalRoute.Cloud }.ejecutar()
        coVerify(exactly = 1) { llm.decideNextStep("haz algo", any(), any()) }
        assertEquals(listOf("¿Cuál?"), aclaraciones)
        verify(exactly = 0) { service.executeAction(any(), any()) }
    }

    @Test fun `Unavailable avisa con el texto y no toca la pantalla`() = runTest {
        ejecutor { _, _ -> GoalRoute.Unavailable("Sin internet y sin modelo.") }.ejecutar()
        assertEquals(listOf("Sin internet y sin modelo."), errores)
        assertTrue(antes.isEmpty() && completadas.isEmpty())
        verify(exactly = 0) { service.executeAction(any(), any()) }
        verify(exactly = 0) { service.captureScreenState() }
        coVerify(exactly = 0) { llm.decideNextStep(any(), any(), any()) }
    }

    @Test fun `el estado de la politica llega a onStepStatus`() = runTest {
        ejecutor { _, onStatus -> onStatus("Pensando sin internet…"); GoalRoute.Unavailable("x") }.ejecutar()
        assertEquals(listOf("Pensando sin internet…"), estados)
    }

    @Test fun `cancelar durante route no ejecuta acciones`() = runTest {
        val espera = CompletableDeferred<GoalRoute>()
        val job = launch { ejecutor { _, _ -> espera.await() }.ejecutar() }
        runCurrent()
        job.cancel()
        advanceUntilIdle()
        assertTrue(job.isCancelled)
        assertTrue(antes.isEmpty() && completadas.isEmpty() && errores.isEmpty())
        verify(exactly = 0) { service.executeAction(any(), any()) }
    }

    @Test fun `sin servicio o suspendida la politica ni se consulta`() = runTest {
        var consultas = 0
        val politica = object : GoalRoutePolicy {
            override suspend fun route(goal: String, onStatus: (String) -> Unit): GoalRoute { consultas++; return GoalRoute.Cloud }
        }
        fijarServicio(null)
        ejecutor(politica).ejecutar()
        fijarServicio(service)
        fijarSuspendida(true)
        ejecutor(politica).ejecutar()
        assertEquals(0, consultas)
        assertEquals(2, errores.size)
    }

    @Test fun `la politica por defecto reproduce el camino rapido de las reglas`() = runTest {
        SingleStepExecutor(llm, stabilizer).ejecutar("Abre WhatsApp")
        assertEquals(listOf(AgentAction.DiagnoseAndLaunchApp("whatsapp") to true), completadas)
        verify(exactly = 1) { service.executeAction(AgentAction.DiagnoseAndLaunchApp("whatsapp"), null) }
    }
}
