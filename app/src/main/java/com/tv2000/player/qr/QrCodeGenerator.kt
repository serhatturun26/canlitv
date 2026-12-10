package com.tv2000.player.qr

import android.graphics.Bitmap
import java.nio.charset.StandardCharsets

/**
 * Harici kütüphane gerektirmeden gerçek QR Kod (Version 2, 25x25, Byte Mode, ECC-L) üretir.
 */
object QrCodeGenerator {
    private const val SIZE = 25
    private const val TOTAL_CODEWORDS = 44
    private const val DATA_CODEWORDS = 34
    private const val ECC_CODEWORDS = 10

    fun createBitmap(content: String, targetPx: Int = 360): Bitmap? {
        if (content.isBlank()) return null
        val rawBytes = content.toByteArray(StandardCharsets.UTF_8)
        if (rawBytes.size > 30) return null

        val codewords = encodeDataAndEcc(rawBytes)
        val matrix = Array(SIZE) { IntArray(SIZE) } // 0: boş, 1: siyah, -1: beyaz
        val reserved = Array(SIZE) { BooleanArray(SIZE) }

        placeFinderPatterns(matrix, reserved)
        placeTimingPatterns(matrix, reserved)
        placeAlignmentPattern(matrix, reserved, 18, 18)
        reserveFormatAreas(reserved)
        placeDataBits(matrix, reserved, codewords)
        applyMask0(matrix, reserved)
        placeFormatBitsL0(matrix)

        val quietZone = 2
        val totalModules = SIZE + quietZone * 2
        val modulePx = (targetPx / totalModules).coerceAtLeast(6)
        val outSize = modulePx * totalModules
        val bitmap = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)

