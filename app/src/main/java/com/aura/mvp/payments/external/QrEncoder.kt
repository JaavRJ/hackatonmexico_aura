package com.aura.mvp.payments.external

/** Matriz de un QR: [modules][y][x] true = oscuro. [function] marca los módulos que no llevan datos. */
class QrMatrix(val version: Int, val modules: Array<BooleanArray>, val function: Array<BooleanArray>) {
    val size: Int get() = modules.size
}

/**
 * Codificador QR mínimo en Kotlin puro (modo byte UTF-8, corrección L, máscara 0, versiones 1 a 40).
 * Existe porque el proyecto no tiene librería de codificación de QR. Sigue ISO/IEC 18004.
 */
object QrEncoder {
    private val ECC_PER_BLOCK = intArrayOf(
        -1, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30,
    )
    private val NUM_BLOCKS = intArrayOf(
        -1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25,
    )
    private const val MASK = 0

    fun encode(text: String): QrMatrix {
        val data = text.toByteArray(Charsets.UTF_8)
        var version = 1
        while (true) {
            val cap = numDataCodewords(version) * 8
            val need = 4 + (if (version <= 9) 8 else 16) + data.size * 8
            if (need <= cap) break
            version++
            require(version <= 40) { "Texto demasiado largo para un QR" }
        }
        val codewords = interleave(dataCodewords(data, version), version)
        return draw(version, codewords)
    }

    internal fun numRawModules(ver: Int): Int {
        var r = (16 * ver + 128) * ver + 64
        if (ver >= 2) {
            val n = ver / 7 + 2
            r -= (25 * n - 10) * n - 55
            if (ver >= 7) r -= 36
        }
        return r
    }

    internal fun numDataCodewords(ver: Int) = numRawModules(ver) / 8 - ECC_PER_BLOCK[ver] * NUM_BLOCKS[ver]

    internal fun dataCodewords(data: ByteArray, version: Int): ByteArray {
        val bits = ArrayList<Boolean>()
        fun put(v: Int, n: Int) { for (i in n - 1 downTo 0) bits.add((v ushr i) and 1 == 1) }
        put(4, 4)
        put(data.size, if (version <= 9) 8 else 16)
        for (b in data) put(b.toInt() and 0xFF, 8)
        val cap = numDataCodewords(version) * 8
        put(0, minOf(4, cap - bits.size))
        while (bits.size % 8 != 0) bits.add(false)
        var pad = 0xEC
        val out = ByteArray(cap / 8)
        for (i in 0 until bits.size) if (bits[i]) out[i / 8] = (out[i / 8].toInt() or (1 shl (7 - i % 8))).toByte()
        for (i in bits.size / 8 until out.size) { out[i] = pad.toByte(); pad = pad xor 0xEC xor 0x11 }
        return out
    }

    internal fun interleave(data: ByteArray, ver: Int): ByteArray {
        val nb = NUM_BLOCKS[ver]
        val eccLen = ECC_PER_BLOCK[ver]
        val raw = numRawModules(ver) / 8
        val shortBlocks = nb - raw % nb
        val shortLen = raw / nb
        val div = rsDivisor(eccLen)
        val blocks = ArrayList<ByteArray>()
        var k = 0
        for (i in 0 until nb) {
            val len = shortLen - eccLen + (if (i < shortBlocks) 0 else 1)
            val d = data.copyOfRange(k, k + len)
            k += len
            val ecc = rsRemainder(d, div)
            val blk = ByteArray(shortLen + 1)
            d.copyInto(blk)
            ecc.copyInto(blk, blk.size - eccLen)
            blocks.add(blk)
        }
        val out = ByteArray(raw)
        var o = 0
        for (i in 0..shortLen) for (j in 0 until nb) {
            if (i != shortLen - eccLen || j >= shortBlocks) out[o++] = blocks[j][i]
        }
        return out
    }

