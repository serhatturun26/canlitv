package com.tv2000.player.storage

import android.content.Context
import com.tv2000.player.model.MediaType
import com.tv2000.player.model.TvChannel
import com.tv2000.player.model.XtreamConfig
import org.json.JSONArray
import org.json.JSONObject

object TvStorage {
    private const val PREF_NAME = "tv2000_prefs"

    private const val KEY_TAB = "selected_tab"
    private const val KEY_M3U_URL = "m3u_url"
    private const val KEY_XTREAM_HOST = "xtream_host"
    private const val KEY_XTREAM_USER = "xtream_user"
    private const val KEY_XTREAM_PASS = "xtream_pass"
    private const val KEY_CHANNELS_JSON = "channels_json"
    private const val KEY_LAST_CHANNEL_ID = "last_channel_id"
    private const val KEY_FAVORITE_IDS = "favorite_channel_ids"

    fun saveSourceSettings(
        context: Context,
        selectedTab: Int,
        m3uUrl: String,
        xtreamConfig: XtreamConfig
    ) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putInt(KEY_TAB, selectedTab)
            .putString(KEY_M3U_URL, m3uUrl)
            .putString(KEY_XTREAM_HOST, xtreamConfig.host)
            .putString(KEY_XTREAM_USER, xtreamConfig.username)
            .putString(KEY_XTREAM_PASS, xtreamConfig.password)
            .apply()
    }

    fun getSelectedTab(context: Context): Int =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_TAB, 0)

    fun getM3uUrl(context: Context): String =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_M3U_URL, "").orEmpty()

    fun getXtreamConfig(context: Context): XtreamConfig {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return XtreamConfig(
            host = prefs.getString(KEY_XTREAM_HOST, "").orEmpty(),
            username = prefs.getString(KEY_XTREAM_USER, "").orEmpty(),
            password = prefs.getString(KEY_XTREAM_PASS, "").orEmpty()
        )
    }

    fun getFavoriteIds(context: Context): Set<String> =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_FAVORITE_IDS, emptySet())
            ?.toSet()
            ?: emptySet()

    fun toggleFavorite(context: Context, channelId: String): Set<String> {
        val current = getFavoriteIds(context).toMutableSet()
        if (current.contains(channelId)) {
            current.remove(channelId)
        } else {
            current.add(channelId)
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putStringSet(KEY_FAVORITE_IDS, current)
            .apply()
        return current
    }

    fun saveChannels(context: Context, channels: List<TvChannel>) {
        val array = JSONArray()
        channels.forEach { ch ->
            val obj = JSONObject().apply {
                put("id", ch.id)
                put("name", ch.name)
                put("group", ch.group)
                put("streamUrl", ch.streamUrl)
                put("logoUrl", ch.logoUrl ?: JSONObject.NULL)
                put("mediaType", ch.mediaType.name)
                put("seriesId", ch.seriesId ?: JSONObject.NULL)
                put("containerExtension", ch.containerExtension ?: JSONObject.NULL)
                put("releaseYear", ch.releaseYear ?: JSONObject.NULL)
                put("rating", ch.rating ?: JSONObject.NULL)
                put("plot", ch.plot ?: JSONObject.NULL)
            }
            array.put(obj)
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_CHANNELS_JSON, array.toString())
            .apply()
    }

    fun loadChannels(context: Context): List<TvChannel> {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CHANNELS_JSON, null) ?: return emptyList()

        return try {
            val array = JSONArray(raw)
            val result = mutableListOf<TvChannel>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                val name = obj.optString("name", "")
                val streamUrl = obj.optString("streamUrl", "")
                if (id.isBlank() || name.isBlank()) continue

                val group = obj.optString("group", "Genel").ifBlank { "Genel" }
                val logo = if (obj.isNull("logoUrl")) null else obj.optString("logoUrl").takeIf { it.isNotBlank() }
                val typeName = obj.optString("mediaType", MediaType.LIVE.name)
                val mediaType = runCatching { MediaType.valueOf(typeName) }.getOrDefault(MediaType.LIVE)
                val seriesId = if (obj.isNull("seriesId")) null else obj.optInt("seriesId", -1).takeIf { it > 0 }
                val ext = if (obj.isNull("containerExtension")) null else obj.optString("containerExtension").takeIf { it.isNotBlank() }
                val releaseYear = if (obj.isNull("releaseYear")) null else obj.optString("releaseYear").takeIf { it.isNotBlank() }
                val rating = if (obj.isNull("rating")) null else obj.optString("rating").takeIf { it.isNotBlank() }
                val plot = if (obj.isNull("plot")) null else obj.optString("plot").takeIf { it.isNotBlank() }

                if (mediaType != MediaType.SERIES && streamUrl.isBlank()) continue

                result.add(
                    TvChannel(
                        id = id,
                        name = name,
                        group = group,
                        streamUrl = streamUrl,
                        logoUrl = logo,
                        mediaType = mediaType,
                        seriesId = seriesId,
                        containerExtension = ext,
                        releaseYear = releaseYear,
                        rating = rating,
                        plot = plot
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveLastChannelId(context: Context, channelId: String?) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_LAST_CHANNEL_ID, channelId)
            .apply()
    }

    fun getLastChannelId(context: Context): String? =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_CHANNEL_ID, null)
}
