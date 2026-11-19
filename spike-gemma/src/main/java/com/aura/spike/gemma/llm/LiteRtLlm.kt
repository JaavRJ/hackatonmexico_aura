package com.aura.spike.gemma.llm

import android.content.Context
import android.os.SystemClock
import android.util.Log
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
 * Implementacion sobre LiteRT-LM (`com.google.ai.edge.litertlm:litertlm-android`).
 * API segun https://developers.google.com/edge/litert-lm/android : Engine -> Conversation -> sendMessageAsync.
 *
 * El runtime puede tardar ~10 s en inicializar, asi que todo corre fuera del hilo principal.
 * Un [Mutex] compartido serializa cargar/generar/cerrar para no cerrar el motor durante una generacion.
 */
class LiteRtLlm(private val context: Context) : LocalLlm {

    override val nombre = "LiteRT-LM litertlm-android"
    override val soportaGpu = true

    private val mutex = Mutex()
    private var engine: Engine? = null

    @Volatile private var conversacionActiva: Conversation? = null

    override suspend fun cargar(rutaModelo: String, backend: BackendLlm): Long =
        withContext(Dispatchers.Default) {
            mutex.withLock {
                cerrarInterno()
                val inicio = SystemClock.elapsedRealtime()
                val config = EngineConfig(
                    modelPath = rutaModelo,
                    backend = if (backend == BackendLlm.GPU) Backend.GPU() else Backend.CPU(),
                    maxNumTokens = MAX_TOKENS_CONTEXTO,
                    cacheDir = context.cacheDir.path
                )
                val nuevo = Engine(config)
                try {
                    nuevo.initialize()
                } catch (e: Throwable) {
                    runCatching { nuevo.close() }
                    throw e
                }
                engine = nuevo
                SystemClock.elapsedRealtime() - inicio
            }
        }

    override suspend fun generar(sistema: String, usuario: String): Generacion =
        withContext(Dispatchers.Default) {
            mutex.withLock {
                val motor = checkNotNull(engine) { "Modelo no cargado" }
                val config = ConversationConfig(
                    systemInstruction = Contents.of(sistema),
                    // Temperatura baja: se busca salida estable y JSON valido.
                    samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.2)
                )
                // La latencia total incluye la creacion de la conversacion (prefill del sistema puede ocurrir ahi).
                val inicio = SystemClock.elapsedRealtime()
                val conversacion = motor.createConversation(config)
                conversacionActiva = conversacion
                try {
                    val tras = SystemClock.elapsedRealtime() - inicio
                    var primerToken: Long? = null
                    var emisiones = 0
                    val sb = StringBuilder()
                    // Cada emision del Flow deberia ser un fragmento nuevo (ejemplo oficial); se registran las
                    // longitudes de las primeras para detectar si en realidad son acumuladas.
                    conversacion.sendMessageAsync(usuario).collect { mensaje ->
                        if (primerToken == null) primerToken = SystemClock.elapsedRealtime() - inicio
                        val fragmento = mensaje.contents.contents
                            .filterIsInstance<Content.Text>()
                            .joinToString("") { it.text }
                        if (emisiones < EMISIONES_A_REGISTRAR) {
                            Log.d(TAG, "emision#$emisiones len=${fragmento.length} acumulado_previo=${sb.length}")
                        }
                        emisiones++
                        sb.append(fragmento)
                    }
                    Log.d(TAG, "crear_conversacion_ms=$tras emisiones=$emisiones")
                    Generacion(
                        texto = sb.toString(),
                        primerTokenMs = primerToken,
                        latenciaTotalMs = SystemClock.elapsedRealtime() - inicio,
                        tokensPorSegundo = null // el runtime no lo da sin activar benchmark; lo estima el runner
                    )
                } finally {
                    conversacionActiva = null
                    runCatching { conversacion.close() }
                }
            }
        }

    override fun cancelar() {
        runCatching { conversacionActiva?.cancelProcess() }
    }

    override fun cerrar() {
        cancelar()
        // Espera a que una generacion en curso suelte el motor; si no hay ninguna, no bloquea.
        runBlocking { mutex.withLock { cerrarInterno() } }
    }

    private fun cerrarInterno() {
        runCatching { engine?.close() }
        engine = null
    }

    private companion object {
        const val TAG = "AuraSpikeGemma"

        /** Contexto suficiente para el prompt de ~50 nodos (~2-3 k tokens) mas la salida. */
        const val MAX_TOKENS_CONTEXTO = 4096
        const val EMISIONES_A_REGISTRAR = 3
    }
}
