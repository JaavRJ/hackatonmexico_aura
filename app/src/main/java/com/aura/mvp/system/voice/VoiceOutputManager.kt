package com.aura.mvp.system.voice

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import timber.log.Timber
import java.util.Locale

/**
 * Gestor de síntesis de voz (Text-to-Speech) para AURA.
 *
 * Utiliza el motor nativo de Android con:
 * - Español de México ("es-MX") con fallback a español general o del dispositivo.
 * - Velocidad pausada (0.88x) adaptada para la comprensión de adultos mayores.
 * - Limpieza de texto previa (remueve símbolos visuales, emojis y sintaxis técnica).
 * - Notificación secuencial para orquestar la apertura del micrófono sólo tras finalizar el habla (anti-eco).
 */
class VoiceOutputManager(context: Context) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var tts: TextToSpeech? = null
    private var isInitialized = false
    private var pendingSpeech: (() -> Unit)? = null

    private var activeOnStart: (() -> Unit)? = null
    private var activeOnDone: (() -> Unit)? = null

    var isSpeaking: Boolean = false
        private set

    init {
        try {
            tts = TextToSpeech(appContext, this)
        } catch (e: Exception) {
            Timber.e(e, "VoiceOutputManager: error instanciando TextToSpeech")
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts
            if (engine != null) {
                // Configurar idioma español
                val esMx = Locale("es", "MX")
                val langResult = engine.setLanguage(esMx)
                if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                    val esGeneric = Locale("es")
                    val res2 = engine.setLanguage(esGeneric)
                    if (res2 == TextToSpeech.LANG_MISSING_DATA || res2 == TextToSpeech.LANG_NOT_SUPPORTED) {
                        engine.setLanguage(Locale.getDefault())
                    }
                }

                // Ajustes de accesibilidad para adultos mayores
                engine.setSpeechRate(0.88f) // Habla un poco más pausada y clara
                engine.setPitch(1.0f)       // Tono natural

                setupUtteranceListener(engine)
                isInitialized = true
                Timber.i("VoiceOutputManager: motor TTS inicializado exitosamente en español")

                pendingSpeech?.invoke()
                pendingSpeech = null
            }
        } else {
            Timber.e("VoiceOutputManager: error al inicializar motor TTS (código $status)")
            isInitialized = false
        }
    }

    private fun setupUtteranceListener(engine: TextToSpeech) {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                isSpeaking = true
                mainHandler.post {
                    Timber.d("VoiceOutputManager: inicio de reproducción '$utteranceId'")
                    activeOnStart?.invoke()
                }
            }

            override fun onDone(utteranceId: String?) {
                isSpeaking = false
                mainHandler.post {
                    Timber.d("VoiceOutputManager: fin de reproducción '$utteranceId'")
                    val callback = activeOnDone
                    activeOnStart = null
                    activeOnDone = null
                    callback?.invoke()
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                isSpeaking = false
                mainHandler.post {
                    Timber.w("VoiceOutputManager: error en reproducción '$utteranceId'")
                    val callback = activeOnDone
                    activeOnStart = null
                    activeOnDone = null
                    callback?.invoke()
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                isSpeaking = false
                mainHandler.post {
                    Timber.w("VoiceOutputManager: error en reproducción '$utteranceId' (código $errorCode)")
                    val callback = activeOnDone
                    activeOnStart = null
                    activeOnDone = null
                    callback?.invoke()
                }
            }
        })
    }

    /**
     * Pronuncia el texto proporcionado.
     *
     * @param text     Texto a sintetizar. Se limpia automáticamente de markdown y símbolos visuales.
     * @param onStart  Callback invocado en el hilo principal cuando el audio comienza.
     * @param onDone   Callback invocado en el hilo principal cuando el audio termina (o ante error).
     */
    fun speak(
        text: String,
        onStart: (() -> Unit)? = null,
        onDone: (() -> Unit)? = null
    ) {
        val clean = cleanTextForSpeech(text)
        if (clean.isBlank()) {
            onDone?.invoke()
            return
        }

        if (!isInitialized) {
            Timber.d("VoiceOutputManager: encolando mensaje mientras TTS se inicializa...")
            pendingSpeech = {
                speak(clean, onStart, onDone)
            }
            return
        }

        val utteranceId = "aura_voice_${System.currentTimeMillis()}"
        activeOnStart = onStart
        activeOnDone = onDone

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }

        val result = tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (result != TextToSpeech.SUCCESS) {
            Timber.w("VoiceOutputManager: fallo al encolar habla (código $result)")
            isSpeaking = false
            onDone?.invoke()
        }
    }

    /**
     * Detiene de inmediato cualquier reproducción de voz en curso y limpia callbacks pendientes.
     */
    fun stop() {
        pendingSpeech = null
        activeOnStart = null
        val wasSpeaking = isSpeaking
        isSpeaking = false
        activeOnDone = null
        try {
            if (isInitialized) tts?.stop()
            if (wasSpeaking) {
                Timber.d("VoiceOutputManager: habla interrumpida")
            }
        } catch (e: Exception) {
            Timber.w(e, "VoiceOutputManager: error al llamar a tts.stop()")
        }
    }

    /**
     * Libera completamente los recursos de TextToSpeech.
     */
    fun shutdown() {
        stop()
        try {
            tts?.shutdown()
            tts = null
            isInitialized = false
            Timber.i("VoiceOutputManager: TTS liberado")
        } catch (e: Exception) {
            Timber.w(e, "VoiceOutputManager: error al liberar TTS")
        }
    }

    /**
     * Adapta texto escrito a habla natural para adultos mayores:
     * - Remueve símbolos de UI (✓, *, #, etc.).
     * - Limpia etiquetas de error o JSON.
     * - Suaviza frases comunes.
     */
    fun cleanTextForSpeech(raw: String): String {
        return raw
            .replace("✓", "")
            .replace(Regex("(?i)^error:\\s*"), "Hubo un problema: ")
            .replace(Regex("[\\[\\]\\*\\_#`~]"), "")
            .replace(Regex("\\bn\\d+\\b"), "") // Remueve IDs técnicos como n0, n12
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
