package com.example.simpleottplayer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class XtreamConfig(
    val hostUrl: String,
    val username: String,
    val password: String
)

object XtreamClient {

    private fun normalizedHost(rawHost: String): String =
        rawHost.trim().removeSuffix("/")

    private fun enc(value: String): String =
        URLEncoder.encode(value.trim(), "UTF-8")

    private fun buildApiUrl(config: XtreamConfig, action: String): String {
        val host = normalizedHost(config.hostUrl)
        val user = enc(config.username)
        val pass = enc(config.password)
        return "$host/player_api.php?username=$user&password=$pass&action=$action"
    }

    private fun fetchJsonArray(urlStr: String): JSONArray {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "IPTVProPlayer/1.0")
        }
        return try {
            val raw = conn.inputStream.bufferedReader().use { it.readText() }.trim()
            if (raw.startsWith("[")) JSONArray(raw) else JSONArray()
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchCategoryMap(config: XtreamConfig, action: String): Map<String, String> {
        return try {
            val arr = fetchJsonArray(buildApiUrl(config, action))
            val map = linkedMapOf<String, String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("category_id", "").trim()
                val rawName = listOf(
                    obj.optString("category_name", ""),
                    obj.optString("name", ""),
                    obj.optString("title", "")
                ).firstOrNull { it.isNotBlank() }.orEmpty().trim()

                val cleanName = sanitizeCategoryName(rawName, fallback = "")
                if (id.isNotEmpty() && cleanName.isNotEmpty()) {
                    map[id] = cleanName
                }
            }
            map
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun sanitizeCategoryName(candidate: String, fallback: String): String {
        val trimmed = candidate.trim()
        if (trimmed.isEmpty()) return fallback

        val lower = trimmed.lowercase()
        val isPureIdOrImdb = lower.matches(Regex("^tt\\d+$")) ||
            lower.matches(Regex("^imdb[-_:]?\\d+$")) ||
            lower.matches(Regex("^\\d+$"))

        return if (isPureIdOrImdb) fallback else trimmed
    }

    private fun resolveCategoryName(
        obj: JSONObject,
        categoryMap: Map<String, String>,
        defaultGroupName: String
    ): String {
        val categoryId = obj.optString("category_id", "").trim()
        if (categoryId.isNotEmpty() && categoryMap.containsKey(categoryId)) {
            return categoryMap[categoryId] ?: defaultGroupName
        }

        val directCandidates = listOf(
            obj.optString("category_name", ""),
            obj.optString("group_title", ""),
            obj.optString("group", ""),
            obj.optString("genre", "")
        )

        for (raw in directCandidates) {
            val cleaned = sanitizeCategoryName(raw, fallback = "")
            if (cleaned.isNotEmpty()) {
                return cleaned
            }
        }

        return defaultGroupName
    }

    suspend fun fetchLiveChannels(config: XtreamConfig): Result<List<ChannelItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val categoryMap = fetchCategoryMap(config, "get_live_categories")
                val arr = fetchJsonArray(buildApiUrl(config, "get_live_streams"))
                val host = normalizedHost(config.hostUrl)
                val user = enc(config.username)
                val pass = enc(config.password)

                val result = ArrayList<ChannelItem>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val streamId = obj.optString("stream_id", "").trim()
                    if (streamId.isEmpty()) continue

                    val name = obj.optString("name", "").trim().ifEmpty { "Kanal #$streamId" }
                    val group = resolveCategoryName(obj, categoryMap, "Canlı TV")
                    val icon = obj.optString("stream_icon", "").trim().ifEmpty { null }
                    val streamUrl = "$host/live/$user/$pass/$streamId.m3u8"

                    result.add(
                        ChannelItem(
                            name = name,
                            streamUrl = streamUrl,
                            group = group,
                            posterUrl = icon
                        )
                    )
                }
                result
            }
        }

    suspend fun fetchVodItems(config: XtreamConfig): Result<List<ChannelItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val categoryMap = fetchCategoryMap(config, "get_vod_categories")
                val arr = fetchJsonArray(buildApiUrl(config, "get_vod_streams"))
                val host = normalizedHost(config.hostUrl)
                val user = enc(config.username)
                val pass = enc(config.password)

                val result = ArrayList<ChannelItem>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val streamId = obj.optString("stream_id", "").trim()
                    if (streamId.isEmpty()) continue

                    val name = obj.optString("name", "").trim().ifEmpty { "Film #$streamId" }
                    val group = resolveCategoryName(obj, categoryMap, "Filmler")
                    val ext = obj.optString("container_extension", "mp4").trim().ifEmpty { "mp4" }
                    val poster = listOf(
                        obj.optString("stream_icon", ""),
                        obj.optString("cover", ""),
                        obj.optString("movie_image", "")
                    ).firstOrNull { it.isNotBlank() }?.trim()

                    val streamUrl = "$host/movie/$user/$pass/$streamId.$ext"
                    result.add(
                        ChannelItem(
                            name = name,
                            streamUrl = streamUrl,
                            group = group,
                            posterUrl = poster
                        )
                    )
                }
                result
            }
        }

    suspend fun fetchSeriesItems(config: XtreamConfig): Result<List<ChannelItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val categoryMap = fetchCategoryMap(config, "get_series_categories")
                val arr = fetchJsonArray(buildApiUrl(config, "get_series"))
                val host = normalizedHost(config.hostUrl)
                val user = enc(config.username)
                val pass = enc(config.password)

                val result = ArrayList<ChannelItem>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val seriesId = obj.optString("series_id", "").trim()
                    if (seriesId.isEmpty()) continue

                    val name = obj.optString("name", "").trim().ifEmpty { "Dizi #$seriesId" }
                    val group = resolveCategoryName(obj, categoryMap, "Diziler")
                    val poster = listOf(
                        obj.optString("cover", ""),
                        obj.optString("stream_icon", ""),
                        obj.optString("backdrop_path", "")
                    ).firstOrNull { it.isNotBlank() }?.trim()

                    val infoUrl = "$host/player_api.php?username=$user&password=$pass&action=get_series_info&series_id=${enc(seriesId)}"
                    result.add(
                        ChannelItem(
                            name = name,
                            streamUrl = infoUrl,
                            group = group,
                            posterUrl = poster
                        )
                    )
                }
                result
            }
        }
}
