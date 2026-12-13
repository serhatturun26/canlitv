package com.example.simpleottplayer

import android.graphics.Bitmap
import android.graphics.Color
import java.nio.charset.StandardCharsets
import kotlin.math.abs

object QrCodeGenerator {

    private data class VersionSpec(
        val version: Int,
        val totalCodewords: Int,
        val ecCodewordsPerBlock: Int,
        val numBlocksGroup1: Int,
        val dataCodewordsGroup1: Int,
        val numBlocksGroup2: Int,
        val dataCodewordsGroup2: Int,
        val alignmentCenters: IntArray
    ) {
        val size: Int get() = 17 + 4 * version
        val totalDataCodewords: Int
            get() = numBlocksGroup1 * dataCodewordsGroup1 + numBlocksGroup2 * dataCodewordsGroup2
        val maxByteCapacity: Int
            get() = totalDataCodewords - 2
    }

    private val SPECS = listOf(
        VersionSpec(2, 44, 10, 1, 27, 0, 0, intArrayOf(6, 18)),
        VersionSpec(3, 70, 15, 1, 44, 0, 0, intArrayOf(6, 22)),
        VersionSpec(4, 100, 20, 2, 32, 0, 0, intArrayOf(6, 26)),
        VersionSpec(5, 134, 26, 2, 43, 0, 0, intArrayOf(6, 30)),
        VersionSpec(6, 172, 18, 4, 27, 0, 0, intArrayOf(6, 34)),
        VersionSpec(7, 196, 20, 4, 31, 0, 0, intArrayOf(6, 22, 38)),
        VersionSpec(8, 242, 24, 2, 38, 2, 39, intArrayOf(6, 24, 42))
    )

