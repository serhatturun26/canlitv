package com.example.tvxtream.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

data class WatchHistoryItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val url: String,
    val fallbackUrl: String? = null,
    val isLive: Boolean = false,
    val streamId: Int? = null
)

class ProfileStorage(context: Context) {
    private val prefs = context.getSharedPreferences("xtream_v2_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun loadProfiles(): List<XtreamProfile> {
        val raw = prefs.getString("profiles_json", null) ?: return emptyList()
        return runCatching {
            val type = object : TypeToken<List<XtreamProfile>>() {}.type
            gson.fromJson<List<XtreamProfile>>(raw, type) ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun saveProfiles(profiles: List<XtreamProfile>) {
        prefs.edit().putString("profiles_json", gson.toJson(profiles)).apply()
    }

    fun loadActiveProfileId(): String? = prefs.getString("active_profile_id", null)

    fun saveActiveProfileId(id: String?) {
        prefs.edit().putString("active_profile_id", id).apply()
    }

    fun loadFavorites(): Set<String> {
        return prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet()
    }

    fun toggleFavorite(key: String): Set<String> {
        val current = loadFavorites().toMutableSet()
        if (!current.add(key)) current.remove(key)
        prefs.edit().putStringSet("favorites", current).apply()
        return current
    }

    fun loadPreferTs(): Boolean = prefs.getBoolean("prefer_ts", false)

    fun savePreferTs(preferTs: Boolean) {
        prefs.edit().putBoolean("prefer_ts", preferTs).apply()
    }

    fun loadHistory(): List<WatchHistoryItem> {
        val raw = prefs.getString("history_json", null) ?: return emptyList()
        return runCatching {
            val type = object : TypeToken<List<WatchHistoryItem>>() {}.type
            gson.fromJson<List<WatchHistoryItem>>(raw, type) ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun pushHistory(item: WatchHistoryItem): List<WatchHistoryItem> {
        val updated = (listOf(item) + loadHistory().filterNot { it.id == item.id }).take(25)
        prefs.edit().putString("history_json", gson.toJson(updated)).apply()
        return updated
    }
}
