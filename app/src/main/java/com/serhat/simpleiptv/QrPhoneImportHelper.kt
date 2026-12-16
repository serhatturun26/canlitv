package com.serhat.simpleiptv

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Color
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

class QrPhoneImportHelper(
    private val activity: AppCompatActivity,
    private val scope: CoroutineScope,
    private val onImported: (mode: String, host: String, user: String, pass: String, m3uUrl: String) -> Unit
) {

    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private var dialog: AlertDialog? = null
    private var tvStatus: TextView? = null

    fun startImportDialog() {
        stopServer()

        val ipAddress = getLocalIpv4Address()
        if (ipAddress == null) {
            AlertDialog.Builder(activity)
                .setTitle("Wi-Fi Bağlantısı Gerekli")
                .setMessage("Yerel IP adresi alınamadı. TV ve telefonun aynı Wi-Fi ağına bağlı olduğundan emin olun.")
                .setPositiveButton("Tamam", null)
                .show()
            return
        }

        val port = 8080
        val importUrl = "http://$ipAddress:$port/"

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(36, 28, 36, 20)
        }

        val tvInfo = TextView(activity).apply {
            text = "Telefon kamerasıyla QR kodu okutun veya şu adrese girin:\n\n$importUrl"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#212121"))
        }

        val ivQr = ImageView(activity).apply {
            val sizePx = (260 * activity.resources.displayMetrics.density).toInt()
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                topMargin = 16
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(QrCodeGenerator.encode(importUrl, sizePx))
        }

        val statusView = TextView(activity).apply {
            text = "Telefondan veri bekleniyor..."
            textSize = 13f
            setTextColor(Color.parseColor("#1976D2"))
            setPadding(0, 16, 0, 0)
        }
        tvStatus = statusView

        container.addView(tvInfo)
        container.addView(ivQr)
        container.addView(statusView)

        dialog = AlertDialog.Builder(activity)
            .setTitle("QR ile Telefondan Yükle")
            .setView(container)
            .setNegativeButton("Kapat") { _, _ -> stopServer() }
            .setOnCancelListener { stopServer() }
            .show()

        serverJob = scope.launch(Dispatchers.IO) {
            try {
                val socketServer = ServerSocket(port)
                serverSocket = socketServer

                while (!socketServer.isClosed) {
                    val clientSocket = try {
                        socketServer.accept()
                    } catch (_: Exception) {
                        break
                    }
                    handleClient(clientSocket) { mode, host, user, pass, m3uUrl ->
                        withContext(Dispatchers.Main) {
                            try {
                                dialog?.dismiss()
                            } catch (_: Exception) {
                            }
                            dialog = null
                            stopServer()
                            onImported(mode, host, user, pass, m3uUrl)
                        }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    tvStatus?.text = "Sunucu hatası: ${e.message ?: e.javaClass.simpleName}"
                }
            }
        }
    }

    fun stopServer() {
        serverJob?.cancel()
        serverJob = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
    }

    private suspend fun handleClient(
        socket: Socket,
        onDataReceived: suspend (String, String, String, String, String) -> Unit
    ) {
        try {
            socket.use { s ->
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                val method = parts.getOrElse(0) { "GET" }
                val path = parts.getOrElse(1) { "/" }

                var contentLength = 0
                while (true) {
                    val headerLine = reader.readLine()
                    if (headerLine.isNullOrEmpty()) break
                    if (headerLine.lowercase().startsWith("content-length:")) {
                        contentLength = headerLine.substringAfter(":").trim().toIntOrNull() ?: 0
                    }
                }

                val bodyBuilder = StringBuilder()
                if (contentLength > 0) {
                    val buffer = CharArray(contentLength)
                    var totalRead = 0
                    while (totalRead < contentLength) {
                        val read = reader.read(buffer, totalRead, contentLength - totalRead)
                        if (read <= 0) break
                        totalRead += read
                    }
                    bodyBuilder.append(buffer, 0, totalRead)
                } else if (method.equals("POST", ignoreCase = true) && reader.ready()) {
                    while (reader.ready()) {
                        val ch = reader.read()
                        if (ch == -1) break
                        bodyBuilder.append(ch.toChar())
                    }
                }

                val output: OutputStream = s.getOutputStream()

                if (method.equals("OPTIONS", ignoreCase = true)) {
                    writeHttpResponse(output, "204 No Content", "text/plain; charset=utf-8", "")
                    output.flush()
                    return
                }

                if (method.equals("POST", ignoreCase = true) && path.startsWith("/import")) {
                    val rawBody = bodyBuilder.toString()
                    val params = parseFormUrlEncoded(rawBody)
                    val mode = params["mode"].orEmpty().trim().lowercase()
                    val host = params["host"].orEmpty().trim().removeSuffix("/")
                    val user = params["user"].orEmpty().trim()
                    val pass = params["pass"].orEmpty().trim()
                    val m3uUrl = params["m3u_url"].orEmpty().trim()

                    val isValid = (mode == "xtream" && host.isNotEmpty() && user.isNotEmpty() && pass.isNotEmpty()) ||
                        (mode == "m3u" && m3uUrl.isNotEmpty())

                    if (isValid) {
                        val responseJson = JSONObject().put("ok", true).toString()
                        writeHttpResponse(output, "200 OK", "application/json; charset=utf-8", responseJson)
                        output.flush()
                        onDataReceived(mode, host, user, pass, m3uUrl)
                        return
                    } else {
                        val responseJson = JSONObject().put("ok", false).put("error", "Eksik bilgi").toString()
                        writeHttpResponse(output, "400 Bad Request", "application/json; charset=utf-8", responseJson)
                        output.flush()
                        return
                    }
                }

                val html = buildImportHtml()
                writeHttpResponse(output, "200 OK", "text/html; charset=utf-8", html)
                output.flush()
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                tvStatus?.text = "İstek hatası: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    private fun writeHttpResponse(
        out: OutputStream,
        status: String,
        contentType: String,
        body: String
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $status\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Content-Type\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(bytes)
    }

    private fun parseFormUrlEncoded(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return raw.split("&").mapNotNull { pair ->
            val idx = pair.indexOf("=")
            if (idx <= 0) null
            else {
                val key = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }
                    .getOrDefault(pair.substring(0, idx))
                val value = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }
                    .getOrDefault(pair.substring(idx + 1))
                key to value
            }
        }.toMap()
    }

    private fun buildImportHtml(): String = """
        <!doctype html>
        <html lang="tr">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width,initial-scale=1">
          <title>Simple IPTV Yükleme</title>
          <style>
            body { font-family: Arial, sans-serif; background:#12151c; color:#fff; margin:0; padding:20px; }
            .box { max-width:440px; margin:0 auto; background:#1e2430; padding:20px; border-radius:12px; }
            h2 { margin-top:0; color:#ffd700; }
            label { display:block; margin-top:12px; font-size:14px; color:#cfd8dc; }
            select, input { width:100%; box-sizing:border-box; padding:10px; margin-top:6px; border-radius:8px; border:1px solid #455a64; background:#12151c; color:#fff; font-size:15px; }
            button { width:100%; margin-top:18px; padding:12px; border:0; border-radius:8px; background:#1976d2; color:#fff; font-size:16px; font-weight:bold; cursor:pointer; }
            .msg { margin-top:14px; font-size:14px; }
          </style>
        </head>
        <body>
          <div class="box">
            <h2>TV'ye Liste Gönder</h2>
            <label>Kaynak Türü</label>
            <select id="mode" onchange="toggleFields()">
              <option value="xtream">Xtream Codes API</option>
              <option value="m3u">M3U / M3U8 Linki</option>
            </select>
            <div id="xtreamFields">
              <label>Sunucu Adresi (Host)</label>
              <input id="host" placeholder="http://sunucu.com:8080">
              <label>Kullanıcı Adı</label>
              <input id="user" placeholder="Kullanıcı adı">
              <label>Şifre</label>
              <input id="pass" type="password" placeholder="Şifre">
            </div>
            <div id="m3uFields" style="display:none">
              <label>M3U / M3U8 URL</label>
              <input id="m3u_url" placeholder="https://ornek.com/liste.m3u8">
            </div>
            <button onclick="sendData()">TV'ye Gönder</button>
            <div id="msg" class="msg"></div>
          </div>
          <script>
            function toggleFields() {
              const isXtream = document.getElementById('mode').value === 'xtream';
              document.getElementById('xtreamFields').style.display = isXtream ? 'block' : 'none';
              document.getElementById('m3uFields').style.display = isXtream ? 'none' : 'block';
            }
            async function sendData() {
              const mode = document.getElementById('mode').value;
              const body = new URLSearchParams({
                mode: mode,
                host: document.getElementById('host').value.trim(),
                user: document.getElementById('user').value.trim(),
                pass: document.getElementById('pass').value.trim(),
                m3u_url: document.getElementById('m3u_url').value.trim()
              }).toString();
              const msgEl = document.getElementById('msg');
              msgEl.textContent = 'Gönderiliyor...';
              try {
                const res = await fetch('/import', {
                  method: 'POST',
                  headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
                  body: body
                });
                const data = await res.json();
                if (data.ok) {
                  msgEl.style.color = '#66bb6a';
                  msgEl.textContent = 'Gönderildi! TV listeleri yüklüyor.';
                } else {
                  msgEl.style.color = '#ef5350';
                  msgEl.textContent = data.error || 'Eksik bilgi girdiniz.';
                }
              } catch (e) {
                msgEl.style.color = '#ef5350';
                msgEl.textContent = 'Bağlantı hatası: ' + e;
              }
            }
          </script>
        </body>
        </html>
    """.trimIndent()

    private fun getLocalIpv4Address(): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = intf.inetAddresses
                for (addr in addrs) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (!ip.startsWith("169.254.")) {
                            return ip
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    /**
     * Harici kütüphane olmadan QR Version 3 (29x29, ECC Level L) Byte-mode QR kod üretir.
     */
    private object QrCodeGenerator {
        private const val SIZE = 29
        private const val TOTAL_DATA_CODEWORDS = 55
        private const val EC_CODEWORDS = 15

        private val GF_EXP = IntArray(512)
        private val GF_LOG = IntArray(256)

        init {
            var x = 1
            for (i in 0 until 255) {
                GF_EXP[i] = x
                GF_LOG[x] = i
                x = x shl 1
                if ((x and 0x100) != 0) {
                    x = x xor 0x11D
                }
            }
            for (i in 255 until 512) {
                GF_EXP[i] = GF_EXP[i - 255]
            }
        }

        private fun gfMul(a: Int, b: Int): Int {
            if (a == 0 || b == 0) return 0
            return GF_EXP[(GF_LOG[a] + GF_LOG[b]) % 255]
        }

        private fun buildGeneratorPoly(ecCount: Int): IntArray {
            var poly = intArrayOf(1)
            for (i in 0 until ecCount) {
                val next = IntArray(poly.size + 1)
                val factor = GF_EXP[i]
                for (j in poly.indices) {
                    next[j] = next[j] xor poly[j]
                    next[j + 1] = next[j + 1] xor gfMul(poly[j], factor)
                }
                poly = next
            }
            return poly
        }

        private fun computeReedSolomon(data: IntArray, ecCount: Int): IntArray {
            val gen = buildGeneratorPoly(ecCount)
            val ec = IntArray(ecCount)
            for (b in data) {
                val factor = b xor ec[0]
                for (i in 0 until ecCount - 1) {
                    ec[i] = ec[i + 1] xor gfMul(gen[i + 1], factor)
                }
                ec[ecCount - 1] = gfMul(gen[ecCount], factor)
            }
            return ec
        }

        private fun buildDataCodewords(text: String): IntArray {
            val rawBytes = text.toByteArray(Charsets.ISO_8859_1)
                .take(TOTAL_DATA_CODEWORDS - 3)
                .map { it.toInt() and 0xFF }

            val bits = ArrayList<Int>(TOTAL_DATA_CODEWORDS * 8)
            fun addBits(value: Int, count: Int) {
                for (i in count - 1 downTo 0) {
                    bits.add((value ushr i) and 1)
                }
            }

            // Byte mode indicator (0100) + 8-bit character count for Version 1-9
            addBits(0b0100, 4)
            addBits(rawBytes.size, 8)
            for (b in rawBytes) {
                addBits(b, 8)
            }

            // Terminator (up to 4 zero bits)
            val maxBits = TOTAL_DATA_CODEWORDS * 8
            val terminatorLen = minOf(4, maxBits - bits.size)
            if (terminatorLen > 0) {
                addBits(0, terminatorLen)
            }

            // Pad to byte boundary
            while (bits.size % 8 != 0) {
                bits.add(0)
            }

            val codewords = IntArray(TOTAL_DATA_CODEWORDS)
            var idx = 0
            var cwIndex = 0
            while (idx + 7 < bits.size && cwIndex < TOTAL_DATA_CODEWORDS) {
                var byteVal = 0
                for (b in 0 until 8) {
                    byteVal = (byteVal shl 1) or bits[idx + b]
                }
                codewords[cwIndex++] = byteVal
                idx += 8
            }

            val padBytes = intArrayOf(0xEC, 0x11)
            var padIdx = 0
            while (cwIndex < TOTAL_DATA_CODEWORDS) {
                codewords[cwIndex++] = padBytes[padIdx % 2]
                padIdx++
            }
            return codewords
        }

        fun encode(content: String, sizePx: Int): Bitmap {
            val dataCw = buildDataCodewords(content)
            val ecCw = computeReedSolomon(dataCw, EC_CODEWORDS)
            val finalCw = IntArray(dataCw.size + ecCw.size)
            dataCw.copyInto(finalCw, 0)
            ecCw.copyInto(finalCw, dataCw.size)

            val dark = Array(SIZE) { BooleanArray(SIZE) }
            val reserved = Array(SIZE) { BooleanArray(SIZE) }

            fun setModule(r: Int, c: Int, isDark: Boolean, isReserved: Boolean) {
                if (r in 0 until SIZE && c in 0 until SIZE) {
                    dark[r][c] = isDark
                    if (isReserved) reserved[r][c] = true
                }
            }

            fun placeFinder(top: Int, left: Int) {
                for (r in -1..7) {
                    for (c in -1..7) {
                        val rr = top + r
                        val cc = left + c
                        if (rr !in 0 until SIZE || cc !in 0 until SIZE) continue
                        val isOuter = r == 0 || r == 6 || c == 0 || c == 6
                        val isInner = r in 2..4 && c in 2..4
                        val isSep = r == -1 || r == 7 || c == -1 || c == 7
                        setModule(rr, cc, !isSep && (isOuter || isInner), true)
                    }
                }
            }

            placeFinder(0, 0)
            placeFinder(0, SIZE - 7)
            placeFinder(SIZE - 7, 0)

            // Alignment pattern at (22, 22) for Version 3
            val alignCenter = 22
            for (r in -2..2) {
                for (c in -2..2) {
                    val rr = alignCenter + r
                    val cc = alignCenter + c
                    val isDark = maxOf(kotlin.math.abs(r), kotlin.math.abs(c)) != 1
                    setModule(rr, cc, isDark, true)
                }
            }

            // Timing patterns
            for (i in 8 until SIZE - 8) {
                val isDark = (i % 2) == 0
                if (!reserved[6][i]) setModule(6, i, isDark, true)
                if (!reserved[i][6]) setModule(i, 6, isDark, true)
            }

            // Dark module at (4 * 3 + 9, 8) = (21, 8)
            setModule(21, 8, true, true)

            // Reserve format info areas
            for (i in 0 until 9) {
                if (i < SIZE) {
                    reserved[8][i] = true
                    reserved[i][8] = true
                }
            }
            for (i in 0 until 8) {
                reserved[8][SIZE - 1 - i] = true
                reserved[SIZE - 1 - i][8] = true
            }

            // Place data bits in zigzag order (Mask 0: (r + c) % 2 == 0)
            val totalBits = finalCw.size * 8
            var bitIndex = 0
            var col = SIZE - 1
            var upward = true

            while (col > 0) {
                if (col == 6) col--
                val rowRange = if (upward) (SIZE - 1 downTo 0) else (0 until SIZE)
                for (r in rowRange) {
                    for (cOffset in 0..1) {
                        val c = col - cOffset
                        if (reserved[r][c]) continue
                        val rawBit = if (bitIndex < totalBits) {
                            ((finalCw[bitIndex / 8] ushr (7 - (bitIndex % 8))) and 1) == 1
                        } else {
                            false
                        }
                        bitIndex++
                        val masked = if (((r + c) % 2) == 0) !rawBit else rawBit
                        dark[r][c] = masked
                    }
                }
                col -= 2
                upward = !upward
            }

            // Format info for ECC Level L (01) and Mask 0 (000) -> data bits = 01000 -> BCH(15,5) masked with 101010000010010 = 0x5412
            // Standard format bits for Level L, Mask 0 is 0x77C4 (111011111000100)
            val formatBits = 0x77C4
            for (i in 0 until 15) {
                val bit = ((formatBits ushr (14 - i)) and 1) == 1
                // Around top-left finder
                when {
                    i < 6 -> setModule(8, i, bit, false)
                    i == 6 -> setModule(8, 7, bit, false)
                    i == 7 -> setModule(8, 8, bit, false)
                    i == 8 -> setModule(7, 8, bit, false)
                    else -> setModule(14 - i, 8, bit, false)
                }
                // Top-right and bottom-left copies
                if (i < 8) {
                    setModule(8, SIZE - 1 - i, bit, false)
                } else {
                    setModule(SIZE - 15 + i, 8, bit, false)
                }
            }

            // Quiet zone (2 modules border)
            val quiet = 2
            val fullModules = SIZE + quiet * 2
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val cell = (sizePx / fullModules).coerceAtLeast(1)
            val offsetX = ((sizePx - cell * fullModules) / 2).coerceAtLeast(0)
            val offsetY = ((sizePx - cell * fullModules) / 2).coerceAtLeast(0)

            bmp.eraseColor(Color.WHITE)
            for (r in 0 until SIZE) {
                for (c in 0 until SIZE) {
                    if (dark[r][c]) {
                        val x0 = offsetX + (c + quiet) * cell
                        val y0 = offsetY + (r + quiet) * cell
                        for (dy in 0 until cell) {
                            for (dx in 0 until cell) {
                                if (x0 + dx < sizePx && y0 + dy < sizePx) {
                                    bmp.setPixel(x0 + dx, y0 + dy, Color.BLACK)
                                }
                            }
                        }
                    }
                }
            }
            return bmp
        }
    }
}
