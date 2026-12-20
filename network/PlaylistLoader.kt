package com.example.iptv.network

import com.example.iptv.model.StreamItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

class PlaylistLoader(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    suspend fun loadXtream(host: String, user: String, pass: String): List<StreamItem> =
        withContext(Dispatchers.IO) {
            val cleanHost = host.trim().removeSuffix("/")
            val url = "$cleanHost/player_api.php?username=$user&password=$pass&action=get_live_streams"
            val body = client.newCall(Request.Builder().url(url).build()).execute().use {
                it.body?.string().orEmpty()
            }
            val arr = JSONArray(body)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val streamId = obj.optInt("stream_id", -1)
                    if (streamId == -1) continue
                    val name = obj.optString("name", "Kanal $streamId")
                    val icon = obj.optString("stream_icon", "")
                    val streamUrl = "$cleanHost/live/$user/$pass/$streamId.m3u8"
                    add(StreamItem(name, "Xtream", streamUrl, icon))
                }
            }
        }

    fun parseM3u8Content(content: String): List<StreamItem> {
        val items = mutableListOf<StreamItem>()
        var currentName = "Kanal"
        var currentLogo = ""
        content.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("#EXTINF:")) {
                currentName = line.substringAfterLast(",", "Kanal").trim()
                val logoMatch = Regex("""tvg-logo="([^"]*)"""").find(line)
                currentLogo = logoMatch?.groupValues?.get(1).orEmpty()
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                items.add(StreamItem(currentName, "M3U8", line, currentLogo))
                currentName = "Kanal"
                currentLogo = ""
            }
        }
        return items
    }
}
