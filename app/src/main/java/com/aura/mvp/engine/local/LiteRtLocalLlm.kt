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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Runtime local sobre LiteRT-LM (puerto de `LiteRtLlm` del spike). Un [Mutex] serializa
 * cargar/generar/cerrar para no cerrar el motor durante una generación. Todo corre en Dispatchers.Default.
 */
class LiteRtLocalLlm(private val context: Context) : LocalLlm {

    private val mutex = Mutex()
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
                    runCatching { conversation.close() }
                }
            }
        }

    override fun cancel() {
        runCatching { activeConversation?.cancelProcess() }
    }

    override fun close() {
        cancel()
        // Espera a que una generación en curso suelte el motor; si no hay ninguna, no bloquea.
        runBlocking { mutex.withLock { closeInternal() } }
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
