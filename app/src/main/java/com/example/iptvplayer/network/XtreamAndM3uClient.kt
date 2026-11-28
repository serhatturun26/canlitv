package com.example.iptvplayer.network

import com.example.iptvplayer.model.CategoryItem
import com.example.iptvplayer.model.ChannelItem
import com.example.iptvplayer.model.PlaylistSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class XtreamAndM3uClient {

    suspend fun loadChannels(source: PlaylistSource): Pair<List<CategoryItem>, List<ChannelItem>> =
        withContext(Dispatchers.IO) {
            when (source) {
                is PlaylistSource.Xtream -> fetchXtreamLive(source)
                is PlaylistSource.M3uUrl -> fetchAndParseM3u(source.url)
            }
        }

    private fun fetchXtreamLive(source: PlaylistSource.Xtream): Pair<List<CategoryItem>, List<ChannelItem>> {
        val base = source.serverUrl.trim().removeSuffix("/")
        val user = URLEncoder.encode(source.username.trim(), "UTF-8")
        val pass = URLEncoder.encode(source.password.trim(), "UTF-8")

        val catUrl = "$base/player_api.php?username=$user&password=$pass&action=get_live_categories"
        val streamUrl = "$base/player_api.php?username=$user&password=$pass&action=get_live_streams"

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

        val channels = mutableListOf<ChannelItem>()
        val streamJson = httpGet(streamUrl)
        if (streamJson.startsWith("[")) {
            val arr = JSONArray(streamJson)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val streamId = obj.optString("stream_id")
                val name = obj.optString("name", "İsimsiz Kanal")
                val catId = obj.optString("category_id", "0")
                val icon = obj.optString("stream_icon").takeIf { it.isNotBlank() }
                val epgId = obj.optString("epg_channel_id").takeIf { it.isNotBlank() }
                val playUrl = "$base/live/$user/$pass/$streamId.ts"
                channels.add(
                    ChannelItem(
                        id = streamId,
                        name = name,
                        streamUrl = playUrl,
                        categoryId = catId,
                        logoUrl = icon,
                        epgChannelId = epgId
                    )
                )
            }
        }

        return categories to channels
    }

    private fun fetchAndParseM3u(url: String): Pair<List<CategoryItem>, List<ChannelItem>> {
        val content = httpGet(url.trim())
        val channels = mutableListOf<ChannelItem>()
        val groupSet = linkedSetOf("Tümü")

        var pendingName = "Kanal"
        var pendingGroup = "Genel"
        var pendingLogo: String? = null
        var pendingEpg: String? = null
        var index = 1

        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.startsWith("#EXTINF:")) {
                pendingName = line.substringAfterLast(",", "Kanal").trim()
                pendingGroup = extractAttr(line, "group-title") ?: "Genel"
                pendingLogo = extractAttr(line, "tvg-logo")
                pendingEpg = extractAttr(line, "tvg-id")
                groupSet.add(pendingGroup)
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                channels.add(
                    ChannelItem(
                        id = index.toString(),
                        name = pendingName,
                        streamUrl = line,
                        categoryId = pendingGroup,
                        groupTitle = pendingGroup,
                        logoUrl = pendingLogo,
                        epgChannelId = pendingEpg
                    )
                )
                index++
                pendingName = "Kanal"
                pendingGroup = "Genel"
                pendingLogo = null
                pendingEpg = null
            }
        }

        val categories = groupSet.map { CategoryItem(id = it, name = it) }
        return categories to channels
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
