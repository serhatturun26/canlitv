package com.serhat.iptv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

data class Channel(
    val num: Int,
    val name: String,
    val streamUrl: String
)

object XtreamApi {
    suspend fun fetchLiveStreams(server: String, user: String, pass: String): List<Channel> =
        withContext(Dispatchers.IO) {
            val cleanServer = server.trim().removeSuffix("/")
            val apiUrl = "$cleanServer/player_api.php?username=$user&password=$pass&action=get_live_streams"
            val connection = URL(apiUrl).openConnection() as HttpURLConnection
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.setRequestProperty("User-Agent", "FastIPTV/1.0")

            val responseText = connection.inputStream.bufferedReader().use { it.readText() }
            val jsonArray = JSONArray(responseText)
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
}
