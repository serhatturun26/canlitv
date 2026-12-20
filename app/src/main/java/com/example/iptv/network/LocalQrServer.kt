package com.example.iptv.network

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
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
            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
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
                responseBody = """
                    <html><head><meta name="viewport" content="width=device-width,initial-scale=1"></head>
                    <body style="font-family:sans-serif;padding:16px">
                    <h3>IPTV Gönder (${getQrUrl()})</h3>
                    <form method="POST" action="/">
                    <textarea name="payload" rows="10" style="width:100%" placeholder="M3U8 içeriği veya xtream|host|user|pass"></textarea><br><br>
                    <button type="submit">Cihaza Gönder</button>
                    </form></body></html>
                """.trimIndent()
            } else if (requestLine.startsWith("POST") && body.isNotBlank()) {
                val payload = body.removePrefix("payload=")
                onPayloadReceived(java.net.URLDecoder.decode(payload, "UTF-8"))
                responseBody = "OK - Alındı"
            } else {
                responseBody = "READY"
            }

            val bytes = responseBody.toByteArray(Charsets.UTF_8)
            val writer = OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8)
            writer.write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n$responseBody")
            writer.flush()
        }
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
    }
}
