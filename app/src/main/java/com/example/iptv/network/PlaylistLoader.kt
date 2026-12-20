package com.example.iptv.network

import com.example.iptv.model.EpisodeItem
import com.example.iptv.model.MediaContentType
import com.example.iptv.model.StreamItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class PlaylistLoader(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private fun fetchJsonArray(url: String): JSONArray {
        val body = runCatching {
            client.newCall(Request.Builder().url(url).build()).execute().use {
                it.body?.string().orEmpty()
            }
        }.getOrDefault("")
        if (body.isBlank() || !body.trimStart().startsWith("[")) return JSONArray()
        return runCatching { JSONArray(body) }.getOrDefault(JSONArray())
    }

    private fun fetchJsonObject(url: String): JSONObject {
        val body = runCatching {
            client.newCall(Request.Builder().url(url).build()).execute().use {
                it.body?.string().orEmpty()
            }
        }.getOrDefault("")
        if (body.isBlank() || !body.trimStart().startsWith("{")) return JSONObject()
        return runCatching { JSONObject(body) }.getOrDefault(JSONObject())
    }

    private fun parseCategoryMap(arr: JSONArray, fallbackPrefix: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("category_id").ifBlank { i.toString() }
            val name = obj.optString("category_name").ifBlank { "$fallbackPrefix $id" }
            map[id] = name
        }
        return map
    }

    suspend fun loadXtreamAll(host: String, user: String, pass: String): List<StreamItem> =
        withContext(Dispatchers.IO) {
            val cleanHost = host.trim().removeSuffix("/")
            val base = "$cleanHost/player_api.php?username=$user&password=$pass"

            val liveCatMap = parseCategoryMap(fetchJsonArray("$base&action=get_live_categories"), "Canlı")
            val vodCatMap = parseCategoryMap(fetchJsonArray("$base&action=get_vod_categories"), "Film")
            val seriesCatMap = parseCategoryMap(fetchJsonArray("$base&action=get_series_categories"), "Dizi")

            val result = mutableListOf<StreamItem>()

            // 1) CANLI TV
            val liveArr = fetchJsonArray("$base&action=get_live_streams")
            for (i in 0 until liveArr.length()) {
                val obj = liveArr.optJSONObject(i) ?: continue
                val streamId = obj.optInt("stream_id", -1)
                if (streamId == -1) continue
                val catId = obj.optString("category_id")
                val groupName = liveCatMap[catId] ?: "Canlı TV"
                val name = obj.optString("name", "Kanal $streamId")
                val icon = obj.optString("stream_icon", "")
                val rating = obj.optString("rating", "")
                result.add(
                    StreamItem(
                        id = streamId.toString(),
                        name = name,
                        group = groupName,
                        url = "$cleanHost/live/$user/$pass/$streamId.m3u8",
                        mediaType = MediaContentType.LIVE,
                        poster = icon,
                        rating = rating,
                        containerExtension = "m3u8"
                    )
                )
            }

            // 2) FİLMLER (VOD)
            val vodArr = fetchJsonArray("$base&action=get_vod_streams")
            for (i in 0 until vodArr.length()) {
                val obj = vodArr.optJSONObject(i) ?: continue
                val streamId = obj.optInt("stream_id", -1)
                if (streamId == -1) continue
                val catId = obj.optString("category_id")
                val groupName = vodCatMap[catId] ?: "Filmler"
                val name = obj.optString("name", "Film $streamId")
                val icon = obj.optString("stream_icon").ifBlank { obj.optString("cover", "") }
                val ext = obj.optString("container_extension", "mp4").ifBlank { "mp4" }
                val rating = obj.optString("rating", obj.optString("rating_5based", ""))
                val year = obj.optString("year", obj.optString("releasedate", ""))
                val plot = obj.optString("plot", obj.optString("description", ""))
                result.add(
                    StreamItem(
                        id = streamId.toString(),
                        name = name,
                        group = groupName,
                        url = "$cleanHost/movie/$user/$pass/$streamId.$ext",
                        mediaType = MediaContentType.MOVIE,
                        poster = icon,
                        rating = rating,
                        year = year,
                        plot = plot,
                        containerExtension = ext
                    )
                )
            }

            // 3) DİZİLER (SERIES)
            val seriesArr = fetchJsonArray("$base&action=get_series")
            for (i in 0 until seriesArr.length()) {
                val obj = seriesArr.optJSONObject(i) ?: continue
                val seriesId = obj.optInt("series_id", -1)
                if (seriesId == -1) continue
                val catId = obj.optString("category_id")
                val groupName = seriesCatMap[catId] ?: "Diziler"
                val name = obj.optString("name", "Dizi $seriesId")
                val cover = obj.optString("cover").ifBlank { obj.optString("stream_icon", "") }
                val rating = obj.optString("rating", obj.optString("rating_5based", ""))
                val year = obj.optString("releaseDate", obj.optString("year", ""))
                val plot = obj.optString("plot", "")
                result.add(
                    StreamItem(
                        id = seriesId.toString(),
                        name = name,
                        group = groupName,
                        url = "series://$seriesId",
                        mediaType = MediaContentType.SERIES,
                        poster = cover,
                        rating = rating,
                        year = year,
                        plot = plot,
                        containerExtension = "series"
                    )
                )
            }

            result
        }

    suspend fun loadSeriesEpisodes(
        host: String,
        user: String,
        pass: String,
        seriesId: String
    ): List<EpisodeItem> = withContext(Dispatchers.IO) {
        val cleanHost = host.trim().removeSuffix("/")
        val url = "$cleanHost/player_api.php?username=$user&password=$pass&action=get_series_info&series_id=$seriesId"
        val root = fetchJsonObject(url)
        val episodesObj = root.optJSONObject("episodes") ?: return@withContext emptyList()
        val list = mutableListOf<EpisodeItem>()

        val keys = episodesObj.keys()
        while (keys.hasNext()) {
            val seasonKey = keys.next()
            val arr = episodesObj.optJSONArray(seasonKey) ?: continue
            for (i in 0 until arr.length()) {
                val ep = arr.optJSONObject(i) ?: continue
                val id = ep.optString("id")
                if (id.isBlank()) continue
                val season = ep.optInt("season", seasonKey.toIntOrNull() ?: 1)
                val epNum = ep.optInt("episode_num", i + 1)
                val title = ep.optString("title", "Bölüm $epNum")
                val ext = ep.optString("container_extension", "mp4").ifBlank { "mp4" }
                val info = ep.optJSONObject("info")
                val plot = info?.optString("plot", "").orEmpty()
                list.add(
                    EpisodeItem(
                        id = id,
                        season = season,
                        episodeNum = epNum,
                        title = "S${season}E${epNum} - $title",
                        url = "$cleanHost/series/$user/$pass/$id.$ext",
                        plot = plot
                    )
                )
            }
        }
        list.sortedWith(compareBy({ it.season }, { it.episodeNum }))
    }

    fun parseM3u8Content(content: String): List<StreamItem> {
        val items = mutableListOf<StreamItem>()
        var currentName = "Kanal"
        var currentGroup = "Genel"
        var currentLogo = ""
        var index = 0

        content.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("#EXTINF:")) {
                currentName = line.substringAfterLast(",", "Kanal").trim()
                val groupMatch = Regex("""group-title="([^"]*)"""").find(line)
                currentGroup = groupMatch?.groupValues?.get(1)?.trim().orEmpty().ifBlank { "Genel" }
                val logoMatch = Regex("""tvg-logo="([^"]*)"""").find(line)
                currentLogo = logoMatch?.groupValues?.get(1).orEmpty()
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                index++
                val type = when {
                    line.contains("/series/", true) -> MediaContentType.SERIES
                    line.contains("/movie/", true) || line.endsWith(".mp4", true) || line.endsWith(".mkv", true) -> MediaContentType.MOVIE
                    else -> MediaContentType.LIVE
                }
                items.add(
                    StreamItem(
                        id = index.toString(),
                        name = currentName,
                        group = currentGroup,
                        url = line,
                        mediaType = type,
                        poster = currentLogo
                    )
                )
                currentName = "Kanal"
                currentGroup = "Genel"
                currentLogo = ""
            }
        }
        return items
    }
}
