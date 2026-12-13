package com.example.simpleottplayer

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean

sealed class IncomingPlaylistPayload {
    data class M3uUrl(val url: String) : IncomingPlaylistPayload()
    data class M3uRaw(val content: String) : IncomingPlaylistPayload()
    data class Xtream(val host: String, val username: String, val password: String) : IncomingPlaylistPayload()
}

class LocalPlaylistServer(
    private val port: Int = 8787,
    private val token: String,
    private val onPayloadReceived: (IncomingPlaylistPayload) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null

    fun start(): String? {
        if (running.get()) return getDevicePairUrl()
        val ip = getLocalIpv4Address() ?: return null
        return try {
            val socket = ServerSocket(port)
            serverSocket = socket
            running.set(true)
            acceptThread = Thread {
                while (running.get()) {
                    try {
                        val client = socket.accept()
                        Thread { handleClient(client) }.apply {
                            isDaemon = true
                            start()
                        }
                    } catch (_: Throwable) {
                        if (!running.get()) break
                    }
                }
            }.apply {
                isDaemon = true
                start()
            }
            "http://$ip:$port/?token=$token"
        } catch (_: Throwable) {
            null
        }
    }

    fun stop() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Throwable) {
        }
        serverSocket = null
        acceptThread = null
    }

    fun getDevicePairUrl(): String? {
        val ip = getLocalIpv4Address() ?: return null
        return "http://$ip:$port/?token=$token"
    }

    private fun handleClient(client: Socket) {
        try {
            client.use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                val method = parts.getOrElse(0) { "GET" }
                val rawPath = parts.getOrElse(1) { "/" }

                var contentLength = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Content-Length:", ignoreCase = true)) {
                        contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                    }
                }

                val bodyChars = CharArray(contentLength.coerceAtMost(2_000_000))
                var readTotal = 0
                while (readTotal < bodyChars.size) {
                    val r = reader.read(bodyChars, readTotal, bodyChars.size - readTotal)
                    if (r <= 0) break
                    readTotal += r
                }
                val body = String(bodyChars, 0, readTotal)

                if (method == "POST" && rawPath.startsWith("/submit")) {
                    val params = parseFormUrlEncoded(body)
                    if (params["token"] != token) {
                        sendHttpResponse(sock, 403, "text/plain; charset=utf-8", "Gecersiz eslesme kodu")
                        return
                    }
                    val mode = params["mode"].orEmpty()
                    when (mode) {
                        "m3u_url" -> {
                            val url = params["m3u_url"].orEmpty().trim()
                            if (url.isNotEmpty()) {
                                onPayloadReceived(IncomingPlaylistPayload.M3uUrl(url))
                            }
                        }
                        "m3u_raw" -> {
                            val raw = params["m3u_raw"].orEmpty().trim()
                            if (raw.isNotEmpty()) {
                                onPayloadReceived(IncomingPlaylistPayload.M3uRaw(raw))
                            }
                        }
                        "xtream" -> {
                            val host = params["xtream_host"].orEmpty().trim()
                            val user = params["xtream_user"].orEmpty().trim()
                            val pass = params["xtream_pass"].orEmpty().trim()
                            if (host.isNotEmpty() && user.isNotEmpty()) {
                                onPayloadReceived(IncomingPlaylistPayload.Xtream(host, user, pass))
                            }
                        }
                    }
                    sendHttpResponse(
                        sock,
                        200,
                        "text/html; charset=utf-8",
                        "<html><body style='background:#0f0f0f;color:#fff;font-family:sans-serif;padding:24px;'>" +
                            "<h2>Liste Cihaza Gonderildi</h2><p>IPTV oynaticida yukleme baslatildi.</p>" +
                            "<a href='/?token=$token' style='color:#58a6ff;'>Yeni Liste Gonder</a></body></html>"
                    )
                    return
                }

                val html = buildUploaderHtml(token)
                sendHttpResponse(sock, 200, "text/html; charset=utf-8", html)
            }
        } catch (_: Throwable) {
        }
    }

    private fun parseFormUrlEncoded(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return raw.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                k to v
            }
        }.toMap()
    }

    private fun sendHttpResponse(socket: Socket, code: Int, contentType: String, body: String) {
        val statusText = if (code == 200) "OK" else "Forbidden"
        val writer = OutputStreamWriter(socket.getOutputStream(), "UTF-8")
        writer.write("HTTP/1.1 $code $statusText\r\n")
        writer.write("Content-Type: $contentType\r\n")
        writer.write("Connection: close\r\n\r\n")
        writer.write(body)
        writer.flush()
    }

    private fun buildUploaderHtml(pairToken: String): String = """
        <!doctype html>
        <html lang="tr">
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1">
          <title>Telefondan IPTV Liste Gonder</title>
          <style>
            body{background:#0f0f0f;color:#fff;font-family:sans-serif;padding:18px;max-width:520px;margin:auto}
            input,textarea,button{width:100%;box-sizing:border-box;margin-top:8px;padding:12px;border-radius:8px;border:1px solid #333;background:#1b1b1b;color:#fff}
            button{background:#e50914;border:none;font-weight:bold;cursor:pointer}
            .box{background:#161616;padding:14px;border-radius:10px;margin-bottom:14px}
          </style>
        </head>
        <body>
          <h3>Ayni Modemdeki Cihaza Liste Gonder</h3>
          <div class="box">
            <form method="POST" action="/submit">
              <input type="hidden" name="token" value="$pairToken">
              <input type="hidden" name="mode" value="m3u_url">
              <label>M3U / M3U8 Linki</label>
              <input type="text" name="m3u_url" placeholder="https://.../playlist.m3u8">
              <button type="submit">M3U8 Linkini Gonder</button>
            </form>
          </div>
          <div class="box">
            <form method="POST" action="/submit">
              <input type="hidden" name="token" value="$pairToken">
              <input type="hidden" name="mode" value="xtream">
              <label>Xtream Codes</label>
              <input type="text" name="xtream_host" placeholder="http://panel:8080">
              <input type="text" name="xtream_user" placeholder="Kullanici Adi">
              <input type="password" name="xtream_pass" placeholder="Sifre">
              <button type="submit">Xtream Bilgilerini Gonder</button>
            </form>
          </div>
          <div class="box">
            <form method="POST" action="/submit">
              <input type="hidden" name="token" value="$pairToken">
              <input type="hidden" name="mode" value="m3u_raw">
              <label>M3U Icerigi Yapistir</label>
              <textarea name="m3u_raw" rows="5" placeholder="#EXTM3U..."></textarea>
              <button type="submit">M3U Metnini Gonder</button>
            </form>
          </div>
        </body>
        </html>
    """.trimIndent()

    companion object {
        private fun isPrivateLanIpv4(ip: String): Boolean {
            if (ip.startsWith("192.168.") || ip.startsWith("10.")) return true
            if (ip.startsWith("172.")) {
                val second = ip.split(".").getOrNull(1)?.toIntOrNull() ?: return false
                return second in 16..31
            }
            return false
        }

        fun getLocalIpv4Address(): String? {
            return try {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                var fallbackLanIp: String? = null
                var anyNonLoopbackIp: String? = null
                for (intf in interfaces) {
                    if (!intf.isUp || intf.isLoopback) continue
                    val addrs = intf.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (!addr.isLoopbackAddress && addr is Inet4Address) {
                            val host = addr.hostAddress ?: continue
                            if (host.startsWith("127.")) continue
                            if (anyNonLoopbackIp == null) anyNonLoopbackIp = host
                            if (isPrivateLanIpv4(host)) {
                                if (intf.name.startsWith("wlan") || intf.name.startsWith("eth") || intf.name.startsWith("en")) {
                                    return host
                                }
                                if (fallbackLanIp == null) fallbackLanIp = host
                            }
                        }
                    }
                }
                fallbackLanIp ?: anyNonLoopbackIp
            } catch (_: Throwable) {
                null
            }
        }
    }
}
