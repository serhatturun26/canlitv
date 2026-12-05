package com.serhat.iptv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

data class Channel(
    val num: Int,
    val name: String,
    val streamUrl: String
)

data class ParsedQrConfig(
    val server: String? = null,
    val username: String? = null,
    val password: String? = null,
    val m3uUrl: String? = null
)

object XtreamApi {

    fun parseQrContent(raw: String): ParsedQrConfig {
        val text = raw.trim()

        // 1. JSON formatı: {"server":"...","username":"...","password":"...","m3u":"..."}
        if (text.startsWith("{") && text.endsWith("}")) {
            return try {
                val obj = org.json.JSONObject(text)
                val server = obj.optString("server").takeIf { it.isNotBlank() }
                val user = obj.optString("username").takeIf { it.isNotBlank() }
                val pass = obj.optString("password").takeIf { it.isNotBlank() }
                val m3u = obj.optString("m3u").ifBlank { obj.optString("url") }.takeIf { it.isNotBlank() }
                ParsedQrConfig(server, user, pass, m3u)
            } catch (_: Exception) {
                ParsedQrConfig()
            }
        }

        // 2. Özel Xtream formatı: xtream://http://sunucu:8080|kullanici|sifre
        if (text.startsWith("xtream://", ignoreCase = true)) {
            val body = text.removePrefix("xtream://")
            val parts = body.split("|")
            if (parts.size >= 3) {
                return ParsedQrConfig(
                    server = parts[0].trim(),
                    username = parts[1].trim(),
                    password = parts[2].trim()
                )
            }
        }

        // 3. URL içinde username & password varsa Xtream bilgisi olarak çıkar
        if (text.contains("username=", ignoreCase = true) && text.contains("password=", ignoreCase = true)) {
            return try {
                val uri = android.net.Uri.parse(text)
                val user = uri.getQueryParameter("username")
                val pass = uri.getQueryParameter("password")
                val portPart = if (uri.port != -1) ":${uri.port}" else ""
                val server = if (!uri.scheme.isNullOrBlank() && !uri.host.isNullOrBlank()) {
                    "${uri.scheme}://${uri.host}$portPart"
                } else {
                    null
                }
                if (!server.isNullOrBlank() && !user.isNullOrBlank() && !pass.isNullOrBlank()) {
                    ParsedQrConfig(server = server, username = user, password = pass, m3uUrl = text)
                } else {
                    ParsedQrConfig(m3uUrl = text)
                }
            } catch (_: Exception) {
                ParsedQrConfig(m3uUrl = text)
            }
        }

        // 4. Diğer tüm HTTP/HTTPS linkler M3U / M3U8 playlist kabul edilir
        if (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) {
            return ParsedQrConfig(m3uUrl = text)
        }

        return ParsedQrConfig()
    }

    suspend fun fetchLiveStreams(server: String, user: String, pass: String): List<Channel> =
        withContext(Dispatchers.IO) {
            val cleanServer = server.trim().removeSuffix("/")
            val apiUrl = "$cleanServer/player_api.php?username=$user&password=$pass&action=get_live_streams"
            val connection = URL(apiUrl).openConnection() as HttpURLConnection
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.setRequestProperty("User-Agent", "FastIPTV/1.0")

            val responseText = connection.inputStream.bufferedReader().use { it.readText() }
            val jsonArray = JSONArray(responseText)
            val list = ArrayList<Channel>(jsonArray.length())

            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val streamId = obj.optInt("stream_id")
                val name = obj.optString("name", "Kanal ${i + 1}")
                val streamUrl = "$cleanServer/live/$user/$pass/$streamId.ts"
                list.add(Channel(i + 1, name, streamUrl))
            }
            list
        }

    suspend fun fetchM3uPlaylist(m3uUrl: String): List<Channel> =
        withContext(Dispatchers.IO) {
            val connection = URL(m3uUrl.trim()).openConnection() as HttpURLConnection
            connection.connectTimeout = 10000
            connection.readTimeout = 20000
            connection.setRequestProperty("User-Agent", "FastIPTV/1.0")

            val lines = connection.inputStream.bufferedReader().use { it.readLines() }
            val list = ArrayList<Channel>()
            var pendingName: String? = null
            var counter = 1

            for (rawLine in lines) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue

                if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                    val commaIdx = line.lastIndexOf(',')
                    pendingName = if (commaIdx != -1 && commaIdx + 1 < line.length) {
                        line.substring(commaIdx + 1).trim()
                    } else {
                        "Kanal $counter"
                    }
                } else if (!line.startsWith("#")) {
                    val title = pendingName ?: "Kanal $counter"
                    list.add(Channel(counter, title, line))
                    counter++
                    pendingName = null
                }
            }
            list
        }
}
