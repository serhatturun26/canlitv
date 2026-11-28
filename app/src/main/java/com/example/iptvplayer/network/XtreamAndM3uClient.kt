package com.example.iptvplayer.network

import com.example.iptvplayer.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class XtreamAndM3uClient {

    suspend fun loadContent(
        source: PlaylistSource,
        type: ContentType
    ): Pair<List<CategoryItem>, List<MediaContentItem>> = withContext(Dispatchers.IO) {
        when (source) {
            is PlaylistSource.Xtream -> fetchXtreamByType(source, type)
            is PlaylistSource.M3uUrl -> fetchAndParseM3u(source.url, type)
        }
    }

    suspend fun fetchSeriesEpisodes(
        source: PlaylistSource.Xtream,
        seriesId: String
    ): List<EpisodeItem> = withContext(Dispatchers.IO) {
        val base = source.serverUrl.trim().removeSuffix("/")
        val user = URLEncoder.encode(source.username.trim(), "UTF-8")
        val pass = URLEncoder.encode(source.password.trim(), "UTF-8")

        val url = "$base/player_api.php?username=$user&password=$pass&action=get_series_info&series_id=$seriesId"
        val raw = httpGet(url)
        val episodesList = mutableListOf<EpisodeItem>()

        if (raw.startsWith("{")) {
            val root = JSONObject(raw)
            val episodesObj = root.optJSONObject("episodes") ?: return@withContext emptyList()
            val seasonKeys = episodesObj.keys()

            while (seasonKeys.hasNext()) {
                val seasonKey = seasonKeys.next()
                val seasonArr = episodesObj.optJSONArray(seasonKey) ?: continue
                for (i in 0 until seasonArr.length()) {
                    val ep = seasonArr.getJSONObject(i)
                    val epId = ep.optString("id")
                    val title = ep.optString("title", "Bölüm ${i + 1}")
                    val epNum = ep.optInt("episode_num", i + 1)
                    val seasonNum = ep.optInt("season", seasonKey.toIntOrNull() ?: 1)
                    val ext = ep.optString("container_extension", "mp4")

                    val playUrl = "$base/series/$user/$pass/$epId.$ext"
                    episodesList.add(
                        EpisodeItem(
                            id = epId,
                            title = "S${seasonNum}B${epNum} - $title",
                            seasonNum = seasonNum,
                            episodeNum = epNum,
                            streamUrl = playUrl
                        )
                    )
                }
            }
        }
        episodesList.sortedWith(compareBy({ it.seasonNum }, { it.episodeNum }))
    }

    private fun fetchXtreamByType(
        source: PlaylistSource.Xtream,
        type: ContentType
    ): Pair<List<CategoryItem>, List<MediaContentItem>> {
        val base = source.serverUrl.trim().removeSuffix("/")
        val user = URLEncoder.encode(source.username.trim(), "UTF-8")
        val pass = URLEncoder.encode(source.password.trim(), "UTF-8")

        val (catAction, streamAction) = when (type) {
            ContentType.LIVE -> "get_live_categories" to "get_live_streams"
            ContentType.VOD -> "get_vod_categories" to "get_vod_streams"
            ContentType.SERIES -> "get_series_categories" to "get_series"
        }

        val catUrl = "$base/player_api.php?username=$user&password=$pass&action=$catAction"
        val streamUrl = "$base/player_api.php?username=$user&password=$pass&action=$streamAction"

        val categories = mutableListOf(CategoryItem("all", "Tümü"))
        val catJson = httpGet(catUrl)
        if (catJson.startsWith("[")) {
            val arr = JSONArray(catJson)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                categories.add(
                    CategoryItem(
                        id = obj.optString("category_id"),
                        name = obj.optString("category_name", "Kategori")
                    )
                )
            }
        }

        val items = mutableListOf<MediaContentItem>()
        val streamJson = httpGet(streamUrl)
        if (streamJson.startsWith("[")) {
            val arr = JSONArray(streamJson)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val name = obj.optString("name", "İsimsiz")
                val catId = obj.optString("category_id", "0")

                when (type) {
                    ContentType.LIVE -> {
                        val streamId = obj.optString("stream_id")
                        items.add(
                            MediaContentItem(
                                id = streamId,
                                name = name,
                                streamUrl = "$base/live/$user/$pass/$streamId.ts",
                                categoryId = catId,
                                logoUrl = obj.optString("stream_icon").takeIf { it.isNotBlank() },
                                epgChannelId = obj.optString("epg_channel_id").takeIf { it.isNotBlank() },
                                contentType = ContentType.LIVE
                            )
                        )
                    }
                    ContentType.VOD -> {
                        val streamId = obj.optString("stream_id")
                        val ext = obj.optString("container_extension", "mp4")
                        items.add(
                            MediaContentItem(
                                id = streamId,
                                name = name,
                                streamUrl = "$base/movie/$user/$pass/$streamId.$ext",
                                categoryId = catId,
                                logoUrl = obj.optString("stream_icon").takeIf { it.isNotBlank() },
                                contentType = ContentType.VOD,
                                containerExtension = ext
                            )
                        )
                    }
                    ContentType.SERIES -> {
                        val seriesId = obj.optString("series_id")
                        items.add(
                            MediaContentItem(
                                id = seriesId,
                                name = name,
                                streamUrl = "",
                                categoryId = catId,
                                logoUrl = obj.optString("cover").takeIf { it.isNotBlank() },
                                contentType = ContentType.SERIES
                            )
                        )
                    }
                }
            }
        }
        return categories to items
    }

    private fun fetchAndParseM3u(
        url: String,
        filterType: ContentType
    ): Pair<List<CategoryItem>, List<MediaContentItem>> {
        val content = httpGet(url.trim())
        val items = mutableListOf<MediaContentItem>()
        val groupSet = linkedSetOf("Tümü")

        var pendingName = "İçerik"
        var pendingGroup = "Genel"
        var pendingLogo: String? = null
        var pendingEpg: String? = null
        var index = 1

        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.startsWith("#EXTINF:")) {
                pendingName = line.substringAfterLast(",", "İçerik").trim()
                pendingGroup = extractAttr(line, "group-title") ?: "Genel"
                pendingLogo = extractAttr(line, "tvg-logo")
                pendingEpg = extractAttr(line, "tvg-id")
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                val detectedType = when {
                    line.contains("/movie/") || line.endsWith(".mp4") || line.endsWith(".mkv") -> ContentType.VOD
                    line.contains("/series/") -> ContentType.SERIES
                    else -> ContentType.LIVE
                }
                if (detectedType == filterType) {
                    groupSet.add(pendingGroup)
                    items.add(
                        MediaContentItem(
                            id = index.toString(),
                            name = pendingName,
                            streamUrl = line,
                            categoryId = pendingGroup,
                            groupTitle = pendingGroup,
                            logoUrl = pendingLogo,
                            epgChannelId = pendingEpg,
                            contentType = detectedType
                        )
                    )
                }
                index++
                pendingName = "İçerik"
                pendingGroup = "Genel"
                pendingLogo = null
                pendingEpg = null
            }
        }
        return groupSet.map { CategoryItem(it, it) } to items
    }

    private fun extractAttr(line: String, attr: String): String? {
        val regex = Regex("""$attr="([^"]*)"""")
        return regex.find(line)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    private fun httpGet(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "IPTVPlayer/1.0")
        }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }
}
