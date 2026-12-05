package com.serhat.iptv

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

data class RemotePlaylistPayload(
    val type: String, // "xtream" veya "m3u"
    val server: String = "",
    val username: String = "",
    val password: String = "",
    val m3uUrl: String = ""
)

class LocalRemoteServer(
    private val scope: CoroutineScope,
    private val port: Int = 8765,
    private val onPayloadReceived: (RemotePlaylistPayload) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    fun getDeviceLocalUrl(): String? {
        val ip = getLocalIpv4Address() ?: return null
        return "http://$ip:$port"
    }

    fun start() {
        if (acceptJob?.isActive == true) return
        acceptJob = scope.launch(Dispatchers.IO) {
            try {
                val socket = ServerSocket(port)
                serverSocket = socket
                while (!socket.isClosed) {
                    val client = socket.accept()
                    launch { handleClient(client) }
                }
            } catch (_: Exception) {
                // Sunucu kapatıldığında normal çıkış
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
    }

    private suspend fun handleClient(client: Socket) {
        withContext(Dispatchers.IO) {
            client.use { socket ->
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val requestLine = reader.readLine() ?: return@withContext
                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0) ?: "GET"
                val rawTarget = parts.getOrNull(1) ?: "/"

                var contentLength = 0
                while (true) {
                    val headerLine = reader.readLine() ?: break
                    if (headerLine.isEmpty()) break
                    if (headerLine.startsWith("Content-Length:", ignoreCase = true)) {
                        contentLength = headerLine.substringAfter(":").trim().toIntOrNull() ?: 0
                    }
                }

                val bodyBuilder = StringBuilder()
                if (contentLength > 0) {
                    val buffer = CharArray(contentLength)
                    var readTotal = 0
                    while (readTotal < contentLength) {
                        val r = reader.read(buffer, readTotal, contentLength - readTotal)
                        if (r <= 0) break
                        readTotal += r
                    }
                    bodyBuilder.append(buffer, 0, readTotal)
                }

                val pathOnly = rawTarget.substringBefore("?")
                val queryPart = if (rawTarget.contains("?")) rawTarget.substringAfter("?") else ""
                val combinedFormData = buildString {
                    if (queryPart.isNotEmpty()) append(queryPart)
                    if (bodyBuilder.isNotEmpty()) {
                        if (isNotEmpty()) append("&")
                        append(bodyBuilder.toString())
                    }
                }

                if (pathOnly == "/upload" && (method == "POST" || queryPart.isNotEmpty())) {
                    val params = parseFormUrlEncoded(combinedFormData)
                    val mode = params["mode"].orEmpty()
                    val server = params["server"].orEmpty().trim()
                    val user = params["username"].orEmpty().trim()
                    val pass = params["password"].orEmpty().trim()
                    val m3u = params["m3uUrl"].orEmpty().trim()

                    val payload = if (mode == "m3u" || (server.isEmpty() && m3u.isNotEmpty())) {
                        RemotePlaylistPayload(type = "m3u", m3uUrl = m3u)
                    } else {
                        RemotePlaylistPayload(
                            type = "xtream",
                            server = server,
                            username = user,
                            password = pass
                        )
                    }

                    withContext(Dispatchers.Main) {
                        onPayloadReceived(payload)
                    }

                    sendHtmlResponse(
                        socket,
                        """
                        <!DOCTYPE html>
                        <html lang="tr">
                        <head>
                          <meta charset="UTF-8" />
                          <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                          <title>Fast IPTV - Gönderildi</title>
                          <style>
                            body { font-family: sans-serif; background: #121212; color: #fff; text-align: center; padding: 40px 20px; }
                            .box { max-width: 420px; margin: auto; background: #1e1e1e; padding: 28px; border-radius: 12px; border: 1px solid #ffd600; }
                            h2 { color: #ffd600; margin-top: 0; }
                            a { display: inline-block; margin-top: 18px; padding: 12px 20px; background: #ffd600; color: #000; text-decoration: none; font-weight: bold; border-radius: 8px; }
                          </style>
                        </head>
                        <body>
                          <div class="box">
                            <h2>Liste Gönderildi</h2>
                            <p>Ağdaki Fast IPTV uygulamasına aktarıldı ve kanallar yükleniyor.</p>
                            <a href="/">Yeni Liste Gönder</a>
                          </div>
                        </body>
                        </html>
                        """.trimIndent()
                    )
                } else {
                    sendHtmlResponse(socket, buildUploadPageHtml())
                }
            }
        }
    }

    private fun parseFormUrlEncoded(data: String): Map<String, String> {
        if (data.isBlank()) return emptyMap()
        return data.split("&").mapNotNull { pair ->
            val idx = pair.indexOf("=")
            if (idx <= 0) return@mapNotNull null
            val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
            val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            k to v
        }.toMap()
    }

    private fun sendHtmlResponse(socket: Socket, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val writer = OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8)
        writer.write("HTTP/1.1 200 OK\r\n")
        writer.write("Content-Type: text/html; charset=UTF-8\r\n")
        writer.write("Content-Length: ${bytes.size}\r\n")
        writer.write("Connection: close\r\n\r\n")
        writer.write(html)
        writer.flush()
    }

    private fun buildUploadPageHtml(): String {
        return """
        <!DOCTYPE html>
        <html lang="tr">
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0" />
          <title>Fast IPTV - Liste Yükle</title>
          <style>
            body { font-family: sans-serif; background: #121212; color: #ffffff; margin: 0; padding: 20px; }
            .card { max-width: 460px; margin: auto; background: #1e1e1e; padding: 20px; border-radius: 12px; }
            h2 { color: #ffd600; margin-top: 0; font-size: 20px; }
            .tabs { display: flex; gap: 10px; margin-bottom: 16px; }
            .tab { flex: 1; padding: 12px; border: none; border-radius: 8px; font-weight: bold; cursor: pointer; background: #2c2c2c; color: #fff; }
            .tab.active { background: #ffd600; color: #000; }
            label { display: block; margin-top: 10px; margin-bottom: 4px; font-size: 13px; color: #ccc; }
            input { width: 100%; box-sizing: border-box; padding: 12px; border-radius: 8px; border: 1px solid #3a3a3a; background: #2a2a2a; color: #fff; font-size: 15px; }
            .submit-btn { width: 100%; margin-top: 20px; padding: 14px; border: none; border-radius: 8px; background: #ffd600; color: #000; font-weight: bold; font-size: 16px; cursor: pointer; }
            .hidden { display: none; }
          </style>
        </head>
        <body>
          <div class="card">
            <h2>Fast IPTV — Liste Gönder</h2>
            <div class="tabs">
              <button type="button" id="tabXtream" class="tab active" onclick="switchMode('xtream')">XTREAM</button>
              <button type="button" id="tabM3u" class="tab" onclick="switchMode('m3u')">M3U / M3U8</button>
            </div>
            <form action="/upload" method="POST">
              <input type="hidden" id="modeInput" name="mode" value="xtream" />

              <div id="xtreamFields">
                <label>Sunucu URL</label>
                <input type="text" name="server" placeholder="http://ornek.com:8080" />

                <label>Kullanıcı Adı</label>
                <input type="text" name="username" placeholder="Kullanıcı adı" />

                <label>Şifre</label>
                <input type="text" name="password" placeholder="Şifre" />
              </div>

              <div id="m3uFields" class="hidden">
                <label>M3U / M3U8 Bağlantısı</label>
                <input type="text" name="m3uUrl" placeholder="http://ornek.com/liste.m3u8" />
              </div>

              <button type="submit" class="submit-btn">UYGULAMAYA YÜKLE</button>
            </form>
          </div>
          <script>
            function switchMode(mode) {
              document.getElementById('modeInput').value = mode;
              var isXtream = mode === 'xtream';
              document.getElementById('xtreamFields').classList.toggle('hidden', !isXtream);
              document.getElementById('m3uFields').classList.toggle('hidden', isXtream);
              document.getElementById('tabXtream').classList.toggle('active', isXtream);
              document.getElementById('tabM3u').classList.toggle('active', !isXtream);
            }
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    private fun getLocalIpv4Address(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = intf.inetAddresses
                for (addr in addrs) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val host = addr.hostAddress
                        if (!host.isNullOrBlank() && !host.startsWith("127.")) {
                            return host
                        }
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }
}
