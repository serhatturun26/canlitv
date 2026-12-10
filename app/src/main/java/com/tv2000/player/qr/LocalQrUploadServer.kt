package com.tv2000.player.qr

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import com.tv2000.player.model.XtreamConfig
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class LocalQrUploadServer(
    private val context: Context,
    private val port: Int = 8080,
    private val onPayloadReceived: (QrImportPayload) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null

    fun getDeviceLocalIp(): String {
        runCatching {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val wifiIp = wifiManager?.connectionInfo?.ipAddress ?: 0
            if (wifiIp != 0) {
                return String.format(
                    Locale.US,
                    "%d.%d.%d.%d",
                    wifiIp and 0xff,
                    wifiIp shr 8 and 0xff,
                    wifiIp shr 16 and 0xff,
                    wifiIp shr 24 and 0xff
                )
            }
        }
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        return addr.hostAddress ?: continue
                    }
                }
            }
        }
        return "127.0.0.1"
    }

    fun getUploadUrl(): String = "http://${getDeviceLocalIp()}:$port/"

    fun getDeviceId(): String {
        val mac = getMacAddress()
        val clean = mac.replace(":", "").uppercase(Locale.US)
        return if (clean.length >= 8) {
            "${clean.substring(0, 2)}:${clean.substring(2, 4)}:${clean.substring(4, 6)}:${clean.substring(6, 8)}:UA"
        } else {
            "GG:8C:TE:A7:8T:UA"
        }
    }

    fun getMacAddress(): String {
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                val mac = intf.hardwareAddress ?: continue
                if (mac.isNotEmpty() && !intf.isLoopback) {
                    return mac.joinToString(":") { String.format(Locale.US, "%02X", it) }
                }
            }
        }
        return "08:22:30:21:89:90"
    }

    fun start() {
        if (running.getAndSet(true)) return
        acceptThread = Thread {
            runCatching {
                val socket = ServerSocket(port)
                serverSocket = socket
                while (running.get()) {
                    val client = socket.accept()
                    Thread { handleClient(client) }.start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread = null
    }

    private fun handleClient(client: Socket) {
        client.use { sock ->
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            val method = parts.getOrElse(0) { "GET" }
            val path = parts.getOrElse(1) { "/" }

            var contentLength = 0
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.lowercase(Locale.US).startsWith("content-length:")) {
                    contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }

            val bodyBuilder = StringBuilder()
            if (contentLength > 0) {
                val buf = CharArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val r = reader.read(buf, readTotal, contentLength - readTotal)
                    if (r <= 0) break
                    readTotal += r
                }
                bodyBuilder.append(buf, 0, readTotal)
            }

            val out: OutputStream = sock.getOutputStream()
            if (method.equals("POST", ignoreCase = true) && path.startsWith("/upload")) {
                val params = parseFormUrlEncoded(bodyBuilder.toString())
                val mode = params["mode"].orEmpty()
                if (mode.equals("xtream", ignoreCase = true)) {
                    val host = params["host"].orEmpty().trim()
                    val user = params["username"].orEmpty().trim()
                    val pass = params["password"].orEmpty().trim()
                    if (host.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) {
                        mainHandler.post {
                            onPayloadReceived(QrImportPayload.Xtream(XtreamConfig(host, user, pass)))
                        }
                        writeHttpResponse(out, 200, buildResultHtml("Xtream listesi cihazınıza gönderildi!"))
                        return
                    }
                } else {
                    val m3u = params["m3u_url"].orEmpty().trim()
                    if (m3u.isNotBlank()) {
                        mainHandler.post {
                            onPayloadReceived(QrImportPayload.M3u(m3u))
                        }
                        writeHttpResponse(out, 200, buildResultHtml("M3U8 / M3U listesi cihazınıza gönderildi!"))
                        return
                    }
                }
                writeHttpResponse(out, 400, buildResultHtml("Eksik bilgi girdiniz. Lütfen geri dönüp tekrar deneyin."))
            } else {
                writeHttpResponse(out, 200, buildUploadFormHtml(getUploadUrl()))
            }
        }
    }

    private fun parseFormUrlEncoded(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return raw.split("&").mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val k = URLDecoder.decode(pair.substring(0, eq), "UTF-8")
            val v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
            k to v
        }.toMap()
    }

    private fun writeHttpResponse(out: OutputStream, code: Int, html: String) {
        val statusText = if (code == 200) "OK" else "Bad Request"
        val bytes = html.toByteArray(StandardCharsets.UTF_8)
        val headers = "HTTP/1.1 $code $statusText\r\n" +
            "Content-Type: text/html; charset=UTF-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(StandardCharsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun buildUploadFormHtml(uploadUrl: String): String = """
        <!doctype html>
        <html lang="tr">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width,initial-scale=1">
          <title>2000TV Yerel Ağ Liste Yükleme</title>
          <style>
            body{font-family:sans-serif;background:#0a1222;color:#f8fafc;margin:0;padding:20px}
            .card{max-width:480px;margin:auto;background:#0e172a;border:1px solid #1e3a5f;border-radius:12px;padding:18px}
            h2{color:#fbbf24;margin-top:0}
            p{color:#94a3b8;font-size:13px}
            label{display:block;margin-top:12px;font-size:13px;color:#38bdf8}
            input,select{width:100%;padding:10px;margin-top:6px;border-radius:8px;border:1px solid #1e3a5f;background:#060b16;color:#fff;box-sizing:border-box}
            button{width:100%;margin-top:16px;padding:12px;border:0;border-radius:8px;background:#1d4ed8;color:#fff;font-weight:bold;font-size:15px}
          </style>
        </head>
        <body>
          <div class="card">
            <h2>2000TV Liste Yükleme</h2>
            <p>Cihaz adresi: $uploadUrl</p>
            <form method="post" action="/upload">
              <label>Yöntem</label>
              <select id="mode" name="mode" onchange="toggleMode()">
                <option value="xtream">Xtream Codes</option>
                <option value="m3u">M3U8 / M3U Bağlantısı</option>
              </select>

              <div id="xtreamBox">
                <label>Sunucu URL</label>
                <input type="text" name="host" placeholder="http://panel.ornek.com:8080">
                <label>Kullanıcı Adı</label>
                <input type="text" name="username" placeholder="kullanici">
                <label>Şifre</label>
                <input type="password" name="password" placeholder="sifre">
              </div>

              <div id="m3uBox" style="display:none">
                <label>M3U8 / M3U URL</label>
                <input type="text" name="m3u_url" placeholder="http://.../playlist.m3u8">
              </div>

              <button type="submit">Cihaza Gönder ve Yükle</button>
            </form>
          </div>
          <script>
            function toggleMode(){
              var m = document.getElementById('mode').value;
              document.getElementById('xtreamBox').style.display = m === 'xtream' ? 'block' : 'none';
              document.getElementById('m3uBox').style.display = m === 'm3u' ? 'block' : 'none';
            }
          </script>
        </body>
        </html>
    """.trimIndent()

    private fun buildResultHtml(message: String): String = """
        <!doctype html>
        <html lang="tr">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width,initial-scale=1">
          <title>2000TV</title>
          <style>
            body{font-family:sans-serif;background:#0a1222;color:#f8fafc;display:flex;align-items:center;justify-content:center;height:100vh;margin:0;padding:20px;box-sizing:border-box}
            .box{max-width:420px;background:#0e172a;border:1px solid #38bdf8;border-radius:12px;padding:20px;text-align:center}
            a{display:inline-block;margin-top:14px;color:#fbbf24;text-decoration:none;font-weight:bold}
          </style>
        </head>
        <body>
          <div class="box">
            <h3>$message</h3>
            <a href="/">Yeni Liste Gönder</a>
          </div>
        </body>
        </html>
    """.trimIndent()
}
