package com.example.iptv.network

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

class LocalQrServer(
    private val port: Int = 8080,
    private val fallbackHost: String = "192.168.1.109",
    private val onPayloadReceived: (String) -> Unit
) {
    private val executor = Executors.newCachedThreadPool()
    @Volatile private var running = false
    private var serverSocket: ServerSocket? = null

    fun getLocalIp(): String = NetworkInterface.getNetworkInterfaces()
        ?.toList()
        ?.flatMap { it.inetAddresses.toList() }
        ?.firstOrNull { !it.isLoopbackAddress && it is Inet4Address }
        ?.hostAddress
        ?: fallbackHost

    fun getQrUrl(): String = "http://${getLocalIp()}:$port"

    fun start() {
        if (running) return
        running = true
        executor.execute {
            runCatching {
                serverSocket = ServerSocket(port).also { sock ->
                    while (running) {
                        val client = sock.accept()
                        executor.execute { handleClient(client) }
                    }
                }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            var contentLength = 0
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }
            val bodyChars = CharArray(contentLength)
            var readTotal = 0
            while (readTotal < contentLength) {
                val n = reader.read(bodyChars, readTotal, contentLength - readTotal)
                if (n <= 0) break
                readTotal += n
            }
            val body = String(bodyChars, 0, readTotal)

            val responseBody: String
            if (requestLine.startsWith("GET")) {
                responseBody = buildModernWebPage()
            } else if (requestLine.startsWith("POST") && body.isNotBlank()) {
                val decoded = parseFormPayload(body)
                if (decoded.isNotBlank()) {
                    onPayloadReceived(decoded)
                    responseBody = buildResultPage(true, "Liste cihaza başarıyla gönderildi!")
                } else {
                    responseBody = buildResultPage(false, "Boş veri gönderildi. Lütfen bilgileri kontrol edin.")
                }
            } else {
                responseBody = "READY"
            }

            val bytes = responseBody.toByteArray(Charsets.UTF_8)
            val writer = OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8)
            writer.write(
                "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: text/html; charset=utf-8\r\n" +
                    "Content-Length: ${bytes.size}\r\n" +
                    "Connection: close\r\n\r\n$responseBody"
            )
            writer.flush()
        }
    }

    private fun parseFormPayload(body: String): String {
        val params = body.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx == -1) return@mapNotNull null
            val key = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
            val value = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            key to value
        }.toMap()

        val mode = params["mode"].orEmpty()
        return if (mode == "xtream") {
            val host = params["host"].orEmpty().trim()
            val user = params["user"].orEmpty().trim()
            val pass = params["pass"].orEmpty().trim()
            if (host.isNotEmpty() && user.isNotEmpty() && pass.isNotEmpty()) {
                "xtream|$host|$user|$pass"
            } else ""
        } else {
            params["payload"].orEmpty().trim()
        }
    }

    private fun buildModernWebPage(): String {
        val url = getQrUrl()
        return """
            <!DOCTYPE html>
            <html lang="tr">
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width,initial-scale=1.0">
              <title>IPTV Gönder</title>
              <style>
                * { box-sizing: border-box; }
                body {
                  margin: 0;
                  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                  background: radial-gradient(circle at top, #172554 0%, #090d16 55%);
                  color: #f1f5f9;
                  min-height: 100vh;
                  display: flex;
                  align-items: center;
                  justify-content: center;
                  padding: 16px;
                }
                .card {
                  width: 100%;
                  max-width: 440px;
                  background: rgba(19, 26, 45, 0.92);
                  border: 1px solid rgba(148, 163, 184, 0.18);
                  border-radius: 20px;
                  padding: 20px;
                  box-shadow: 0 20px 50px rgba(0, 0, 0, 0.45);
                }
                .header { margin-bottom: 16px; }
                .title { font-size: 20px; font-weight: 700; margin: 0 0 4px 0; }
                .sub { font-size: 12px; color: #94a3b8; margin: 0; }
                .tabs {
                  display: grid;
                  grid-template-columns: 1fr 1fr;
                  gap: 8px;
                  background: #0b1020;
                  padding: 5px;
                  border-radius: 12px;
                  margin-bottom: 16px;
                }
                .tab {
                  border: none;
                  padding: 10px;
                  border-radius: 9px;
                  font-weight: 600;
                  font-size: 14px;
                  cursor: pointer;
                  background: transparent;
                  color: #94a3b8;
                  transition: 0.2s;
                }
                .tab.active {
                  background: #2563eb;
                  color: #fff;
                }
                label {
                  display: block;
                  font-size: 12px;
                  color: #cbd5e1;
                  margin-bottom: 6px;
                  font-weight: 600;
                }
                input[type="text"], input[type="password"], textarea {
                  width: 100%;
                  padding: 12px;
                  border-radius: 12px;
                  border: 1px solid #334155;
                  background: #0b1020;
                  color: #f8fafc;
                  font-size: 14px;
                  margin-bottom: 12px;
                  outline: none;
                }
                input:focus, textarea:focus {
                  border-color: #3b82f6;
                }
                .file-box {
                  border: 1px dashed #475569;
                  border-radius: 12px;
                  padding: 12px;
                  text-align: center;
                  margin-bottom: 12px;
                  background: #0b1020;
                }
                .file-box input[type="file"] {
                  width: 100%;
                  color: #cbd5e1;
                  font-size: 13px;
                }
                .btn {
                  width: 100%;
                  padding: 13px;
                  border: none;
                  border-radius: 12px;
                  background: linear-gradient(135deg, #2563eb, #3b82f6);
                  color: #fff;
                  font-size: 15px;
                  font-weight: 700;
                  cursor: pointer;
                }
                .hidden { display: none; }
              </style>
            </head>
            <body>
              <div class="card">
                <div class="header">
                  <h1 class="title">IPTV Gönder</h1>
                  <p class="sub">Bağlı adres: $url</p>
                </div>

                <div class="tabs">
                  <button type="button" id="tabXtream" class="tab active" onclick="setMode('xtream')">Xtream</button>
                  <button type="button" id="tabM3u" class="tab" onclick="setMode('m3u8')">M3U8</button>
                </div>

                <form method="POST" action="/">
                  <input type="hidden" name="mode" id="modeInput" value="xtream">

                  <div id="xtreamBox">
                    <label>Sunucu (Host / URL)</label>
                    <input type="text" name="host" placeholder="http://sunucu:8080">
                    <label>Kullanıcı Adı</label>
                    <input type="text" name="user" placeholder="kullanıcı adı">
                    <label>Şifre</label>
                    <input type="password" name="pass" placeholder="şifre">
                  </div>

                  <div id="m3uBox" class="hidden">
                    <div class="file-box">
                      <label for="m3uFile">Telefondan .m3u / .m3u8 Dosyası Seç</label>
                      <input type="file" id="m3uFile" accept=".m3u,.m3u8,text/plain">
                    </div>
                    <label>Veya M3U8 İçeriğini Yapıştır</label>
                    <textarea id="m3uText" name="payload" rows="7" placeholder="#EXTM3U&#10;#EXTINF:-1,Kanal Adı&#10;http://..."></textarea>
                  </div>

                  <button type="submit" class="btn">Cihaza Gönder</button>
                </form>
              </div>

              <script>
                function setMode(mode) {
                  document.getElementById('modeInput').value = mode;
                  const isX = mode === 'xtream';
                  document.getElementById('xtreamBox').classList.toggle('hidden', !isX);
                  document.getElementById('m3uBox').classList.toggle('hidden', isX);
                  document.getElementById('tabXtream').classList.toggle('active', isX);
                  document.getElementById('tabM3u').classList.toggle('active', !isX);
                }

                document.getElementById('m3uFile').addEventListener('change', function(e) {
                  const file = e.target.files[0];
                  if (!file) return;
                  const reader = new FileReader();
                  reader.onload = function(evt) {
                    document.getElementById('m3uText').value = evt.target.result || '';
                  };
                  reader.readAsText(file, 'UTF-8');
                });
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun buildResultPage(success: Boolean, message: String): String {
        val color = if (success) "#22c55e" else "#ef4444"
        return """
            <!DOCTYPE html>
            <html lang="tr">
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width,initial-scale=1.0">
              <title>Sonuç</title>
              <style>
                body {
                  margin: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
                  background: #090d16; color: #f1f5f9; min-height: 100vh;
                  display: flex; align-items: center; justify-content: center; padding: 16px;
                }
                .card {
                  max-width: 400px; width: 100%; background: #131a2d; border-radius: 18px;
                  padding: 24px; text-align: center; border: 1px solid #334155;
                }
                .msg { font-size: 16px; font-weight: 600; color: $color; margin-bottom: 18px; }
                a {
                  display: inline-block; padding: 10px 18px; border-radius: 10px;
                  background: #2563eb; color: #fff; text-decoration: none; font-weight: 600;
                }
              </style>
            </head>
            <body>
              <div class="card">
                <div class="msg">$message</div>
                <a href="/">Geri Dön</a>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
    }
}
