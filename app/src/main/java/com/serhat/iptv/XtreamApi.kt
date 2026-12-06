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
    val streamUrl: String,
    val iconUrl: String = "",
    val plot: String = "",
    val metaInfo: String = "",
    val categoryId: String = ""
)

data class SeriesItem(
    val seriesId: Int,
    val name: String,
    val coverUrl: String = "",
    val plot: String = "",
    val metaInfo: String = "",
    val categoryId: String = ""
)

data class MediaCategory(
    val categoryId: String,
    val categoryName: String
)

object XtreamApi {

    private fun readUrlText(apiUrl: String): String {
        val connection = URL(apiUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 15000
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
                val icon = obj.optString("stream_icon", "")
                val catId = obj.optString("category_id", "")
                val streamUrl = "$cleanServer/live/$user/$pass/$streamId.ts"
                list.add(Channel(i + 1, name, streamUrl, iconUrl = icon, categoryId = catId))
            }
            list
        }

    suspend fun fetchVodCategories(server: String, user: String, pass: String): List<MediaCategory> =
        withContext(Dispatchers.IO) {
            try {
                val cleanServer = server.trim().removeSuffix("/")
                val apiUrl = "$cleanServer/player_api.php?username=$user&password=$pass&action=get_vod_categories"
                val jsonArray = JSONArray(readUrlText(apiUrl))
                val list = ArrayList<MediaCategory>(jsonArray.length())
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    val id = obj.optString("category_id", "")
                    val name = obj.optString("category_name", "Kategori ${i + 1}")
                    if (id.isNotBlank()) {
                        list.add(MediaCategory(id, name))
                    }
                }
                list
            } catch (_: Exception) {
                emptyList()
            }
        }

    suspend fun fetchSeriesCategories(server: String, user: String, pass: String): List<MediaCategory> =
        withContext(Dispatchers.IO) {
            try {
                val cleanServer = server.trim().removeSuffix("/")
                val apiUrl = "$cleanServer/player_api.php?username=$user&password=$pass&action=get_series_categories"
                val jsonArray = JSONArray(readUrlText(apiUrl))
                val list = ArrayList<MediaCategory>(jsonArray.length())
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    val id = obj.optString("category_id", "")
                    val name = obj.optString("category_name", "Kategori ${i + 1}")
                    if (id.isNotBlank()) {
                        list.add(MediaCategory(id, name))
                    }
                }
                list
            } catch (_: Exception) {
                emptyList()
            }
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
                val icon = obj.optString("stream_icon", "")
                val catId = obj.optString("category_id", "")
                val plot = obj.optString("plot", "").ifBlank { obj.optString("description", "") }
                val rating = obj.optString("rating", "")
                val year = obj.optString("releasedate", "").ifBlank { obj.optString("year", "") }
                val meta = listOfNotNull(
                    year.takeIf { it.isNotBlank() }?.let { "Yıl: $it" },
                    rating.takeIf { it.isNotBlank() && it != "0" }?.let { "Puan: $it" }
                ).joinToString("  •  ")
                val streamUrl = "$cleanServer/movie/$user/$pass/$streamId.$ext"
                list.add(
                    Channel(
                        num = i + 1,
                        name = name,
                        streamUrl = streamUrl,
                        iconUrl = icon,
                        plot = plot,
                        metaInfo = meta,
                        categoryId = catId
                    )
                )
            }
            list
        }

    suspend fun fetchVodInfo(server: String, user: String, pass: String, vodId: String): Pair<String, String> =
        withContext(Dispatchers.IO) {
            try {
                val cleanServer = server.trim().removeSuffix("/")
                val apiUrl = "$cleanServer/player_api.php?username=$user&password=$pass&action=get_vod_info&vod_id=$vodId"
                val root = JSONObject(readUrlText(apiUrl))
                val info = root.optJSONObject("info") ?: return@withContext "" to ""
                val plot = info.optString("plot", "").ifBlank { info.optString("description", "") }
                val genre = info.optString("genre", "")
                val duration = info.optString("duration", "")
                val meta = listOfNotNull(
                    genre.takeIf { it.isNotBlank() },
                    duration.takeIf { it.isNotBlank() }
                ).joinToString("  •  ")
                plot to meta
            } catch (_: Exception) {
                "" to ""
            }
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
                val cover = obj.optString("cover", "")
                val catId = obj.optString("category_id", "")
                val plot = obj.optString("plot", "")
                val rating = obj.optString("rating", "")
                val genre = obj.optString("genre", "")
                val meta = listOfNotNull(
                    genre.takeIf { it.isNotBlank() },
                    rating.takeIf { it.isNotBlank() && it != "0" }?.let { "Puan: $it" }
                ).joinToString("  •  ")
                list.add(
                    SeriesItem(
                        seriesId = seriesId,
                        name = name,
                        coverUrl = cover,
                        plot = plot,
                        metaInfo = meta,
                        categoryId = catId
                    )
                )
            }
            list
        }

    suspend fun fetchSeriesDetailsAndEpisodes(
        server: String,
        user: String,
        pass: String,
        series: SeriesItem
    ): Pair<SeriesItem, List<Channel>> = withContext(Dispatchers.IO) {
        val cleanServer = server.trim().removeSuffix("/")
        val apiUrl = "$cleanServer/player_api.php?username=$user&password=$pass&action=get_series_info&series_id=${series.seriesId}"
        val root = JSONObject(readUrlText(apiUrl))

        val info = root.optJSONObject("info")
        val updatedPlot = info?.optString("plot", "")?.ifBlank { series.plot } ?: series.plot
        val updatedCover = info?.optString("cover", "")?.ifBlank { series.coverUrl } ?: series.coverUrl
        val updatedSeries = series.copy(plot = updatedPlot, coverUrl = updatedCover)

        val episodesObj = root.optJSONObject("episodes") ?: return@withContext updatedSeries to emptyList()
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
                val epInfo = ep.optJSONObject("info")
                val epPlot = epInfo?.optString("plot", "").orEmpty().ifBlank { updatedPlot }
                val epThumb = epInfo?.optString("movie_image", "").orEmpty().ifBlank { updatedCover }
                val label = "S${season.padStart(2, '0')}E${(i + 1).toString().padStart(2, '0')} - $epTitle"
                val streamUrl = "$cleanServer/series/$user/$pass/$id.$ext"
                list.add(
                    Channel(
                        num = counter,
                        name = label,
                        streamUrl = streamUrl,
                        iconUrl = epThumb,
                        plot = epPlot,
                        metaInfo = updatedSeries.metaInfo,
                        categoryId = series.categoryId
                    )
                )
                counter++
            }
        }
        updatedSeries to list
    }

    suspend fun fetchM3uPlaylist(m3uUrl: String): List<Channel> =
        withContext(Dispatchers.IO) {
            val lines = readUrlText(m3uUrl.trim()).lines()
            val list = ArrayList<Channel>()
            var pendingName: String? = null
            var pendingLogo: String = ""
            var counter = 1

            for (rawLine in lines) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue

                if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                    val logoMatch = Regex("""tvg-logo="([^"]*)"""").find(line)
                    pendingLogo = logoMatch?.groupValues?.getOrNull(1).orEmpty()

                    val commaIdx = line.lastIndexOf(',')
                    pendingName = if (commaIdx != -1 && commaIdx + 1 < line.length) {
                        line.substring(commaIdx + 1).trim()
                    } else {
                        "Kanal $counter"
                    }
                } else if (!line.startsWith("#")) {
                    val title = pendingName ?: "Kanal $counter"
                    list.add(Channel(counter, title, line, iconUrl = pendingLogo))
                    counter++
                    pendingName = null
                    pendingLogo = ""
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
