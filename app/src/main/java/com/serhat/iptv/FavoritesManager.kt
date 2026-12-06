package com.serhat.iptv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object FavoritesManager {

    private const val PREFS_NAME = "fast_iptv_favorites_prefs"
    private const val KEY_FAVORITES = "favorite_urls"
    private const val KEY_RECENT = "recent_channels_json"
    private const val MAX_RECENT = 25

    fun isFavorite(context: Context, streamUrl: String): Boolean {
        if (streamUrl.isBlank()) return false
        return getFavoriteUrls(context).contains(streamUrl.trim())
    }

    fun toggleFavorite(context: Context, streamUrl: String): Boolean {
        val clean = streamUrl.trim()
        if (clean.isEmpty()) return false
        val current = getFavoriteUrls(context).toMutableSet()
        val added = if (current.contains(clean)) {
            current.remove(clean)
            false
        } else {
            current.add(clean)
            true
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_FAVORITES, current)
            .apply()
        return added
    }

    fun getFavoriteUrls(context: Context): Set<String> {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_FAVORITES, emptySet())
            .orEmpty()
    }

    fun recordRecent(context: Context, channel: Channel) {
        if (channel.streamUrl.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = getRecentChannels(context)
            .filterNot { it.streamUrl == channel.streamUrl }
            .toMutableList()
        existing.add(0, channel)
        val trimmed = existing.take(MAX_RECENT)

        val arr = JSONArray()
        for (ch in trimmed) {
            arr.put(JSONObject().apply {
                put("num", ch.num)
                put("name", ch.name)
                put("streamUrl", ch.streamUrl)
                put("iconUrl", ch.iconUrl)
                put("plot", ch.plot)
                put("metaInfo", ch.metaInfo)
                put("categoryId", ch.categoryId)
            })
        }
        prefs.edit().putString(KEY_RECENT, arr.toString()).apply()
    }

    fun getRecentChannels(context: Context): List<Channel> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_RECENT, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<Channel>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    Channel(
                        num = obj.optInt("num", i + 1),
                        name = obj.optString("name", ""),
                        streamUrl = obj.optString("streamUrl", ""),
                        iconUrl = obj.optString("iconUrl", ""),
                        plot = obj.optString("plot", ""),
                        metaInfo = obj.optString("metaInfo", ""),
                        categoryId = obj.optString("categoryId", "")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }
}
