package com.serhat.iptv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

data class Channel(
    val num: Int,
    val name: String,
    val streamUrl: String
)

data class SeriesItem(
    val seriesId: Int,
    val name: String
)

data class RemotePlaylistPayload(
    val type: String, // "xtream" veya "m3u"
    val server: String = "",
    val username: String = "",
    val password: String = "",
    val m3uUrl: String = ""
)

object XtreamApi {

    private fun readUrlText(apiUrl: String): String {
        val connection = URL(apiUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 10000
        connection.readTimeout = 20000
        connection.setRequestProperty("User-Agent", "FastIPTV/1.0")
        return connection.inputStream.bufferedReader().use { it.readText() }
    }

    fun parseQrContent(raw: String): RemotePlaylistPayload? {
        val text = raw.trim()
        if (text.isEmpty()) return null

        if (text.startsWith("{") && text.endsWith("}")) {
            return try {
                val obj = JSONObject(text)
                val server = obj.optString("server").trim()
                val user = obj.optString("username").trim()
                val pass = obj.optString("password").trim()
                val m3u = obj.optString("m3u").ifBlank { obj.optString("url") }.trim()
                if (m3u.isNotEmpty()) {
                    RemotePlaylistPayload(type = "m3u", m3uUrl = m3u)
                } else if (server.isNotEmpty() && user.isNotEmpty() && pass.isNotEmpty()) {
                    RemotePlaylistPayload(type = "xtream", server = server, username = user, password = pass)
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }

        if (text.startsWith("xtream://", ignoreCase = true)) {
            val parts = text.removePrefix("xtream://").split("|")
            if (parts.size >= 3) {
                return RemotePlaylistPayload(
                    type = "xtream",
                    server = parts[0].trim(),
                    username = parts[1].trim(),
                    password = parts[2].trim()
                )
            }
        }

        if (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) {
            return RemotePlaylistPayload(type = "m3u", m3uUrl = text)
        }

        return null
    }

    suspend fun fetchLiveStreams(server: String, user: String, pass: String): List<Channel> =
        withContext(Dispatchers.IO) {
            val cleanServer = server.trim().removeSuffix("/")
            val apiUrl = "$cleanServer/player_api.php?username=$user&password=$pass&action=get_live_streams"
            val jsonArray = JSONArray(readUrlText(apiUrl))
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

    suspend fun fetchVodStreams(server: String, user: String, pass: String): List<Channel> =
        withContext(Dispatchers.IO) {
            val cleanServer = server.trim().removeSuffix("/")
            val apiUrl = "$cleanServer/player_api.php?username=$user&password=$pass&action=get_vod_streams"
            val jsonArray = JSONArray(readUrlText(apiUrl))
            val list = ArrayList<Channel>(jsonArray.length())

            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val streamId = obj.optInt("stream_id")
                val name = obj.optString("name", "Film ${i + 1}")
                val ext = obj.optString("container_extension", "mp4").ifBlank { "mp4" }
                val streamUrl = "$cleanServer/movie/$user/$pass/$streamId.$ext"
                list.add(Channel(i + 1, name, streamUrl))
            }
            list
        }

    suspend fun fetchSeriesList(server: String, user: String, pass: String): List<SeriesItem> =
        withContext(Dispatchers.IO) {
            val cleanServer = server.trim().removeSuffix("/")
            val apiUrl = "$cleanServer/player_api.php?username=$user&password=$pass&action=get_series"
            val jsonArray = JSONArray(readUrlText(apiUrl))
            val list = ArrayList<SeriesItem>(jsonArray.length())

            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val seriesId = obj.optInt("series_id")
                val name = obj.optString("name", "Dizi ${i + 1}")
                list.add(SeriesItem(seriesId, name))
            }
            list
        }

    suspend fun fetchSeriesEpisodes(
        server: String,
        user: String,
        pass: String,
        seriesId: Int
    ): List<Channel> = withContext(Dispatchers.IO) {
        val cleanServer = server.trim().removeSuffix("/")
        val apiUrl = "$cleanServer/player_api.php?username=$user&password=$pass&action=get_series_info&series_id=$seriesId"
        val root = JSONObject(readUrlText(apiUrl))
        val episodesObj = root.optJSONObject("episodes") ?: return@withContext emptyList()

        val list = ArrayList<Channel>()
        val seasonKeys = episodesObj.keys().asSequence().toList().sorted()
        var counter = 1

        for (season in seasonKeys) {
            val epArray = episodesObj.optJSONArray(season) ?: continue
            for (i in 0 until epArray.length()) {
                val ep = epArray.getJSONObject(i)
                val id = ep.optString("id")
                if (id.isBlank()) continue
                val ext = ep.optString("container_extension", "mp4").ifBlank { "mp4" }
                val epTitle = ep.optString("title", "Bölüm ${i + 1}")
                val label = "S${season.padStart(2, '0')}E${(i + 1).toString().padStart(2, '0')} - $epTitle"
                val streamUrl = "$cleanServer/series/$user/$pass/$id.$ext"
                list.add(Channel(counter, label, streamUrl))
                counter++
            }
        }
        list
    }

    suspend fun fetchM3uPlaylist(m3uUrl: String): List<Channel> =
        withContext(Dispatchers.IO) {
            val lines = readUrlText(m3uUrl.trim()).lines()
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

    fun decodeFormUrlEncoded(data: String): Map<String, String> {
        if (data.isBlank()) return emptyMap()
        return data.split("&").mapNotNull { pair ->
            val idx = pair.indexOf("=")
            if (idx <= 0) return@mapNotNull null
            val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
            val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            k to v
        }.toMap()
    }
}
