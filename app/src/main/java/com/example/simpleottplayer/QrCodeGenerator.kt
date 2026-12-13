package com.example.simpleottplayer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.nio.charset.StandardCharsets
import kotlin.math.abs

object QrCodeGenerator {

    private data class VersionInfo(
        val version: Int,
        val totalCodewords: Int,
        val ecCodewordsPerBlock: Int,
        val block1Count: Int,
        val block1DataCodewords: Int,
        val block2Count: Int,
        val block2DataCodewords: Int,
        val alignmentPositions: IntArray
    ) {
        val moduleCount: Int get() = 17 + 4 * version
        val totalDataCodewords: Int
            get() = block1Count * block1DataCodewords + block2Count * block2DataCodewords
        val maxPayloadBytes: Int
            get() = totalDataCodewords - 2
    }

    // EC Level L (ISO/IEC 18004)
    private val VERSION_TABLE = listOf(
        VersionInfo(2, 44, 7, 1, 34, 0, 0, intArrayOf(6, 18)),
        VersionInfo(3, 70, 10, 1, 55, 0, 0, intArrayOf(6, 22)),
        VersionInfo(4, 100, 15, 1, 80, 0, 0, intArrayOf(6, 26)),
        VersionInfo(5, 134, 20, 1, 108, 0, 0, intArrayOf(6, 30)),
        VersionInfo(6, 172, 18, 2, 68, 0, 0, intArrayOf(6, 34)),
        VersionInfo(7, 196, 20, 2, 78, 0, 0, intArrayOf(6, 22, 38)),
        VersionInfo(8, 242, 24, 2, 97, 0, 0, intArrayOf(6, 24, 42)),
        VersionInfo(9, 292, 30, 2, 116, 0, 0, intArrayOf(6, 26, 46)),
        VersionInfo(10, 346, 18, 2, 68, 2, 69, intArrayOf(6, 28, 48))
    )

    private val EXP_TABLE = IntArray(256)
    private val LOG_TABLE = IntArray(256)

    init {
        var value = 1
        for (i in 0 until 255) {
            EXP_TABLE[i] = value
            LOG_TABLE[value] = i
            value *= 2
            if (value >= 256) {
                value = value xor 285
            }
        }
        EXP_TABLE[255] = EXP_TABLE[0]
    }

    fun createBitmap(payload: String, sizePx: Int = 640, quietZone: Int = 4): Bitmap {
        val rawBytes = payload.toByteArray(StandardCharsets.UTF_8)
        val version = VERSION_TABLE.firstOrNull { rawBytes.size <= it.maxPayloadBytes }
            ?: throw IllegalArgumentException("Metin kapasiteyi asiyor (${rawBytes.size} byte)")

        val dataCodewords = encodeDataCodewords(rawBytes, version)
        val finalStream = buildInterleavedCodewords(dataCodewords, version)
        val matrix = selectBestMaskedMatrix(finalStream, version)

        val safeSize = sizePx.coerceAtLeast(128)
        val safeQuiet = quietZone.coerceAtLeast(2)
        val totalModules = version.moduleCount + safeQuiet * 2
        val cellSize = safeSize.toFloat() / totalModules.toFloat()

        val bitmap = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val darkPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
            isAntiAlias = false
        }

