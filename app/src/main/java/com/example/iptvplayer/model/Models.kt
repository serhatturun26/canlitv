package com.example.iptvplayer.model

data class ChannelItem(
    val id: String,
    val name: String,
    val streamUrl: String,
    val categoryId: String = "0",
    val groupTitle: String = "Genel",
    val logoUrl: String? = null,
    val epgChannelId: String? = null
)

data class CategoryItem(
    val id: String,
    val name: String
)

sealed class PlaylistSource {
    data class Xtream(
        val serverUrl: String,
        val username: String,
        val password: String
    ) : PlaylistSource()

    data class M3uUrl(
        val url: String
    ) : PlaylistSource()
}
