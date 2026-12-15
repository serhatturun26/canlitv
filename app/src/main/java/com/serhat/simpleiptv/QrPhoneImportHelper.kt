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
            text = "Telefon tarayıcısından şu adrese girin:\n\n$importUrl\n\nAçılan formdan Xtream veya M3U8 gönderin."
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#212121"))
        }

        val ivQr = ImageView(activity).apply {
            val sizePx = (220 * activity.resources.displayMetrics.density).toInt()
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                topMargin = 16
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(generateQrLikeMatrixBitmap(importUrl, sizePx))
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
            .setTitle("Telefondan Liste Yükle")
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
                    launch {
                        handleClient(clientSocket) { mode, host, user, pass, m3uUrl ->
                            withContext(Dispatchers.Main) {
                                tvStatus?.text = "Veri alındı, kaydediliyor..."
                                dialog?.dismiss()
                                dialog = null
                            }
                            stopServer()
                            withContext(Dispatchers.Main) {
                                onImported(mode, host, user, pass, m3uUrl)
                            }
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
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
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
                    val mode = params["mode"].orEmpty().trim()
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

    private fun generateQrLikeMatrixBitmap(content: String, sizePx: Int): Bitmap {
        val gridSize = 29
        val matrix = Array(gridSize) { BooleanArray(gridSize) }

        fun drawFinder(top: Int, left: Int) {
            for (r in -1..7) {
                for (c in -1..7) {
                    val rr = top + r
                    val cc = left + c
                    if (rr !in 0 until gridSize || cc !in 0 until gridSize) continue
                    val isBorder = r == -1 || r == 7 || c == -1 || c == 7
                    val isOuter = r == 0 || r == 6 || c == 0 || c == 6
                    val isInner = r in 2..4 && c in 2..4
                    matrix[rr][cc] = !isBorder && (isOuter || isInner)
                }
            }
        }

        drawFinder(1, 1)
        drawFinder(1, gridSize - 8)
        drawFinder(gridSize - 8, 1)

        val bytes = content.toByteArray(Charsets.UTF_8)
        var bitCursor = 0
        for (r in 0 until gridSize) {
            for (c in 0 until gridSize) {
                if (matrix[r][c]) continue
                val inTopLeft = r in 0..8 && c in 0..8
                val inTopRight = r in 0..8 && c in (gridSize - 9) until gridSize
                val inBottomLeft = r in (gridSize - 9) until gridSize && c in 0..8
                if (inTopLeft || inTopRight || inBottomLeft) continue

                val byteVal = bytes[bitCursor % bytes.size].toInt()
                val bit = ((byteVal + r * 31 + c * 17) shr (bitCursor % 8)) and 1
                matrix[r][c] = bit == 1
                bitCursor++
            }
        }

        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val cell = (sizePx / gridSize).coerceAtLeast(1)
        val offsetX = ((sizePx - cell * gridSize) / 2).coerceAtLeast(0)
        val offsetY = ((sizePx - cell * gridSize) / 2).coerceAtLeast(0)

        bmp.eraseColor(Color.WHITE)
        for (r in 0 until gridSize) {
            for (c in 0 until gridSize) {
                if (matrix[r][c]) {
                    val x0 = offsetX + c * cell
                    val y0 = offsetY + r * cell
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