        for (r in 0 until version.moduleCount) {
            val top = (safeQuiet + r) * cellSize
            val bottom = (safeQuiet + r + 1) * cellSize
            for (c in 0 until version.moduleCount) {
                if (!matrix[r][c]) continue
                val left = (safeQuiet + c) * cellSize
                val right = (safeQuiet + c + 1) * cellSize
                canvas.drawRect(left, top, right, bottom, darkPaint)
            }
        }
        return bitmap
    }

    private fun encodeDataCodewords(bytes: ByteArray, info: VersionInfo): ByteArray {
        val bits = ArrayList<Int>(info.totalDataCodewords * 8)

        fun writeBits(num: Int, bitCount: Int) {
            for (i in bitCount - 1 downTo 0) {
                bits.add((num ushr i) and 1)
            }
        }

        // Byte mode = 0100
        writeBits(0b0100, 4)
        val countBits = if (info.version >= 10) 16 else 8
        writeBits(bytes.size, countBits)

        for (b in bytes) {
            writeBits(b.toInt() and 0xFF, 8)
        }

        val capacityBits = info.totalDataCodewords * 8
        val remBits = capacityBits - bits.size
        repeat(minOf(4, remBits)) {
            bits.add(0)
        }

        while (bits.size % 8 != 0 && bits.size < capacityBits) {
            bits.add(0)
        }

        val out = ByteArray(info.totalDataCodewords)
        var outPos = 0
        var bitPos = 0
        while (outPos < out.size) {
            var byteAcc = 0
            for (b in 0 until 8) {
                val bit = if (bitPos < bits.size) bits[bitPos++] else 0
                byteAcc = (byteAcc shl 1) or bit
            }
            out[outPos++] = byteAcc.toByte()
        }

        val padSequence = intArrayOf(0xEC, 0x11)
        var padIndex = 0
        for (i in outPos until out.size) {
            out[i] = padSequence[padIndex % 2].toByte()
            padIndex++
        }
        return out
    }

    private fun gfMultiply(x: Int, y: Int): Int {
        if (x == 0 || y == 0) return 0
        return EXP_TABLE[(LOG_TABLE[x] + LOG_TABLE[y]) % 255]
    }

    private fun createGeneratorPoly(ecLength: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until ecLength) {
            val term = intArrayOf(1, EXP_TABLE[i])
            val next = IntArray(poly.size + 1)
            for (a in poly.indices) {
                for (b in term.indices) {
                    next[a + b] = next[a + b] xor gfMultiply(poly[a], term[b])
                }
            }
            poly = next
        }
        return poly.copyOfRange(1, poly.size)
    }

    private fun computeEcCodewords(dataBlock: IntArray, generator: IntArray): IntArray {
        val ecLen = generator.size
        val parity = IntArray(ecLen)
        for (byteVal in dataBlock) {
            val top = byteVal xor parity[0]
            for (i in 0 until ecLen - 1) {
                parity[i] = parity[i + 1]
            }
            parity[ecLen - 1] = 0
            if (top != 0) {
                for (i in 0 until ecLen) {
                    parity[i] = parity[i] xor gfMultiply(generator[ecLen - 1 - i], top)
                }
            }
        }
        return parity
    }

    private fun buildInterleavedCodewords(data: ByteArray, info: VersionInfo): IntArray {
        val totalBlocks = info.block1Count + info.block2Count
        val dataBlocks = Array(totalBlocks) { IntArray(0) }
        val ecBlocks = Array(totalBlocks) { IntArray(0) }
        val generator = createGeneratorPoly(info.ecCodewordsPerBlock)

        var offset = 0
        for (b in 0 until totalBlocks) {
            val blockSize = if (b < info.block1Count) info.block1DataCodewords else info.block2DataCodewords
            val block = IntArray(blockSize) { idx -> data[offset + idx].toInt() and 0xFF }
            offset += blockSize
            dataBlocks[b] = block
            ecBlocks[b] = computeEcCodewords(block, generator)
        }

        val stream = ArrayList<Int>(info.totalCodewords)
        val maxDataBlockLen = maxOf(info.block1DataCodewords, info.block2DataCodewords)
        for (i in 0 until maxDataBlockLen) {
            for (b in 0 until totalBlocks) {
                if (i < dataBlocks[b].size) {
                    stream.add(dataBlocks[b][i])
                }
            }
        }
        for (i in 0 until info.ecCodewordsPerBlock) {
            for (b in 0 until totalBlocks) {
                if (i < ecBlocks[b].size) {
                    stream.add(ecBlocks[b][i])
                }
            }
        }
        return stream.toIntArray()
    }

    private fun selectBestMaskedMatrix(codewords: IntArray, info: VersionInfo): Array<BooleanArray> {
        var bestPenalty = Int.MAX_VALUE
        var bestMatrix: Array<BooleanArray>? = null

        for (maskPattern in 0 until 8) {
            val n = info.moduleCount
            val grid = Array(n) { BooleanArray(n) }
            val fixed = Array(n) { BooleanArray(n) }

            stampFixedPatterns(grid, fixed, info)
            writeCodewords(grid, fixed, codewords, maskPattern)
            writeFormatInfo(grid, maskPattern)
            if (info.version >= 7) {
                writeVersionInfo(grid, info.version)
            }

            val penalty = scoreMatrixPenalty(grid)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMatrix = grid
            }
        }
        return bestMatrix!!
    }

    private fun stampFixedPatterns(
        grid: Array<BooleanArray>,
        fixed: Array<BooleanArray>,
        info: VersionInfo
    ) {
        val n = info.moduleCount

        fun drawFinderWithSeparator(rowOrigin: Int, colOrigin: Int) {
            for (r in -1..7) {
                for (c in -1..7) {
                    val rr = rowOrigin + r
                    val cc = colOrigin + c
                    if (rr !in 0 until n || cc !in 0 until n) continue
                    val dark = r in 0..6 && (c == 0 || c == 6 || r == 0 || r == 6 || (r in 2..4 && c in 2..4))
                    grid[rr][cc] = dark
                    fixed[rr][cc] = true
                }
            }
        }

        drawFinderWithSeparator(0, 0)
        drawFinderWithSeparator(0, n - 7)
        drawFinderWithSeparator(n - 7, 0)

        val alignCenters = info.alignmentPositions
        for (rCenter in alignCenters) {
            for (cCenter in alignCenters) {
                val overlapsFinder =
                    (rCenter <= 8 && cCenter <= 8) ||
                        (rCenter <= 8 && cCenter >= n - 9) ||
                        (rCenter >= n - 9 && cCenter <= 8)
                if (overlapsFinder) continue

                for (dr in -2..2) {
                    for (dc in -2..2) {
                        val rr = rCenter + dr
                        val cc = cCenter + dc
                        val dark = abs(dr) == 2 || abs(dc) == 2 || (dr == 0 && dc == 0)
                        grid[rr][cc] = dark
                        fixed[rr][cc] = true
                    }
                }
            }
        }

        for (idx in 8 until n - 8) {
            val dark = (idx % 2 == 0)
            grid[6][idx] = dark
            fixed[6][idx] = true
            grid[idx][6] = dark
            fixed[idx][6] = true
        }

        // Dark module at (4 * version + 9, 8)
        grid[n - 8][8] = true
        fixed[n - 8][8] = true

        // Reserve format info cells
        for (i in 0 until 9) {
            if (i < n) {
                fixed[8][i] = true
                fixed[i][8] = true
            }
        }
        for (i in 0 until 8) {
            fixed[8][n - 1 - i] = true
            fixed[n - 1 - i][8] = true
        }

        if (info.version >= 7) {
            for (i in 0 until 6) {
                for (j in 0 until 3) {
                    fixed[i][n - 11 + j] = true
                    fixed[n - 11 + j][i] = true
                }
            }
        }
    }

    private fun applyMaskBit(mask: Int, r: Int, c: Int): Boolean = when (mask) {
        0 -> (r + c) % 2 == 0
        1 -> r % 2 == 0
        2 -> c % 3 == 0
        3 -> (r + c) % 3 == 0
        4 -> ((r / 2) + (c / 3)) % 2 == 0
        5 -> ((r * c) % 2) + ((r * c) % 3) == 0
        6 -> ((((r * c) % 2) + ((r * c) % 3)) % 2) == 0
        else -> ((((r + c) % 2) + ((r * c) % 3)) % 2) == 0
    }

    private fun writeCodewords(
        grid: Array<BooleanArray>,
        fixed: Array<BooleanArray>,
        codewords: IntArray,
        mask: Int
    ) {
        val n = grid.size
        val totalBits = codewords.size * 8
        var bitCursor = 0

        var col = n - 1
        var upward = true
        while (col > 0) {
            if (col == 6) col--
            val rowRange = if (upward) (n - 1 downTo 0) else (0 until n)
            for (r in rowRange) {
                for (delta in 0..1) {
                    val c = col - delta
                    if (fixed[r][c]) continue
                    val bitVal = if (bitCursor < totalBits) {
                        ((codewords[bitCursor / 8] ushr (7 - (bitCursor % 8))) and 1) == 1
                    } else {
                        false
                    }
                    bitCursor++
                    grid[r][c] = if (applyMaskBit(mask, r, c)) !bitVal else bitVal
                }
            }
            col -= 2
            upward = !upward
        }
    }

    private fun writeFormatInfo(grid: Array<BooleanArray>, mask: Int) {
        // EC Level L = 01
        val payload = (0b01 shl 3) or (mask and 0b111)
        var remainder = payload shl 10
        val poly = 0b10100110111
        for (shift in 14 downTo 10) {
            if (((remainder ushr shift) and 1) != 0) {
                remainder = remainder xor (poly shl (shift - 10))
            }
        }
        val bits = ((payload shl 10) or remainder) xor 0b101010000010010

        val n = grid.size
        for (i in 0 until 15) {
            val isDark = ((bits ushr (14 - i)) and 1) == 1

            when {
                i < 6 -> grid[i][8] = isDark
                i == 6 -> grid[7][8] = isDark
                i == 7 -> grid[8][8] = isDark
                i == 8 -> grid[8][7] = isDark
                else -> grid[8][14 - i] = isDark
            }

            if (i < 8) {
                grid[8][n - 1 - i] = isDark
            } else {
                grid[n - 15 + i][8] = isDark
            }
        }
    }

    private fun writeVersionInfo(grid: Array<BooleanArray>, version: Int) {
        var remainder = version shl 12
        val poly = 0b1111100100101
        for (shift in 17 downTo 12) {
            if (((remainder ushr shift) and 1) != 0) {
                remainder = remainder xor (poly shl (shift - 12))
            }
        }
        val bits = (version shl 12) or remainder
        val n = grid.size

        for (r in 0 until 6) {
            for (c in 0 until 3) {
                val bitIndex = 17 - (r * 3 + c)
                val isDark = ((bits ushr bitIndex) and 1) == 1
                grid[r][n - 11 + c] = isDark
                grid[n - 11 + c][r] = isDark
            }
        }
    }

    private fun scoreMatrixPenalty(grid: Array<BooleanArray>): Int {
        val n = grid.size
        var penalty = 0

        for (r in 0 until n) {
            var streak = 1
            for (c in 1 until n) {
                if (grid[r][c] == grid[r][c - 1]) {
                    streak++
                } else {
                    if (streak >= 5) penalty += 3 + (streak - 5)
                    streak = 1
                }
            }
            if (streak >= 5) penalty += 3 + (streak - 5)
        }

        for (c in 0 until n) {
            var streak = 1
            for (r in 1 until n) {
                if (grid[r][c] == grid[r - 1][c]) {
                    streak++
                } else {
                    if (streak >= 5) penalty += 3 + (streak - 5)
                    streak = 1
                }
            }
            if (streak >= 5) penalty += 3 + (streak - 5)
        }

        for (r in 0 until n - 1) {
            for (c in 0 until n - 1) {
                val color = grid[r][c]
                if (color == grid[r][c + 1] && color == grid[r + 1][c] && color == grid[r + 1][c + 1]) {
                    penalty += 3
                }
            }
        }

        var darkModules = 0
        for (r in 0 until n) {
            for (c in 0 until n) {
                if (grid[r][c]) darkModules++
            }
        }
        val darkRatioPercent = (darkModules * 100) / (n * n)
        val lowerStep = (darkRatioPercent / 5) * 5
        val upperStep = lowerStep + 5
        penalty += minOf(abs(lowerStep - 50), abs(upperStep - 50)) * 2

        return penalty
    }
}
