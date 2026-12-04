package com.aura.mvp.system.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import timber.log.Timber

/**
 * Wrapper sobre [SpeechRecognizer] de Android con soporte para escucha continua.
 *
 * En Android, el motor de voz estándar corta la sesión tras una breve pausa de ~400ms.
 * Para adultos mayores que hablan con pausas para pensar, este gestor:
 * 1. Acumula las frases habladas en segmentos continuos sin perder lo que ya dijo.
 * 2. Mantiene el micrófono abierto mientras el usuario esté en la pantalla.
 * 3. Delega el tiempo de auto-envío por silencio al llamador (ej. 4.5 segundos).
 */
class VoiceInputManager(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    /** true si el micrófono está capturando audio activamente. */
    var isListening: Boolean = false
        private set

    private var shouldKeepListening: Boolean = false
    private val accumulatedSentence = StringBuilder()

    /** Token de sesión: cualquier callback de una sesión anterior se ignora (evita reconocedores zombi). */
    @Volatile
    private var sessionId: Int = 0

    /**
     * Verifica si el dispositivo tiene capacidad de reconocimiento de voz.
     */
    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    /**
     * Inicia la escucha continua de voz.
     *
     * @param onTextUpdated Llamado cada vez que cambia el texto (parcial o segmento completo).
     * @param onError       Llamado solo ante errores irrecuperables (permisos, audio hardware).
     */
    fun startListening(
        onTextUpdated: (String) -> Unit,
        onError: (Int) -> Unit
    ) {
        if (isListening || shouldKeepListening) {
            Timber.w("VoiceInputManager: ya está en modo escucha")
            return
        }

        shouldKeepListening = true
        accumulatedSentence.clear()
        sessionId++

        createAndStartRecognizer(sessionId, onTextUpdated, onError)
    }

    private fun createAndStartRecognizer(
        session: Int,
        onTextUpdated: (String) -> Unit,
        onError: (Int) -> Unit
    ) {
        if (!shouldKeepListening || session != sessionId) return

        try {
            releaseRecognizer()

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX")
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, com.aura.mvp.system.settings.AssistantPreferences(context).silenceSeconds * 1000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, com.aura.mvp.system.settings.AssistantPreferences(context).silenceSeconds * 1000L)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }

            recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(object : RecognitionListener {

                    /** true si este callback pertenece a una sesión ya cerrada (reconocedor zombi). */
                    private fun isStale(): Boolean = session != sessionId || !shouldKeepListening

                    override fun onReadyForSpeech(params: Bundle?) {
                        if (isStale()) return
                        isListening = true
                        Timber.d("VoiceInputManager: listo para escuchar")
                    }

                    override fun onBeginningOfSpeech() {
                        if (isStale()) return
                        Timber.d("VoiceInputManager: voz detectada")
                    }

                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        if (isStale()) return
                        isListening = false
                        Timber.d("VoiceInputManager: fin de fragmento de voz")
                    }

                    override fun onResults(results: Bundle?) {
                        if (isStale()) return
                        isListening = false
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val chunk = matches?.firstOrNull()?.trim() ?: ""
                        Timber.d("VoiceInputManager: fragmento final = '$chunk'")

                        if (chunk.isNotBlank()) {
                            if (accumulatedSentence.isNotEmpty()) {
                                accumulatedSentence.append(" ")
                            }
                            accumulatedSentence.append(chunk)
                            val fullText = accumulatedSentence.toString().trim()
                            onTextUpdated(fullText)
                        }

                        // Si seguimos en modo escucha, reabrimos el micrófono para capturar la siguiente frase
                        mainHandler.post {
                            createAndStartRecognizer(session, onTextUpdated, onError)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        if (isStale()) return
                        val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val partialChunk = matches?.firstOrNull()?.trim() ?: ""
                        if (partialChunk.isNotBlank()) {
                            val liveText = if (accumulatedSentence.isEmpty()) {
                                partialChunk
                            } else {
                                "${accumulatedSentence} $partialChunk"
                            }
                            onTextUpdated(liveText.trim())
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}

                    override fun onError(error: Int) {
                        if (isStale()) return
                        isListening = false
                        Timber.w("VoiceInputManager: error $error (${describeError(error)})")

                        when (error) {
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                            SpeechRecognizer.ERROR_AUDIO -> {
                                stopListening()
                                onError(error)
                            }
                            // Silencio: reiniciamos con calma para no saturar el servicio de voz
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                            SpeechRecognizer.ERROR_NO_MATCH -> scheduleRestart(session, 400L, onTextUpdated, onError)
                            // Servicio ocupado: espera más para que se libere
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> scheduleRestart(session, 1200L, onTextUpdated, onError)
                            else -> scheduleRestart(session, 700L, onTextUpdated, onError)
                        }
                    }
                })
            }

            recognizer?.startListening(intent)
            Timber.d("VoiceInputManager: sesión iniciada")
        } catch (e: Exception) {
            Timber.e(e, "VoiceInputManager: error al iniciar SpeechRecognizer")
            stopListening()
            onError(SpeechRecognizer.ERROR_CLIENT)
        }
    }

    private fun scheduleRestart(
        session: Int,
        delayMs: Long,
        onTextUpdated: (String) -> Unit,
        onError: (Int) -> Unit
    ) {
        mainHandler.postDelayed({
            createAndStartRecognizer(session, onTextUpdated, onError)
        }, delayMs)
    }

    /** Cancela y destruye el reconocedor actual (si existe) sin lanzar callbacks. */
    private fun releaseRecognizer() {
        val current = recognizer ?: return
        recognizer = null
        try {
            current.setRecognitionListener(null)
            current.cancel()
            current.destroy()
        } catch (e: Exception) {
            Timber.w("VoiceInputManager: error al liberar reconocedor: ${e.message}")
        }
    }

    /**
     * Detiene la escucha de forma definitiva y libera el micrófono.
     * Invalida la sesión para que ningún callback tardío pueda disparar nada.
     */
    fun stopListening() {
        shouldKeepListening = false
        isListening = false
        sessionId++
        mainHandler.removeCallbacksAndMessages(null)
        releaseRecognizer()
        accumulatedSentence.clear()
        Timber.i("VoiceInputManager: escucha detenida")
    }

    private fun describeError(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "ERROR_AUDIO"
        SpeechRecognizer.ERROR_CLIENT -> "ERROR_CLIENT"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "ERROR_INSUFFICIENT_PERMISSIONS"
        SpeechRecognizer.ERROR_NETWORK -> "ERROR_NETWORK"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "ERROR_NETWORK_TIMEOUT"
        SpeechRecognizer.ERROR_NO_MATCH -> "ERROR_NO_MATCH"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "ERROR_RECOGNIZER_BUSY"
        SpeechRecognizer.ERROR_SERVER -> "ERROR_SERVER"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "ERROR_SPEECH_TIMEOUT"
        else -> "UNKNOWN($code)"
    }
}
