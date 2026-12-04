package com.aura.mvp.system.vision

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.util.Base64
import android.view.Display
import com.aura.mvp.system.accessibility.AuraAccessibilityService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/**
 * Result data class for a captured screen frame.
 */
data class CapturedScreen(
    val bitmap: Bitmap,
    val base64: String,
    val width: Int,
    val height: Int
)

/**
 * Manages screen capture for AURA's vision fallback.
 *
 * When the accessibility tree is empty or unusable (e.g. Canvas, Flutter, custom Views),
 * AURA falls back to visual perception using multimodal models.
 *
 * Uses [AccessibilityService.takeScreenshot] on Android 11+ (API 30+),
 * avoiding the need for disruptive MediaProjection permission dialogs.
 */
class ScreenCapture {

    companion object {
        private const val MAX_DIMENSION = 1024
        private const val JPEG_QUALITY = 80
    }

    /**
     * Captures the current screen as a downsampled, Base64-encoded [CapturedScreen].
     */
    suspend fun captureScreen(): CapturedScreen? = withContext(Dispatchers.IO) {
        val service = AuraAccessibilityService.instance
        if (service == null) {
            Timber.w("ScreenCapture: AuraAccessibilityService instance is null")
            return@withContext null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val rawBitmap = captureViaAccessibilityService(service) ?: return@withContext null
            val optimizedBitmap = resizeBitmap(rawBitmap, MAX_DIMENSION)
            val base64 = bitmapToBase64(optimizedBitmap)

            return@withContext CapturedScreen(
                bitmap = optimizedBitmap,
                base64 = base64,
                width = optimizedBitmap.width,
                height = optimizedBitmap.height
            )
        } else {
            Timber.w("ScreenCapture: API level < 30 not supported for native AccessibilityService.takeScreenshot")
            return@withContext null
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    private suspend fun captureViaAccessibilityService(service: AuraAccessibilityService): Bitmap? =
        suspendCancellableCoroutine { continuation ->
            try {
                service.takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    service.mainExecutor,
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                            try {
                                val hardwareBuffer = screenshot.hardwareBuffer
                                val colorSpace = screenshot.colorSpace
                                val bitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, colorSpace)
                                hardwareBuffer.close()

                                // Convert hardware bitmap to software bitmap for manipulation
                                val softwareBitmap = bitmap?.copy(Bitmap.Config.ARGB_8888, false)
                                continuation.resume(softwareBitmap)
                            } catch (e: Exception) {
                                Timber.e(e, "ScreenCapture: failed to convert screenshot buffer")
                                continuation.resume(null)
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            Timber.e("ScreenCapture: takeScreenshot failed with error code $errorCode")
                            continuation.resume(null)
                        }
                    }
                )
            } catch (e: Exception) {
                Timber.e(e, "ScreenCapture: exception calling takeScreenshot")
                continuation.resume(null)
            }
        }

    private fun resizeBitmap(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val width = bitmap.width
        val height = bitmap.height

        if (width <= maxDimension && height <= maxDimension) {
            return bitmap
        }

        val ratio = width.toFloat() / height.toFloat()
        val targetWidth: Int
        val targetHeight: Int

        if (width > height) {
            targetWidth = maxDimension
            targetHeight = (maxDimension / ratio).toInt()
        } else {
            targetHeight = maxDimension
            targetWidth = (maxDimension * ratio).toInt()
        }

        return Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
    }

    private fun bitmapToBase64(bitmap: Bitmap): String {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)
        val byteArray = stream.toByteArray()
        return Base64.encodeToString(byteArray, Base64.NO_WRAP)
    }
}
