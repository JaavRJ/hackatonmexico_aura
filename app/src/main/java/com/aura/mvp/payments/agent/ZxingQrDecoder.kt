package com.aura.mvp.payments.agent

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.ChecksumException
import com.google.zxing.DecodeHintType
import com.google.zxing.FormatException
import com.google.zxing.LuminanceSource
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Decodifica el QR de una captura de pantalla con ZXing (PAY-023). */
class ZxingQrDecoder(private val maxDimension: Int = 2048) : QrDecoder {

    override suspend fun decode(bitmap: Bitmap): String? = withContext(Dispatchers.Default) {
        val big = maxOf(bitmap.width, bitmap.height)
        val bmp = if (big > maxDimension) {
            val s = maxDimension.toFloat() / big
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * s).toInt().coerceAtLeast(1), (bitmap.height * s).toInt().coerceAtLeast(1), true)
        } else bitmap
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        decodePixels(pixels, w, h)
    }

    companion object {
        private val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        )

        /** Función pura: píxeles ARGB → texto del QR, o null si no hay QR legible. */
        fun decodePixels(pixels: IntArray, width: Int, height: Int): String? {
            val source: LuminanceSource = RGBLuminanceSource(width, height, pixels)
            return tryDecode(BinaryBitmap(HybridBinarizer(source)))
                ?: tryDecode(BinaryBitmap(GlobalHistogramBinarizer(source)))
        }

        private fun tryDecode(bitmap: BinaryBitmap): String? = try {
            QRCodeReader().decode(bitmap, hints).text
        } catch (_: NotFoundException) {
            null
        } catch (_: ChecksumException) {
            null
        } catch (_: FormatException) {
            null
        }
    }
}
