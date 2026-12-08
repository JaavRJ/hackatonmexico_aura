package com.aura.mvp.payments.external

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class QrEncoderTest {
    /** Lee los codewords de la matriz (deshace la máscara 0 y recorre el zigzag). */
    private fun readCodewords(q: QrMatrix): ByteArray {
        val size = q.size
        val bits = ArrayList<Boolean>()
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (vert in 0 until size) for (j in 0..1) {
                val x = right - j
                val y = if (((right + 1) and 2) == 0) size - 1 - vert else vert
                if (!q.function[y][x]) bits.add(q.modules[y][x] != ((x + y) % 2 == 0))
            }
            right -= 2
        }
        val raw = QrEncoder.numRawModules(q.version) / 8
        val out = ByteArray(raw)
        for (i in 0 until raw * 8) if (bits[i]) out[i / 8] = (out[i / 8].toInt() or (1 shl (7 - i % 8))).toByte()
        return out
    }

    private fun roundTrip(text: String) {
        val q = QrEncoder.encode(text)
        assertEquals(q.version * 4 + 17, q.size)
        val expected = QrEncoder.interleave(QrEncoder.dataCodewords(text.toByteArray(), q.version), q.version)
        assertArrayEquals(expected, readCodewords(q))
        // Los datos (modo byte + longitud + texto) están al inicio del primer bloque.
        val d = QrEncoder.dataCodewords(text.toByteArray(), q.version)
        assertEquals(0x40, d[0].toInt() and 0xF0)
        val lenBits = if (q.version <= 9) 8 else 16
        val bytes = text.toByteArray()
        val bitsAll = StringBuilder()
        d.forEach { bitsAll.append(Integer.toBinaryString((it.toInt() and 0xFF) or 0x100).substring(1)) }
        val len = bitsAll.substring(4, 4 + lenBits).toInt(2)
        assertEquals(bytes.size, len)
        val got = ByteArray(len) { bitsAll.substring(4 + lenBits + it * 8, 4 + lenBits + it * 8 + 8).toInt(2).toByte() }
        assertArrayEquals(bytes, got)
    }

    @Test fun cortoVersion1() { roundTrip("HELLO"); assertEquals(1, QrEncoder.encode("HELLO").version); assertEquals(21, QrEncoder.encode("HELLO").size) }
    @Test fun medianoConVariosBloques() = roundTrip("00020101021226580014mx.pey.codi0120" + "a".repeat(120) + "5303484")
    @Test fun largoVersionAlta() { roundTrip("x".repeat(900)); assertTrue(QrEncoder.encode("x".repeat(900)).version >= 20) }
    @Test fun acentos() = roundTrip("Cobro de Pepe ñandú $12.50")

    @Test fun finders() {
        val q = QrEncoder.encode("AURA")
        for ((ox, oy) in listOf(0 to 0, q.size - 7 to 0, 0 to q.size - 7)) {
            assertTrue(q.modules[oy][ox] && q.modules[oy + 3][ox + 3] && q.modules[oy + 6][ox + 6])
            assertTrue(!q.modules[oy + 1][ox + 1] && !q.modules[oy + 1][ox + 5])
        }
        assertTrue(q.modules[q.size - 8][8]) // módulo oscuro fijo
    }

    @Test fun formatoValido() {
        // Corrección L + máscara 0 = 0b01000 -> con BCH y XOR 0x5412 = 0b111011111000100
        val q = QrEncoder.encode("AURA")
        var v = 0
        for (i in 0..5) if (q.modules[i][8]) v = v or (1 shl i)
        if (q.modules[7][8]) v = v or (1 shl 6)
        if (q.modules[8][8]) v = v or (1 shl 7)
        if (q.modules[8][7]) v = v or (1 shl 8)
        for (i in 9..14) if (q.modules[8][14 - i]) v = v or (1 shl i)
        assertEquals(0b111011111000100, v)
    }

    @Test fun mensajes() {
        assertEquals("¿Se lo mando a Laura?", QrForwardMessages.ofrecer("Laura"))
        assertEquals("¿Se lo mando a tu respaldo?", QrForwardMessages.ofrecer(null))
        assertTrue(QrForwardMessages.instrucciones("Laura").contains("galería"))
        assertTrue(QrForwardMessages.instrucciones("Laura").contains("Laura"))
    }
}
