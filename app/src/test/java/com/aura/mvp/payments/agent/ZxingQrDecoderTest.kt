package com.aura.mvp.payments.agent

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.Random

class ZxingQrDecoderTest {
    private val payload = """{"TYP":1,"v":{"DEV":"5512345678"},"IDC":"abc123"}"""
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    /** Pantalla blanca W×H con ruido y bloques de "texto", y el QR (con zona silenciosa) en (ox, oy). */
    private fun screen(w: Int, h: Int, qrSize: Int, ox: Int, oy: Int): IntArray {
        val px = IntArray(w * h) { white }
        val rnd = Random(7)
        repeat(300) { // ruido
            px[rnd.nextInt(w * h)] = if (rnd.nextBoolean()) black else 0xFF888888.toInt()
        }
        for (y in 20 until 60) for (x in 20 until w - 20) if ((x / 6 + y / 8) % 3 == 0) px[y * w + x] = 0xFF333333.toInt()
        val m = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, qrSize, qrSize, mapOf(EncodeHintType.MARGIN to 4))
        for (y in 0 until qrSize) for (x in 0 until qrSize) px[(oy + y) * w + ox + x] = if (m.get(x, y)) black else white
        return px
    }

    @Test fun `decodifica un QR CoDi incrustado en una pantalla`() {
        val w = 1080; val h = 2400
        val r = ZxingQrDecoder.decodePixels(screen(w, h, 600, 240, 900), w, h)
        assertEquals(payload, r)
        assertEquals("abc123", QrPayload.idc(r))
    }

    @Test fun `una pantalla en blanco no tiene QR`() {
        assertNull(ZxingQrDecoder.decodePixels(IntArray(400 * 400) { white }, 400, 400))
    }
}
