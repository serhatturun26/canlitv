package com.joe.player

import android.content.Context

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

    companion object {
        private const val KEY_FAVORITES = "favorite_channel_urls"
    }
}
