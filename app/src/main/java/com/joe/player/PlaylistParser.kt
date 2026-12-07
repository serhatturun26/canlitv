package com.joe.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

data class ChannelItem(
    val name: String,
    val url: String,
    val group: String = "Genel"
)

object PlaylistParser {

    fun buildXtreamM3uUrl(
        host: String,
        username: String,
        password: String,
        outputFormat: String = "m3u8"
    ): String {
        val cleanHost = host.trim().removeSuffix("/")
        val base = if (cleanHost.startsWith("http://") || cleanHost.startsWith("https://")) {
            cleanHost
        } else {
            "http://$cleanHost"
        }
        return "$base/get.php?username=${username.trim()}&password=${password.trim()}&type=m3u_plus&output=$outputFormat"
    }

    suspend fun loadChannelsFromInput(input: String): List<ChannelItem> = withContext(Dispatchers.IO) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            throw IllegalArgumentException("Bağlantı veya Xtream bilgisi boş")
        }

        if (trimmed.endsWith(".m3u8", ignoreCase = true) || trimmed.contains("/live/")) {
            return@withContext listOf(
                ChannelItem(name = "Canlı Yayın", url = trimmed, group = "Tekil Yayın")
            )
        }

        val body = fetchText(trimmed)
        parseM3uContent(body)
    }

    private fun fetchText(urlString: String): String {
        return try {
            val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 45_000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Connection", "close")
            }

            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Sunucu yanıtı: HTTP $code")
            }

            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: SocketTimeoutException) {
            throw IllegalStateException("Sunucu zaman aşımına uğradı (timeout)")
        }
    }

    fun parseM3uContent(content: String): List<ChannelItem> {
        val lines = content.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val result = mutableListOf<ChannelItem>()
        var pendingTitle = "Kanal"
        var pendingGroup = "Genel"

        val groupRegex = Regex("""group-title=["']([^"']*)["']""", RegexOption.IGNORE_CASE)

        for (line in lines) {
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val match = groupRegex.find(line)
                pendingGroup = match?.groupValues?.get(1)?.trim()?.ifBlank { "Genel" } ?: "Genel"

                val commaIdx = line.lastIndexOf(',')
                if (commaIdx != -1 && commaIdx + 1 < line.length) {
                    pendingTitle = line.substring(commaIdx + 1).trim()
                }
            } else if (!line.startsWith("#")) {
                result.add(
                    ChannelItem(
                        name = pendingTitle,
                        url = line,
                        group = pendingGroup
                    )
                )
                pendingTitle = "Kanal"
                pendingGroup = "Genel"
            }
        }
        return result
    }
}
