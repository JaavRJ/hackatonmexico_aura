package com.aura.mvp.orchestration.agent

import com.aura.mvp.BuildConfig
import com.aura.mvp.engine.contracts.StepRequest
import com.aura.mvp.engine.model.GeminiModel
import com.aura.mvp.engine.model.GroqModel
import com.aura.mvp.engine.model.ModelRouter
import com.aura.mvp.system.accessibility.ScreenState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import timber.log.Timber
import java.util.concurrent.TimeUnit

/**
 * Fachada fina sobre [ModelRouter]: proveedor primario configurable con fallback, usando
 * la API REST OpenAI-compatible de Gemini y Groq (ver engine/model/).
 *
 * @param groqApiKey The Groq API key (defaults to BuildConfig.GROQ_API_KEY)
 * @param geminiApiKey The Gemini API key (defaults to BuildConfig.GEMINI_API_KEY)
 */
class LLMGateway(
    groqApiKey: String = BuildConfig.GROQ_API_KEY,
    geminiApiKey: String = BuildConfig.GEMINI_API_KEY,
    httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build(),
    geminiUrl: String = GeminiModel.GEMINI_BASE_URL,
    groqUrl: String = GroqModel.GROQ_BASE_URL,
    primaryProvider: String = BuildConfig.LLM_PRIMARY_PROVIDER,
    geminiModels: List<String> = BuildConfig.GEMINI_MODELS.split(","),
    groqModels: List<String> = BuildConfig.GROQ_MODELS.split(",")
) {
    private val router = ModelRouter.forProviders(
        primaryProvider = primaryProvider,
        gemini = if (geminiApiKey.isNotBlank()) GeminiModel.forModels(geminiApiKey, geminiModels, httpClient, geminiUrl) else emptyList(),
        groq = if (groqApiKey.isNotBlank()) GroqModel.forModels(groqApiKey, groqModels, httpClient, groqUrl) else emptyList()
    )

    /**
     * Decides the next action based on the current screen state and goal.
     *
     * @return The [AgentAction] to execute (lanza IOException si ningún modelo da una acción válida)
     */
    suspend fun decideNextStep(
        goal: String,
        screenState: ScreenState,
        stepHistory: List<String> = emptyList()
    ): AgentAction? = withContext(Dispatchers.IO) {
        Timber.d("LLMGateway: sending request — nodes=${screenState.nodes.size}, steps=${stepHistory.size}")

        try {
            val action = router.decideNextStep(StepRequest(goal, screenState, stepHistory))

            Timber.i("LLMGateway: decided → ${action?.let { it::class.simpleName }}")
            action
        } catch (e: kotlinx.coroutines.CancellationException) {
            Timber.i("LLMGateway: petición cancelada por el usuario")
            throw e
        } catch (e: Exception) {
            Timber.e(e, "LLMGateway: error calling LLM API")
            throw e
        }
    }

    /** Quick classification: is this a fast-path intent or does it need navigation? */
    suspend fun classifyIntent(transcript: String): IntentType = withContext(Dispatchers.IO) {
        router.classifyIntent(transcript)
    }
}

/**
 * Classification of user intent for routing.
 */
enum class IntentType {
    /** Can be resolved in a single call without navigation (open app, toggle setting) */
    FAST_PATH,
    /** Requires the full Perception-Action loop to navigate within an app */
    NAVIGATION
}
