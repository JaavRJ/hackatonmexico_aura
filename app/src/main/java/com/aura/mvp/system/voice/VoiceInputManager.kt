package com.aura.mvp.system.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import timber.log.Timber

/**
 * Wrapper sobre [SpeechRecognizer] de Android.
 *
 * Proporciona reconocimiento de voz en tiempo real con callbacks
 * para resultados parciales (transcripción en vivo) y resultado final.
 *
 * Debe instanciarse y usarse únicamente desde el hilo principal (Main thread).
 */
class VoiceInputManager(private val context: Context) {

    private var recognizer: SpeechRecognizer? = null

    /** true si el reconocedor está actualmente escuchando. */
    var isListening: Boolean = false
        private set

    /**
     * Verifica si el dispositivo tiene capacidad de reconocimiento de voz.
     */
    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    /**
     * Inicia la escucha de voz.
     *
     * @param onPartial Llamado con el texto parcial mientras el usuario habla.
     * @param onFinal   Llamado con el texto final cuando el usuario deja de hablar.
     * @param onError   Llamado con el código de error si falla el reconocimiento.
     */
    fun startListening(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (Int) -> Unit
    ) {
        if (isListening) {
            Timber.w("VoiceInputManager: ya está escuchando, ignorando llamada")
            return
        }

        recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {

                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                    Timber.d("VoiceInputManager: listo para escuchar")
                }

                override fun onBeginningOfSpeech() {
                    Timber.d("VoiceInputManager: el usuario empezó a hablar")
                }

                override fun onRmsChanged(rmsdB: Float) {
                    // Nivel de volumen — no se usa por ahora
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    isListening = false
                    Timber.d("VoiceInputManager: fin de voz detectado")
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull() ?: ""
                    Timber.d("VoiceInputManager: resultado final = '$text'")
                    if (text.isNotBlank()) onFinal(text)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull() ?: ""
                    if (text.isNotBlank()) {
                        Timber.d("VoiceInputManager: resultado parcial = '$text'")
                        onPartial(text)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onError(error: Int) {
                    isListening = false
                    Timber.w("VoiceInputManager: error $error (${describeError(error)})")
                    onError(error)
                }
            })
        }

        val silenceLengthMs = 3500L
        val possiblyCompleteMs = 2500L
        val minLengthMs = 3000L

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)

            // Umbrales de silencio extendidos para adultos mayores (3.5s de pausa permitida)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silenceLengthMs)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, possiblyCompleteMs)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, minLengthMs)

            // Compatibilidad para variantes OEM (Xiaomi MIUI, Samsung, etc.)
            putExtra("android.speech.extras.SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS", silenceLengthMs)
            putExtra("android.speech.extra.SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS", silenceLengthMs)
            putExtra("android.speech.extras.SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS", possiblyCompleteMs)
            putExtra("android.speech.extra.SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS", possiblyCompleteMs)
            putExtra("android.speech.extras.SPEECH_INPUT_MINIMUM_LENGTH_MILLIS", minLengthMs)
            putExtra("android.speech.extra.SPEECH_INPUT_MINIMUM_LENGTH_MILLIS", minLengthMs)

            putExtra("android.speech.extras.SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS", silenceLengthMs.toInt())
            putExtra("android.speech.extra.SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS", silenceLengthMs.toInt())
        }

        recognizer?.startListening(intent)
        Timber.i("VoiceInputManager: escucha iniciada")
    }

    /**
     * Detiene la escucha activa y libera el reconocedor.
     */
    fun stopListening() {
        recognizer?.stopListening()
        recognizer?.destroy()
        recognizer = null
        isListening = false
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
