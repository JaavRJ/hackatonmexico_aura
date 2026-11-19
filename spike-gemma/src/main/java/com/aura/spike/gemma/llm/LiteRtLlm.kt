package com.aura.spike.gemma.llm

import android.content.Context
import android.os.SystemClock
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Implementacion sobre LiteRT-LM (`com.google.ai.edge.litertlm:litertlm-android`).
 * API segun https://developers.google.com/edge/litert-lm/android : Engine -> Conversation -> sendMessageAsync.
 *
 * El runtime puede tardar ~10 s en inicializar, asi que todo corre fuera del hilo principal.
 */
class LiteRtLlm(private val context: Context) : LocalLlm {

    override val nombre = "LiteRT-LM litertlm-android"
    override val soportaGpu = true

    private var engine: Engine? = null

    override suspend fun cargar(rutaModelo: String, backend: BackendLlm): Long =
        withContext(Dispatchers.Default) {
            cerrar()
            val inicio = SystemClock.elapsedRealtime()
            val config = EngineConfig(
                modelPath = rutaModelo,
                backend = if (backend == BackendLlm.GPU) Backend.GPU() else Backend.CPU(),
                maxNumTokens = MAX_TOKENS_CONTEXTO,
                cacheDir = context.cacheDir.path
            )
            val nuevo = Engine(config)
            nuevo.initialize()
            engine = nuevo
            SystemClock.elapsedRealtime() - inicio
        }

    override suspend fun generar(sistema: String, usuario: String): Generacion =
        withContext(Dispatchers.Default) {
            val motor = checkNotNull(engine) { "Modelo no cargado" }
            val config = ConversationConfig(
                systemInstruction = Contents.of(sistema),
                // Temperatura baja: se busca salida estable y JSON valido.
                samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.2)
            )
            motor.createConversation(config).use { conversacion ->
                val inicio = SystemClock.elapsedRealtime()
                var primerToken: Long? = null
                val sb = StringBuilder()
                // Cada emision del Flow es un fragmento de la respuesta (ejemplo oficial: print(it.toString())).
                conversacion.sendMessageAsync(usuario).collect { fragmento ->
                    if (primerToken == null) primerToken = SystemClock.elapsedRealtime() - inicio
                    sb.append(fragmento.toString())
                }
                Generacion(
                    texto = sb.toString(),
                    primerTokenMs = primerToken,
                    latenciaTotalMs = SystemClock.elapsedRealtime() - inicio,
                    tokensPorSegundo = null // el runtime no lo da sin activar benchmark; lo estima el runner
                )
            }
        }

    override fun cerrar() {
        runCatching { engine?.close() }
        engine = null
    }

    private companion object {
        /** Contexto suficiente para el prompt de ~50 nodos (~2-3 k tokens) mas la salida. */
        const val MAX_TOKENS_CONTEXTO = 4096
    }
}
