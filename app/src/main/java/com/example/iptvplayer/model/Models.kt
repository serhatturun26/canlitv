package com.example.iptvplayer.model

enum class ContentType {
    LIVE, VOD, SERIES
}

data class MediaContentItem(
    val id: String,
    val name: String,
    val streamUrl: String,
    val categoryId: String = "0",
    val groupTitle: String = "Genel",
    val logoUrl: String? = null,
    val epgChannelId: String? = null,
    val contentType: ContentType = ContentType.LIVE,
    val containerExtension: String = "mp4"
)

data class EpisodeItem(
    val id: String,
    val title: String,
    val seasonNum: Int,
    val episodeNum: Int,
    val streamUrl: String
)

data class EpgProgram(
    val channelId: String,
    val title: String,
    val startMillis: Long,
    val stopMillis: Long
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
