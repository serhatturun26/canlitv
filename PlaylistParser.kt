package com.joe.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class ChannelItem(
    val name: String,
    val url: String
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
        if (trimmed.isEmpty()) return@withContext emptyList()

        // Tekil yayın linkiyse doğrudan oynatılabilir liste döndür
        if (trimmed.endsWith(".m3u8", ignoreCase = true) || trimmed.contains("/live/")) {
            return@withContext listOf(ChannelItem(name = "Direct Stream", url = trimmed))
        }

        // M3U / Xtream playlist URL'si ise içeriği indirip parse et
        val body = fetchText(trimmed)
        parseM3uContent(body)
    }

    private fun fetchText(urlString: String): String {
        val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "JOE-Player/1.0")
        }
        return connection.inputStream.bufferedReader().use { it.readText() }
    }

    fun parseM3uContent(content: String): List<ChannelItem> {
        val lines = content.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val result = mutableListOf<ChannelItem>()
        var pendingTitle = "Channel"

        for (line in lines) {
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val commaIdx = line.lastIndexOf(',')
                if (commaIdx != -1 && commaIdx + 1 < line.length) {
                    pendingTitle = line.substring(commaIdx + 1).trim()
                }
            } else if (!line.startsWith("#")) {
                result.add(ChannelItem(name = pendingTitle, url = line))
                pendingTitle = "Channel"
            }
        }
        return result
    }
}
