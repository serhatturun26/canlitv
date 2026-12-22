package com.example.tvxtream.network

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import com.example.tvxtream.data.XtreamProfile

data class UploadedPlaylistPayload(
    val title: String,
    val host: String,
    val username: String = "",
    val password: String = ""
)

object QrGenerator {
    fun createBitmap(content: String, sizePx: Int = 512): Bitmap {
        val hints = mapOf(
            EncodeHintType.MARGIN to 1,
            EncodeHintType.CHARACTER_SET to "UTF-8"
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bmp.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
        return bmp
    }
}

object LocalNetworkInfo {
    fun getLocalIpv4(): String? {
        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList()
                ?.filter { it.isUp && !it.isLoopback }
                ?.flatMap { it.inetAddresses.toList() }
                ?.firstOrNull { addr -> addr is Inet4Address && !addr.isSiteLocalAddress.not() }
                ?.hostAddress
        }.getOrNull()
    }
}

class LocalPlaylistServer(
    private val port: Int = 8080,
    private val onPlaylistReceived: (XtreamProfile) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var workerThread: Thread? = null

    fun start(): String? {
        if (running.get()) {
            val ip = LocalNetworkInfo.getLocalIpv4() ?: return null
            return "http://$ip:$port"
        }
        val ip = LocalNetworkInfo.getLocalIpv4() ?: return null
        val socket = runCatching { ServerSocket(port) }.getOrNull() ?: return null
        serverSocket = socket
        running.set(true)

        workerThread = Thread {
            while (running.get()) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                Thread { handleClient(client) }.start()
            }
        }.apply {
            isDaemon = true
            start()
        }
        return "http://$ip:$port"
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        workerThread = null
    }

    private fun handleClient(client: Socket) {
        client.use { sock ->
            val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            val method = parts.getOrElse(0) { "GET" }
            val path = parts.getOrElse(1) { "/" }

            var contentLength = 0
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }

            val body = if (method.equals("POST", ignoreCase = true) && contentLength > 0) {
                val buf = CharArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val n = reader.read(buf, readTotal, contentLength - readTotal)
                    if (n <= 0) break
                    readTotal += n
                }
                String(buf, 0, readTotal)
            } else ""

            val out: OutputStream = sock.getOutputStream()
            if (method.equals("POST", ignoreCase = true) && path.startsWith("/upload")) {
                val params = parseFormBody(body)
                val mode = params["mode"].orEmpty()
                val title = params["title"]?.trim().orEmpty()
                val profile = if (mode == "xtream") {
                    val host = normalizeUrl(params["host"].orEmpty())
                    val user = params["username"].orEmpty().trim()
                    val pass = params["password"].orEmpty().trim()
                    if (host.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) {
                        XtreamProfile(
                            id = UUID.randomUUID().toString(),
                            title = title.ifBlank { user },
                            host = host,
                            username = user,
                            password = pass
                        )
                    } else null
                } else {
                    val m3uUrl = normalizeUrl(params["m3u_url"].orEmpty())
                    if (m3uUrl.isNotBlank()) {
                        XtreamProfile(
                            id = UUID.randomUUID().toString(),
                            title = title.ifBlank { "M3U Liste" },
                            host = m3uUrl,
                            username = "",
                            password = ""
                        )
                    } else null
                }

                if (profile != null) {
                    onPlaylistReceived(profile)
                    writeHttpResponse(out, 200, "text/html; charset=utf-8", successHtml(profile.title))
                } else {
                    writeHttpResponse(out, 400, "text/html; charset=utf-8", errorHtml("Eksik veya geçersiz bilgi gönderildi."))
                }
            } else {
                writeHttpResponse(out, 200, "text/html; charset=utf-8", formHtml())
            }
        }
    }

    private fun parseFormBody(body: String): Map<String, String> {
        if (body.isBlank()) return emptyMap()
        return body.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
            val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            k to v
        }.toMap()
    }

    private fun normalizeUrl(raw: String): String {
        val t = raw.trim().removeSuffix("/")
        if (t.isEmpty()) return ""
        return if (t.startsWith("http://") || t.startsWith("https://")) t else "http://$t"
    }

    private fun writeHttpResponse(out: OutputStream, code: Int, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val statusText = if (code == 200) "OK" else "Bad Request"
        val headers = buildString {
            append("HTTP/1.1 $code $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun formHtml(): String = """
        <!doctype html><html lang="tr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>TV Xtream Liste Yükle</title>
        <style>body{font-family:sans-serif;background:#181a1f;color:#fff;padding:20px;max-width:480px;margin:auto}
        input,select,button{width:100%;padding:12px;margin:8px 0;border-radius:8px;border:1px solid #3a404a;background:#252932;color:#fff;box-sizing:border-box}
        button{background:#2b5b9a;border:none;font-weight:700;cursor:pointer}</style></head>
        <body><h2>TV'ye Liste Gönder</h2>
        <form method="post" action="/upload">
          <label>Tip</label>
          <select name="mode" id="mode" onchange="toggle()">
            <option value="m3u">M3U / URL</option>
            <option value="xtream">Xtream Codes</option>
          </select>
          <input name="title" placeholder="Liste adı (opsiyonel)">
          <div id="m3uBox"><input name="m3u_url" placeholder="http://sunucu:port/get.php?..."></div>
          <div id="xtBox" style="display:none">
            <input name="host" placeholder="http://sunucu:port">
            <input name="username" placeholder="Kullanıcı adı">
            <input name="password" type="password" placeholder="Şifre">
          </div>
          <button type="submit">TV'ye Gönder</button>
        </form>
        <script>function toggle(){const x=document.getElementById('mode').value==='xtream';document.getElementById('m3uBox').style.display=x?'none':'block';document.getElementById('xtBox').style.display=x?'block':'none';}</script>
        </body></html>
    """.trimIndent()

    private fun successHtml(title: String): String = """
        <!doctype html><html lang="tr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"></head>
        <body style="font-family:sans-serif;background:#181a1f;color:#fff;padding:24px;text-align:center">
        <h2>Tamamlandı</h2><p><b>$title</b> televizyona gönderildi.</p></body></html>
    """.trimIndent()

    private fun errorHtml(msg: String): String = """
        <!doctype html><html lang="tr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"></head>
        <body style="font-family:sans-serif;background:#181a1f;color:#fff;padding:24px;text-align:center">
        <h2>Hata</h2><p>$msg</p></body></html>
    """.trimIndent()
}

suspend fun buildQrBitmapAsync(url: String): Bitmap = withContext(Dispatchers.Default) {
    QrGenerator.createBitmap(url, 512)
}