    private val GF_EXP = IntArray(256)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_LOG[x] = i
            x = x shl 1
            if (x and 0x100 != 0) {
                x = x xor 0x11D
            }
        }
        GF_EXP[255] = GF_EXP[0]
    }

    fun createBitmap(payload: String, sizePx: Int = 560, quietZoneModules: Int = 4): Bitmap {
        val bytes = payload.toByteArray(StandardCharsets.UTF_8)
        val spec = SPECS.firstOrNull { bytes.size <= it.maxByteCapacity }
            ?: throw IllegalArgumentException("QR metni cok uzun (${bytes.size} byte)")

        val dataCodewords = buildDataCodewords(bytes, spec)
        val finalCodewords = interleaveWithEc(dataCodewords, spec)
        val bestMatrix = buildBestMaskedMatrix(finalCodewords, spec)

        val totalModules = spec.size + quietZoneModules * 2
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val cellSize = sizePx.toFloat() / totalModules.toFloat()

        for (y in 0 until sizePx) {
            val my = (y / cellSize).toInt() - quietZoneModules
            for (x in 0 until sizePx) {
                val mx = (x / cellSize).toInt() - quietZoneModules
                val isDark = if (mx in 0 until spec.size && my in 0 until spec.size) {
                    bestMatrix[my][mx]
                } else {
                    false
                }
                bmp.setPixel(x, y, if (isDark) Color.BLACK else Color.WHITE)
            }
        }
        return bmp
    }

    private fun buildDataCodewords(data: ByteArray, spec: VersionSpec): ByteArray {
        val bits = mutableListOf<Int>()

        fun pushBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                bits.add((value ushr i) and 1)
            }
        }

        // Byte mode = 0100
        pushBits(0b0100, 4)
        // Character count indicator (8 bits for versions 1..9 in byte mode)
        pushBits(data.size, 8)
        for (b in data) {
            pushBits(b.toInt() and 0xFF, 8)
        }

        val maxBits = spec.totalDataCodewords * 8
        val terminatorLen = minOf(4, maxBits - bits.size)
        repeat(terminatorLen) { bits.add(0) }

        while (bits.size % 8 != 0 && bits.size < maxBits) {
            bits.add(0)
        }

        val out = ByteArray(spec.totalDataCodewords)
        var idx = 0
        var bitPtr = 0
        while (idx < out.size) {
            var byteVal = 0
            for (b in 0 until 8) {
                val bit = if (bitPtr < bits.size) bits[bitPtr++] else 0
                byteVal = (byteVal shl 1) or bit
            }
            out[idx++] = byteVal.toByte()
        }

        val padBytes = listOf(0xEC, 0x11)
        var padIdx = 0
        for (i in (bits.size / 8) until out.size) {
            out[i] = padBytes[padIdx % padBytes.size].toByte()
            padIdx++
        }
        return out
    }

    private fun interleaveWithEc(dataCodewords: ByteArray, spec: VersionSpec): IntArray {
        val totalBlocks = spec.numBlocksGroup1 + spec.numBlocksGroup2
        val dataBlocks = Array(totalBlocks) { IntArray(0) }
        val ecBlocks = Array(totalBlocks) { IntArray(0) }
        val generator = reedSolomonGenerator(spec.ecCodewordsPerBlock)

        var offset = 0
        for (b in 0 until totalBlocks) {
            val len = if (b < spec.numBlocksGroup1) spec.dataCodewordsGroup1 else spec.dataCodewordsGroup2
            val block = IntArray(len) { i -> dataCodewords[offset + i].toInt() and 0xFF }
            offset += len
            dataBlocks[b] = block
            ecBlocks[b] = reedSolomonRemainder(block, generator)
        }

        val result = mutableListOf<Int>()
        val maxDataLen = maxOf(spec.dataCodewordsGroup1, spec.dataCodewordsGroup2)
        for (i in 0 until maxDataLen) {
            for (b in 0 until totalBlocks) {
                if (i < dataBlocks[b].size) {
                    result.add(dataBlocks[b][i])
                }
            }
        }
        for (i in 0 until spec.ecCodewordsPerBlock) {
            for (b in 0 until totalBlocks) {
                if (i < ecBlocks[b].size) {
                    result.add(ecBlocks[b][i])
                }
            }
        }
        return result.toIntArray()
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[(GF_LOG[a] + GF_LOG[b]) % 255]
    }

    private fun reedSolomonGenerator(ecLen: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until ecLen) {
            val factor = intArrayOf(1, GF_EXP[i])
            val next = IntArray(poly.size + 1)
            for (aIdx in poly.indices) {
                for (bIdx in factor.indices) {
                    next[aIdx + bIdx] = next[aIdx + bIdx] xor gfMul(poly[aIdx], factor[bIdx])
                }
            }
            poly = next
        }
        return poly.copyOfRange(1, poly.size)
    }

    private fun reedSolomonRemainder(data: IntArray, generator: IntArray): IntArray {
        val ecLen = generator.size
        val rem = IntArray(ecLen)
        for (d in data) {
            val factor = d xor rem[0]
            for (i in 0 until ecLen - 1) {
                rem[i] = rem[i + 1]
            }
            rem[ecLen - 1] = 0
            if (factor != 0) {
                for (i in 0 until ecLen) {
                    rem[i] = rem[i] xor gfMul(generator[ecLen - 1 - i], factor)
                }
            }
        }
        return rem
    }

    private fun buildBestMaskedMatrix(codewords: IntArray, spec: VersionSpec): Array<BooleanArray> {
        var bestScore = Int.MAX_VALUE
        var bestGrid: Array<BooleanArray>? = null

        for (mask in 0 until 8) {
            val size = spec.size
            val grid = Array(size) { BooleanArray(size) }
            val reserved = Array(size) { BooleanArray(size) }

            placeFunctionPatterns(grid, reserved, spec)
            placeDataBits(grid, reserved, codewords, mask)
            placeFormatBits(grid, mask)
            if (spec.version >= 7) {
                placeVersionBits(grid, spec.version)
            }

            val penalty = evaluatePenalty(grid)
            if (penalty < bestScore) {
                bestScore = penalty
                bestGrid = grid
            }
        }
        return bestGrid!!
    }

    private fun placeFunctionPatterns(
        grid: Array<BooleanArray>,
        reserved: Array<BooleanArray>,
        spec: VersionSpec
    ) {
        val size = spec.size

        fun drawFinder(top: Int, left: Int) {
            for (r in -1..7) {
                for (c in -1..7) {
                    val rr = top + r
                    val cc = left + c
                    if (rr !in 0 until size || cc !in 0 until size) continue
                    val dark = r in 0..6 && (c == 0 || c == 6 || r == 0 || r == 6 || (r in 2..4 && c in 2..4))
                    grid[rr][cc] = dark
                    reserved[rr][cc] = true
                }
            }
        }

        drawFinder(0, 0)
        drawFinder(0, size - 7)
        drawFinder(size - 7, 0)

        // Alignment patterns
        val centers = spec.alignmentCenters
        for (rCenter in centers) {
            for (cCenter in centers) {
                if ((rCenter < 9 && cCenter < 9) ||
                    (rCenter < 9 && cCenter > size - 10) ||
                    (rCenter > size - 10 && cCenter < 9)
                ) {
                    continue
                }
                for (dr in -2..2) {
                    for (dc in -2..2) {
                        val rr = rCenter + dr
                        val cc = cCenter + dc
                        val dark = abs(dr) == 2 || abs(dc) == 2 || (dr == 0 && dc == 0)
                        grid[rr][cc] = dark
                        reserved[rr][cc] = true
                    }
                }
            }
        }

        // Timing patterns
        for (i in 8 until size - 8) {
            val dark = (i % 2 == 0)
            grid[6][i] = dark
            reserved[6][i] = true
            grid[i][6] = dark
            reserved[i][6] = true
        }

        // Dark module
        grid[size - 8][8] = true
        reserved[size - 8][8] = true

        // Reserve format info areas
        for (i in 0 until 9) {
            if (i < size) {
                reserved[8][i] = true
                reserved[i][8] = true
            }
        }
        for (i in 0 until 8) {
            reserved[8][size - 1 - i] = true
            reserved[size - 1 - i][8] = true
        }

        // Reserve version info areas for v >= 7
        if (spec.version >= 7) {
            for (i in 0 until 6) {
                for (j in 0 until 3) {
                    reserved[i][size - 11 + j] = true
                    reserved[size - 11 + j][i] = true
                }
            }
        }
    }

    private fun maskCondition(mask: Int, r: Int, c: Int): Boolean = when (mask) {
        0 -> (r + c) % 2 == 0
        1 -> r % 2 == 0
        2 -> c % 3 == 0
        3 -> (r + c) % 3 == 0
        4 -> ((r / 2) + (c / 3)) % 2 == 0
        5 -> ((r * c) % 2) + ((r * c) % 3) == 0
        6 -> ((((r * c) % 2) + ((r * c) % 3)) % 2) == 0
        else -> ((((r + c) % 2) + ((r * c) % 3)) % 2) == 0
    }

    private fun placeDataBits(
        grid: Array<BooleanArray>,
        reserved: Array<BooleanArray>,
        codewords: IntArray,
        mask: Int
    ) {
        val size = grid.size
        var bitIndex = 0
        val totalBits = codewords.size * 8

        var col = size - 1
        var goingUp = true
        while (col > 0) {
            if (col == 6) col--
            val rows = if (goingUp) (size - 1 downTo 0) else (0 until size)
            for (row in rows) {
                for (cOffset in 0..1) {
                    val c = col - cOffset
                    if (reserved[row][c]) continue
                    val rawBit = if (bitIndex < totalBits) {
                        ((codewords[bitIndex / 8] ushr (7 - (bitIndex % 8))) and 1) == 1
                    } else {
                        false
                    }
                    bitIndex++
                    grid[row][c] = if (maskCondition(mask, row, c)) !rawBit else rawBit
                }
            }
            col -= 2
            goingUp = !goingUp
        }
    }

    private fun placeFormatBits(grid: Array<BooleanArray>, mask: Int) {
        // EC level M = 00
        val dataBits = (0b00 shl 3) or (mask and 0b111)
        var rem = dataBits shl 10
        val generator = 0b10100110111
        for (bit in 14 downTo 10) {
            if (((rem ushr bit) and 1) != 0) {
                rem = rem xor (generator shl (bit - 10))
            }
        }
        val formatInfo = ((dataBits shl 10) or rem) xor 0b101010000010010

        val size = grid.size
        for (i in 0 until 15) {
            val dark = ((formatInfo ushr (14 - i)) and 1) == 1

            // Around top-left
            when {
                i < 6 -> grid[i][8] = dark
                i == 6 -> grid[7][8] = dark
                i == 7 -> grid[8][8] = dark
                i == 8 -> grid[8][7] = dark
                else -> grid[8][14 - i] = dark
            }

            // Top-right and bottom-left copies
            if (i < 8) {
                grid[8][size - 1 - i] = dark
            } else {
                grid[size - 15 + i][8] = dark
            }
        }
    }

    private fun placeVersionBits(grid: Array<BooleanArray>, version: Int) {
        var rem = version shl 12
        val generator = 0b1111100100101
        for (bit in 17 downTo 12) {
            if (((rem ushr bit) and 1) != 0) {
                rem = rem xor (generator shl (bit - 12))
            }
        }
        val versionInfo = (version shl 12) or rem
        val size = grid.size

        for (i in 0 until 18) {
            val dark = ((versionInfo ushr i) and 1) == 1
            val r = i / 3
            val c = i % 3
            grid[r][size - 11 + c] = dark
            grid[size - 11 + c][r] = dark
        }
    }

    private fun evaluatePenalty(grid: Array<BooleanArray>): Int {
        val size = grid.size
        var score = 0

        // Rule 1: adjacent same color in row/col
        for (r in 0 until size) {
            var run = 1
            for (c in 1 until size) {
                if (grid[r][c] == grid[r][c - 1]) {
                    run++
                } else {
                    if (run >= 5) score += 3 + (run - 5)
                    run = 1
                }
            }
            if (run >= 5) score += 3 + (run - 5)
        }
        for (c in 0 until size) {
            var run = 1
            for (r in 1 until size) {
                if (grid[r][c] == grid[r - 1][c]) {
                    run++
                } else {
                    if (run >= 5) score += 3 + (run - 5)
                    run = 1
                }
            }
            if (run >= 5) score += 3 + (run - 5)
        }

        // Rule 2: 2x2 blocks
        for (r in 0 until size - 1) {
            for (c in 0 until size - 1) {
                val v = grid[r][c]
                if (v == grid[r][c + 1] && v == grid[r + 1][c] && v == grid[r + 1][c + 1]) {
                    score += 3
                }
            }
        }

        // Rule 4: dark module ratio
        var darkCount = 0
        for (r in 0 until size) {
            for (c in 0 until size) {
                if (grid[r][c]) darkCount++
            }
        }
        val total = size * size
        val percent = (darkCount * 100) / total
        val prev5 = (percent / 5) * 5
        val next5 = prev5 + 5
        score += minOf(abs(prev5 - 50), abs(next5 - 50)) * 2

        return score
    }
}