        for (r in 0 until totalModules) {
            for (c in 0 until totalModules) {
                val mr = r - quietZone
                val mc = c - quietZone
                val isDark = if (mr in 0 until SIZE && mc in 0 until SIZE) {
                    matrix[mr][mc] == 1
                } else {
                    false
                }
                val color = if (isDark) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                for (dy in 0 until modulePx) {
                    for (dx in 0 until modulePx) {
                        bitmap.setPixel(c * modulePx + dx, r * modulePx + dy, color)
                    }
                }
            }
        }
        return bitmap
    }

    private fun encodeDataAndEcc(data: ByteArray): ByteArray {
        val bits = mutableListOf<Int>()

        fun writeBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                bits.add((value shr i) and 1)
            }
        }

        // Mode indicator: 0100 (Byte)
        writeBits(0b0100, 4)
        // Character count indicator for Version 2 Byte mode: 8 bits
        writeBits(data.size, 8)
        // Data bytes
        for (b in data) {
            writeBits(b.toInt() and 0xFF, 8)
        }
        // Terminator up to 4 bits
        val maxDataBits = DATA_CODEWORDS * 8
        val terminatorLen = minOf(4, maxDataBits - bits.size)
        if (terminatorLen > 0) writeBits(0, terminatorLen)

        // Pad to byte boundary
        while (bits.size % 8 != 0) {
            bits.add(0)
        }

        val dataBytes = IntArray(DATA_CODEWORDS)
        var idx = 0
        var bitPtr = 0
        while (idx < DATA_CODEWORDS && bitPtr + 7 < bits.size) {
            var v = 0
            for (b in 0 until 8) {
                v = (v shl 1) or bits[bitPtr + b]
            }
            dataBytes[idx++] = v
            bitPtr += 8
        }

        val padWords = intArrayOf(0xEC, 0x11)
        var padIdx = 0
        while (idx < DATA_CODEWORDS) {
            dataBytes[idx++] = padWords[padIdx % 2]
            padIdx++
        }

        val eccBytes = reedSolomonEcc(dataBytes, ECC_CODEWORDS)
        val all = ByteArray(TOTAL_CODEWORDS)
        for (i in 0 until DATA_CODEWORDS) all[i] = dataBytes[i].toByte()
        for (i in 0 until ECC_CODEWORDS) all[DATA_CODEWORDS + i] = eccBytes[i].toByte()
        return all
    }

    private fun reedSolomonEcc(data: IntArray, eccLen: Int): IntArray {
        val gen = rsGeneratorPoly(eccLen)
        val rem = IntArray(eccLen)
        for (d in data) {
            val factor = (d xor rem[0]) and 0xFF
            for (i in 0 until eccLen - 1) {
                rem[i] = rem[i + 1] xor gfMul(gen[i], factor)
            }
            rem[eccLen - 1] = gfMul(gen[eccLen - 1], factor)
        }
        return rem
    }

    private fun rsGeneratorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            val root = gfPow(2, i)
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], root)
            }
            poly = next
        }
        return poly.copyOfRange(1, poly.size)
    }

    private val expTable = IntArray(512)
    private val logTable = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            expTable[i] = x
            logTable[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) {
            expTable[i] = expTable[i - 255]
        }
    }

    private fun gfPow(a: Int, power: Int): Int = expTable[((power % 255) + 255) % 255]

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return expTable[(logTable[a] + logTable[b]) % 255]
    }

    private fun placeFinderPatterns(matrix: Array<IntArray>, reserved: Array<BooleanArray>) {
        val origins = listOf(0 to 0, 0 to SIZE - 7, SIZE - 7 to 0)
        for ((top, left) in origins) {
            for (r in -1..7) {
                for (c in -1..7) {
                    val rr = top + r
                    val cc = left + c
                    if (rr !in 0 until SIZE || cc !in 0 until SIZE) continue
                    val dark = r in 0..6 && (c == 0 || c == 6) ||
                        c in 0..6 && (r == 0 || r == 6) ||
                        r in 2..4 && c in 2..4
                    matrix[rr][cc] = if (dark) 1 else -1
                    reserved[rr][cc] = true
                }
            }
        }
    }

    private fun placeTimingPatterns(matrix: Array<IntArray>, reserved: Array<BooleanArray>) {
        for (i in 8 until SIZE - 8) {
            val valBit = if (i % 2 == 0) 1 else -1
            if (!reserved[6][i]) {
                matrix[6][i] = valBit
                reserved[6][i] = true
            }
            if (!reserved[i][6]) {
                matrix[i][6] = valBit
                reserved[i][6] = true
            }
        }
    }

    private fun placeAlignmentPattern(
        matrix: Array<IntArray>,
        reserved: Array<BooleanArray>,
        centerR: Int,
        centerC: Int
    ) {
        for (dr in -2..2) {
            for (dc in -2..2) {
                val r = centerR + dr
                val c = centerC + dc
                val dark = kotlin.math.abs(dr) == 2 || kotlin.math.abs(dc) == 2 || (dr == 0 && dc == 0)
                matrix[r][c] = if (dark) 1 else -1
                reserved[r][c] = true
            }
        }
    }

    private fun reserveFormatAreas(reserved: Array<BooleanArray>) {
        for (i in 0..8) {
            if (i < SIZE) {
                reserved[8][i] = true
                reserved[i][8] = true
            }
        }
        for (i in 0 until 7) {
            reserved[SIZE - 1 - i][8] = true
            reserved[8][SIZE - 1 - i] = true
        }
        reserved[SIZE - 8][8] = true
    }

    private fun placeDataBits(
        matrix: Array<IntArray>,
        reserved: Array<BooleanArray>,
        codewords: ByteArray
    ) {
        var bitIdx = 0
        val totalBits = codewords.size * 8
        var col = SIZE - 1
        var goingUp = true

        while (col > 0) {
            if (col == 6) col--
            val rows = if (goingUp) (SIZE - 1 downTo 0) else (0 until SIZE)
            for (r in rows) {
                for (dc in 0..1) {
                    val c = col - dc
                    if (c < 0 || reserved[r][c]) continue
                    val bit = if (bitIdx < totalBits) {
                        val b = codewords[bitIdx / 8].toInt() and 0xFF
                        ((b shr (7 - (bitIdx % 8))) and 1) == 1
                    } else {
                        false
                    }
                    matrix[r][c] = if (bit) 1 else -1
                    bitIdx++
                }
            }
            col -= 2
            goingUp = !goingUp
        }
    }

    private fun applyMask0(matrix: Array<IntArray>, reserved: Array<BooleanArray>) {
        for (r in 0 until SIZE) {
            for (c in 0 until SIZE) {
                if (reserved[r][c]) continue
                if ((r + c) % 2 == 0) {
                    matrix[r][c] = if (matrix[r][c] == 1) -1 else 1
                }
            }
        }
    }

    private fun placeFormatBitsL0(matrix: Array<IntArray>) {
        // ECC Level L (01) + Mask 0 (000) -> 01000 -> BCH format bits: 010001001110110
        val fmtBits = intArrayOf(0, 1, 0, 0, 0, 1, 0, 0, 1, 1, 1, 0, 1, 1, 0)
        val coords1 = listOf(
            8 to 0, 8 to 1, 8 to 2, 8 to 3, 8 to 4, 8 to 5, 8 to 7, 8 to 8,
            7 to 8, 5 to 8, 4 to 8, 3 to 8, 2 to 8, 1 to 8, 0 to 8
        )
        for (i in fmtBits.indices) {
            val (r, c) = coords1[i]
            matrix[r][c] = if (fmtBits[i] == 1) 1 else -1
        }

        val coords2 = listOf(
            SIZE - 1 to 8, SIZE - 2 to 8, SIZE - 3 to 8, SIZE - 4 to 8,
            SIZE - 5 to 8, SIZE - 6 to 8, SIZE - 7 to 8,
            8 to SIZE - 8, 8 to SIZE - 7, 8 to SIZE - 6, 8 to SIZE - 5,
            8 to SIZE - 4, 8 to SIZE - 3, 8 to SIZE - 2, 8 to SIZE - 1
        )
        for (i in fmtBits.indices) {
            val (r, c) = coords2[i]
            matrix[r][c] = if (fmtBits[i] == 1) 1 else -1
        }
    }
}
