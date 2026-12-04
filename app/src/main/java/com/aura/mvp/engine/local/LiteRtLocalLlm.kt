package com.aura.mvp.engine.local

import android.content.Context
import android.os.SystemClock
import com.aura.mvp.engine.contracts.LocalBackend
import com.aura.mvp.engine.contracts.LocalLlm
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Runtime local sobre LiteRT-LM (puerto de `LiteRtLlm` del spike). Un [Mutex] serializa
 * cargar/generar/cerrar para no cerrar el motor durante una generación. Todo corre en Dispatchers.Default.
 *
 * [close] es asíncrono (no bloquea el hilo que lo llama, que suele ser el principal): marca el modelo como
 * no cargado, cancela la generación en curso y la memoria se libera al terminar la operación en curso.
 */
class LiteRtLocalLlm(private val context: Context) : LocalLlm {

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var engine: Engine? = null

    @Volatile private var activeConversation: Conversation? = null

    @Volatile override var isLoaded: Boolean = false
        private set

    override suspend fun load(modelPath: String, backend: LocalBackend): Long =
        withContext(Dispatchers.Default) {
            mutex.withLock {
                closeInternal()
                val start = SystemClock.elapsedRealtime()
                val config = EngineConfig(
                    modelPath = modelPath,
                    backend = if (backend == LocalBackend.GPU) Backend.GPU() else Backend.CPU(),
                    maxNumTokens = MAX_CONTEXT_TOKENS,
                    cacheDir = context.cacheDir.path
                )
                val fresh = Engine(config)
                try {
                    fresh.initialize()
                    // Si se canceló durante initialize(), el catch cierra el motor nuevo.
                    currentCoroutineContext().ensureActive()
                } catch (e: Throwable) {
                    runCatching { fresh.close() }
                    throw e
                }
                engine = fresh
                isLoaded = true
                SystemClock.elapsedRealtime() - start
            }
        }

    override suspend fun generate(system: String, user: String): String =
        withContext(Dispatchers.Default) {
            mutex.withLock {
                val motor = checkNotNull(engine) { "Modelo no cargado" }
                val config = ConversationConfig(
                    systemInstruction = Contents.of(system),
                    // Temperatura baja: salida estable y JSON válido.
                    samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.2)
                )
                val conversation = motor.createConversation(config)
                activeConversation = conversation
                try {
                    val sb = StringBuilder()
                    conversation.sendMessageAsync(user).collect { message ->
                        message.contents.contents
                            .filterIsInstance<Content.Text>()
                            .forEach { sb.append(it.text) }
                    }
                    sb.toString()
                } finally {
                    activeConversation = null
                    // Si salimos por excepción o cancelación, aborta lo que siga corriendo antes de cerrar.
                    runCatching { conversation.cancelProcess() }
                    runCatching { conversation.close() }
                }
            }
        }

    override fun cancel() {
        runCatching { activeConversation?.cancelProcess() }
    }

    override fun close() {
        isLoaded = false
        cancel()
        // Si un load() posterior ganó el mutex y ya cargó, no cerrar ese motor nuevo.
        scope.launch { mutex.withLock { if (!isLoaded) closeInternal() } }
    }

    private fun closeInternal() {
        runCatching { engine?.close() }
        engine = null
        isLoaded = false
    }

    private companion object {
        const val MAX_CONTEXT_TOKENS = 4096
    }
}