    private fun mul(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((y ushr i) and 1) * x)
        }
        return z
    }

    internal fun rsDivisor(degree: Int): ByteArray {
        val r = ByteArray(degree)
        r[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in r.indices) {
                r[j] = mul(r[j].toInt() and 0xFF, root).toByte()
                if (j + 1 < r.size) r[j] = (r[j].toInt() xor r[j + 1].toInt()).toByte()
            }
            root = mul(root, 2)
        }
        return r
    }

    internal fun rsRemainder(data: ByteArray, div: ByteArray): ByteArray {
        val r = ByteArray(div.size)
        for (b in data) {
            val f = (b.toInt() xor r[0].toInt()) and 0xFF
            for (i in 0 until r.size - 1) r[i] = r[i + 1]
            r[r.size - 1] = 0
            for (i in r.indices) r[i] = (r[i].toInt() xor mul(div[i].toInt() and 0xFF, f)).toByte()
        }
        return r
    }

    private fun alignPositions(ver: Int): IntArray {
        if (ver == 1) return IntArray(0)
        val n = ver / 7 + 2
        val size = ver * 4 + 17
        val step = if (ver == 32) 26 else (ver * 4 + n * 2 + 1) / (n * 2 - 2) * 2
        val res = IntArray(n)
        res[0] = 6
        var pos = size - 7
        for (i in n - 1 downTo 1) { res[i] = pos; pos -= step }
        return res
    }

    private fun draw(ver: Int, codewords: ByteArray): QrMatrix {
        val size = ver * 4 + 17
        val m = Array(size) { BooleanArray(size) }
        val f = Array(size) { BooleanArray(size) }
        fun set(x: Int, y: Int, dark: Boolean) { m[y][x] = dark; f[y][x] = true }

        for (i in 0 until size) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
        for ((cx, cy) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) {
            for (dy in -4..4) for (dx in -4..4) {
                val x = cx + dx; val y = cy + dy
                if (x in 0 until size && y in 0 until size) {
                    val d = maxOf(Math.abs(dx), Math.abs(dy))
                    set(x, y, d != 2 && d != 4)
                }
            }
        }
        val ap = alignPositions(ver)
        for (i in ap.indices) for (j in ap.indices) {
            if ((i == 0 && j == 0) || (i == 0 && j == ap.lastIndex) || (i == ap.lastIndex && j == 0)) continue
            for (dy in -2..2) for (dx in -2..2) set(ap[i] + dx, ap[j] + dy, maxOf(Math.abs(dx), Math.abs(dy)) != 1)
        }
        // Formato (corrección L = 01) y versión.
        val fd = (1 shl 3) or MASK
        var rem = fd
        repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
        val fb = ((fd shl 10) or rem) xor 0x5412
        fun fbit(i: Int) = (fb ushr i) and 1 == 1
        for (i in 0..5) set(8, i, fbit(i))
        set(8, 7, fbit(6)); set(8, 8, fbit(7)); set(7, 8, fbit(8))
        for (i in 9..14) set(14 - i, 8, fbit(i))
        for (i in 0..7) set(size - 1 - i, 8, fbit(i))
        for (i in 8..14) set(8, size - 15 + i, fbit(i))
        set(8, size - 8, true)
        if (ver >= 7) {
            var r = ver
            repeat(12) { r = (r shl 1) xor ((r ushr 11) * 0x1F25) }
            val vb = (ver shl 12) or r
            for (i in 0..17) {
                val bit = (vb ushr i) and 1 == 1
                val a = size - 11 + i % 3
                val b = i / 3
                set(a, b, bit); set(b, a, bit)
            }
        }
        // Datos en zigzag con la máscara 0.
        var i = 0
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (vert in 0 until size) for (j in 0..1) {
                val x = right - j
                val upward = ((right + 1) and 2) == 0
                val y = if (upward) size - 1 - vert else vert
                if (!f[y][x]) {
                    var dark = i < codewords.size * 8 && (codewords[i ushr 3].toInt() ushr (7 - (i and 7))) and 1 == 1
                    i++
                    if ((x + y) % 2 == 0) dark = !dark
                    m[y][x] = dark
                }
            }
            right -= 2
        }
        return QrMatrix(ver, m, f)
    }
}
