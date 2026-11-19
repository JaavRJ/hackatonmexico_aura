package com.aura.spike.gestos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

const val TAG = "AuraSpikeGestos"

/**
 * Cuadro procesado. [blend] es null si no se detecto rostro.
 * [latenciaMs] = desde que se envio el cuadro a MediaPipe hasta recibir el resultado.
 */
class ResultadoCuadro(val blend: Map<String, Float>?, val tsMs: Long, val latenciaMs: Float)

/**
 * Face Landmarker en modo LIVE_STREAM + analizador de CameraX (cuadros ~320x240, solo el ultimo).
 * Los resultados llegan en un hilo de MediaPipe a traves de [onResultado].
 */
class DetectorCara(
    context: Context,
    private val onResultado: (ResultadoCuadro) -> Unit,
) {
    private val appContext = context.applicationContext
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private var landmarker: FaceLandmarker? = null
    private var provider: ProcessCameraProvider? = null
    private var analisis: ImageAnalysis? = null

    @Volatile
    private var ultimoTs = -1L

    /** Se activa en detener(); evita crear el landmarker si el listener de CameraX llega tarde. */
    @Volatile
    private var cerrado = false

    /** Cuadros enviados a MediaPipe (para estimar los descartados por estar ocupado). */
    val cuadrosEnviados = java.util.concurrent.atomic.AtomicLong(0)

    private fun crearLandmarker(): FaceLandmarker {
        val base = BaseOptions.builder().setModelAssetPath("face_landmarker.task").build()
        val opciones = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumFaces(1)
            .setOutputFaceBlendshapes(true)
            .setResultListener { r, _ -> alResultado(r) }
            .setErrorListener { e -> Log.e(TAG, "Error de MediaPipe", e) }
            .build()
        return FaceLandmarker.createFromOptions(appContext, opciones)
    }

    private fun alResultado(r: FaceLandmarkerResult) {
        val ahora = SystemClock.uptimeMillis()
        val ts = r.timestampMs()
        val blend: Map<String, Float>? = r.faceBlendshapes().orElse(null)
            ?.firstOrNull()
            ?.associate { it.categoryName() to it.score() }
        onResultado(ResultadoCuadro(blend, ts, (ahora - ts).toFloat()))
    }

    /** Enlaza la camara frontal al ciclo de vida de [owner]. Llamar en el hilo principal. */
    fun iniciar(owner: LifecycleOwner, alListo: (Throwable?) -> Unit = {}) {
        val futuro = ProcessCameraProvider.getInstance(appContext)
        futuro.addListener({
            if (cerrado) return@addListener
            try {
                if (landmarker == null) landmarker = crearLandmarker()
                val p = futuro.get()
                val seleccion = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(320, 240), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                    )
                    .build()
                val a = ImageAnalysis.Builder()
                    .setResolutionSelector(seleccion)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                a.setAnalyzer(executor) { img -> analizar(img) }
                p.unbindAll()
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, a)
                provider = p
                analisis = a
                alListo(null)
            } catch (t: Throwable) {
                Log.e(TAG, "No se pudo iniciar la camara", t)
                alListo(t)
            }
        }, ContextCompat.getMainExecutor(appContext))
    }

    private fun analizar(img: ImageProxy) {
        try {
            val lm = landmarker ?: return
            val bmp = img.toBitmap()
            val rotado = if (img.imageInfo.rotationDegrees != 0) {
                val m = Matrix().apply { postRotate(img.imageInfo.rotationDegrees.toFloat()) }
                Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, false)
            } else {
                bmp
            }
            // MediaPipe exige marcas de tiempo estrictamente crecientes.
            var ts = SystemClock.uptimeMillis()
            if (ts <= ultimoTs) ts = ultimoTs + 1
            ultimoTs = ts
            lm.detectAsync(BitmapImageBuilder(rotado).build(), ts)
            cuadrosEnviados.incrementAndGet()
        } catch (t: Throwable) {
            Log.e(TAG, "Fallo al analizar cuadro", t)
        } finally {
            img.close()
        }
    }

    /** Libera camara y modelo. */
    fun detener() {
        cerrado = true
        try {
            analisis?.clearAnalyzer()
            provider?.unbindAll()
        } catch (t: Throwable) {
            Log.w(TAG, "Error al soltar la camara", t)
        }
        analisis = null
        provider = null
        executor.shutdown()
        try {
            landmarker?.close()
        } catch (t: Throwable) {
            Log.w(TAG, "Error al cerrar el landmarker", t)
        }
        landmarker = null
    }
}
