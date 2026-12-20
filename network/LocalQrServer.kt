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
    private val port: Int = 8765,
    private val onPayloadReceived: (String) -> Unit
) {
    private val executor = Executors.newCachedThreadPool()
    @Volatile private var running = false
    private var serverSocket: ServerSocket? = null

    fun getLocalIp(): String? = NetworkInterface.getNetworkInterfaces()
        ?.toList()
        ?.flatMap { it.inetAddresses.toList() }
        ?.firstOrNull { !it.isLoopbackAddress && it is Inet4Address }
        ?.hostAddress

    fun start() {
        if (running) return
        running = true
        executor.execute {
            serverSocket = ServerSocket(port).also { sock ->
                while (running) {
                    val client = sock.accept()
                    executor.execute { handleClient(client) }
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
            if (requestLine.startsWith("POST") && body.isNotBlank()) {
                onPayloadReceived(body)
            }
            val writer = OutputStreamWriter(s.getOutputStream())
            writer.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nOK")
            writer.flush()
        }
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
    }
}
