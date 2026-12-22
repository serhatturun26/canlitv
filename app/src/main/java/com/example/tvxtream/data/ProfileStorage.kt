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

data class ImportOptions(
    val streamFormat: String = "TS",
    val importLive: Boolean = true,
    val importSeries: Boolean = true,
    val importVod: Boolean = true
)

class ProfileStorage(context: Context) {
    private val prefs = context.getSharedPreferences("xtream_v3_prefs", Context.MODE_PRIVATE)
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

    fun loadFavorites(): Set<String> =
        prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet()

    fun toggleFavorite(key: String): Set<String> {
        val current = loadFavorites().toMutableSet()
        if (!current.add(key)) current.remove(key)
        prefs.edit().putStringSet("favorites", current).apply()
        return current
    }

    fun loadImportOptions(): ImportOptions {
        val raw = prefs.getString("import_options_json", null) ?: return ImportOptions()
        return runCatching {
            gson.fromJson(raw, ImportOptions::class.java) ?: ImportOptions()
        }.getOrDefault(ImportOptions())
    }

    fun saveImportOptions(options: ImportOptions) {
        prefs.edit().putString("import_options_json", gson.toJson(options)).apply()
    }

    fun loadHistory(): List<WatchHistoryItem> {
        val raw = prefs.getString("history_json", null) ?: return emptyList()
        return runCatching {
            val type = object : TypeToken<List<WatchHistoryItem>>() {}.type
            gson.fromJson<List<WatchHistoryItem>>(raw, type) ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun pushHistory(item: WatchHistoryItem): List<WatchHistoryItem> {
        val updated = (listOf(item) + loadHistory().filterNot { it.id == item.id }).take(30)
        prefs.edit().putString("history_json", gson.toJson(updated)).apply()
        return updated
    }
}
