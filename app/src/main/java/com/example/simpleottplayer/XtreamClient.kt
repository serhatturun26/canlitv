package com.example.simpleottplayer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class XtreamConfig(
    val hostUrl: String,
    val username: String,
    val password: String
) {
    val cleanBaseUrl: String
        get() = hostUrl.trim().removeSuffix("/")

    fun buildLiveStreamsUrl(): String =
        "$cleanBaseUrl/player_api.php?username=$username&password=$password&action=get_live_streams"

    fun buildVodStreamsUrl(): String =
        "$cleanBaseUrl/player_api.php?username=$username&password=$password&action=get_vod_streams"

    fun buildSeriesUrl(): String =
        "$cleanBaseUrl/player_api.php?username=$username&password=$password&action=get_series"

    fun buildSeriesInfoUrl(seriesId: Int): String =
        "$cleanBaseUrl/player_api.php?username=$username&password=$password&action=get_series_info&series_id=$seriesId"

    fun buildLiveStreamUrl(streamId: Int, extension: String = "ts"): String =
        "$cleanBaseUrl/live/$username/$password/$streamId.$extension"

    fun buildVodStreamUrl(streamId: Int, containerExtension: String = "mp4"): String =
        "$cleanBaseUrl/movie/$username/$password/$streamId.$containerExtension"

    fun buildSeriesStreamUrl(streamId: Int, containerExtension: String = "mp4"): String =
        "$cleanBaseUrl/series/$username/$password/$streamId.$containerExtension"
}

object XtreamClient {

    private fun extractPosterUrl(obj: JSONObject, vararg keys: String): String? {
        for (key in keys) {
            val raw = obj.optString(key, "").trim()
            if (raw.isNotEmpty() && !raw.equals("null", ignoreCase = true)) {
                return raw
            }
        }
        return null
    }

    suspend fun fetchLiveChannels(config: XtreamConfig): Result<List<ChannelItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val jsonText = httpGet(config.buildLiveStreamsUrl())
                val array = JSONArray(jsonText)
                val list = mutableListOf<ChannelItem>()

                for (i in 0 until array.length()) {
                    val obj: JSONObject = array.optJSONObject(i) ?: continue
                    val streamId = obj.optInt("stream_id", -1)
                    if (streamId <= 0) continue

                    val name = obj.optString("name", "İsimsiz Kanal").ifBlank { "İsimsiz Kanal" }
                    val categoryId = obj.optString("category_id", "Live TV").ifBlank { "Live TV" }
                    val posterUrl = extractPosterUrl(obj, "stream_icon", "streamIcon", "icon")

                    list.add(
                        ChannelItem(
                            name = name,
                            streamUrl = config.buildLiveStreamUrl(streamId, "ts"),
                            group = "Xtream #$categoryId",
                            posterUrl = posterUrl
                        )
                    )
                }
                list
            }
        }

    suspend fun fetchVodItems(config: XtreamConfig): Result<List<ChannelItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val jsonText = httpGet(config.buildVodStreamsUrl())
                val array = JSONArray(jsonText)
                val list = mutableListOf<ChannelItem>()

                for (i in 0 until array.length()) {
                    val obj: JSONObject = array.optJSONObject(i) ?: continue
                    val streamId = obj.optInt("stream_id", -1)
                    if (streamId <= 0) continue

                    val name = obj.optString("name", "İsimsiz Film").ifBlank { "İsimsiz Film" }
                    val ext = obj.optString("container_extension", "mp4").ifBlank { "mp4" }
                    val rating = obj.optString("rating", "").trim()
                    val groupLabel = if (rating.isNotEmpty()) "VOD (IMDb: $rating)" else "VOD"
                    val posterUrl = extractPosterUrl(obj, "stream_icon", "movie_image", "cover")

                    list.add(
                        ChannelItem(
                            name = name,
                            streamUrl = config.buildVodStreamUrl(streamId, ext),
                            group = groupLabel,
                            posterUrl = posterUrl
                        )
                    )
                }
                list
            }
        }

    suspend fun fetchSeriesItems(config: XtreamConfig): Result<List<ChannelItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val jsonText = httpGet(config.buildSeriesUrl())
                val array = JSONArray(jsonText)
                val list = mutableListOf<ChannelItem>()

                for (i in 0 until array.length()) {
                    val obj: JSONObject = array.optJSONObject(i) ?: continue
                    val seriesId = obj.optInt("series_id", -1)
                    if (seriesId <= 0) continue

                    val name = obj.optString("name", "İsimsiz Dizi").ifBlank { "İsimsiz Dizi" }
                    val rating = obj.optString("rating", "").trim()
                    val groupLabel = if (rating.isNotEmpty()) "Dizi (IMDb: $rating)" else "Dizi"
                    val posterUrl = extractPosterUrl(obj, "cover", "stream_icon", "backdrop_path")

                    list.add(
                        ChannelItem(
                            name = name,
                            streamUrl = config.buildSeriesInfoUrl(seriesId),
                            group = groupLabel,
                            posterUrl = posterUrl
                        )
                    )
                }
                list
            }
        }

    private fun httpGet(urlString: String): String {
        val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "SimpleOttPlayer/1.0")
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
