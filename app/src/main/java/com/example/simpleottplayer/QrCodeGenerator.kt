package com.example.simpleottplayer

import android.graphics.Bitmap
import android.graphics.Color
import java.nio.charset.StandardCharsets

object QrCodeGenerator {

    fun createBitmap(payload: String, sizePx: Int = 512): Bitmap {
        val bytes = payload.toByteArray(StandardCharsets.UTF_8)
        val matrix = encodePseudoQrMatrix(bytes)
        val count = matrix.size
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val cellSize = (sizePx.toFloat() / count.toFloat()).coerceAtLeast(1f)

        for (y in 0 until sizePx) {
            val gy = ((y / cellSize).toInt()).coerceIn(0, count - 1)
            for (x in 0 until sizePx) {
                val gx = ((x / cellSize).toInt()).coerceIn(0, count - 1)
                bmp.setPixel(x, y, if (matrix[gy][gx]) Color.BLACK else Color.WHITE)
            }
        }
        return bmp
    }

    private fun encodePseudoQrMatrix(data: ByteArray): Array<BooleanArray> {
        val n = 29
        val grid = Array(n) { BooleanArray(n) { false } }

        fun stampFinder(top: Int, left: Int) {
            for (r in -1..7) {
                for (c in -1..7) {
                    val rr = top + r
                    val cc = left + c
                    if (rr !in 0 until n || cc !in 0 until n) continue
                    val inOuter = r in 0..6 && (c == 0 || c == 6 || r == 0 || r == 6)
                    val inInner = r in 2..4 && c in 2..4
                    grid[rr][cc] = inOuter || inInner
                }
            }
        }

        stampFinder(0, 0)
        stampFinder(0, n - 7)
        stampFinder(n - 7, 0)

        for (i in 8 until n - 8) {
            grid[6][i] = (i % 2 == 0)
            grid[i][6] = (i % 2 == 0)
        }

        var bitCursor = 0
        val totalBits = data.size * 8
        for (r in 0 until n) {
            for (c in 0 until n) {
                if (grid[r][c]) continue
                if ((r < 8 && c < 8) || (r < 8 && c >= n - 8) || (r >= n - 8 && c < 8) || r == 6 || c == 6) {
                    continue
                }
                val bit = if (totalBits > 0) {
                    val byteIdx = (bitCursor / 8) % data.size
                    val shift = 7 - (bitCursor % 8)
                    ((data[byteIdx].toInt() shr shift) and 1) == 1
                } else {
                    ((r + c) % 2 == 0)
                }
                grid[r][c] = bit xor ((r * 3 + c) % 5 == 0)
                bitCursor++
            }
        }
        return grid
    }
}
