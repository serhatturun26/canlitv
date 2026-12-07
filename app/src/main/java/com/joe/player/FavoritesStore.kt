package com.joe.player

import android.content.Context

data class SavedSourceConfig(
    val mode: Int = 0,
    val m3uUrl: String = "",
    val xtreamHost: String = "",
    val xtreamUser: String = "",
    val xtreamPass: String = ""
)

class FavoritesStore(context: Context) {

    private val prefs = context.getSharedPreferences("joe_player_prefs", Context.MODE_PRIVATE)

    fun getFavoriteUrls(): Set<String> {
        return prefs.getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()
    }

    fun toggleFavorite(url: String): Set<String> {
        val current = getFavoriteUrls().toMutableSet()
        if (current.contains(url)) {
            current.remove(url)
        } else {
            current.add(url)
        }
        prefs.edit().putStringSet(KEY_FAVORITES, current).apply()
        return current
    }

    fun saveSourceConfig(config: SavedSourceConfig) {
        prefs.edit()
            .putInt(KEY_MODE, config.mode)
            .putString(KEY_M3U_URL, config.m3uUrl)
            .putString(KEY_XTREAM_HOST, config.xtreamHost)
            .putString(KEY_XTREAM_USER, config.xtreamUser)
            .putString(KEY_XTREAM_PASS, config.xtreamPass)
            .apply()
    }

    fun loadSourceConfig(): SavedSourceConfig {
        return SavedSourceConfig(
            mode = prefs.getInt(KEY_MODE, 0),
            m3uUrl = prefs.getString(KEY_M3U_URL, "") ?: "",
            xtreamHost = prefs.getString(KEY_XTREAM_HOST, "") ?: "",
            xtreamUser = prefs.getString(KEY_XTREAM_USER, "") ?: "",
            xtreamPass = prefs.getString(KEY_XTREAM_PASS, "") ?: ""
        )
    }

    companion object {
        private const val KEY_FAVORITES = "favorite_channel_urls"
        private const val KEY_MODE = "saved_mode"
        private const val KEY_M3U_URL = "saved_m3u_url"
        private const val KEY_XTREAM_HOST = "saved_xtream_host"
        private const val KEY_XTREAM_USER = "saved_xtream_user"
        private const val KEY_XTREAM_PASS = "saved_xtream_pass"
    }
}
