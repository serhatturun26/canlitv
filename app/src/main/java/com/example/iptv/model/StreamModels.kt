package com.example.iptv.model

enum class MediaContentType {
    LIVE,
    MOVIE,
    SERIES
}

data class StreamItem(
    val id: String,
    val name: String,
    val group: String,
    val url: String,
    val mediaType: MediaContentType = MediaContentType.LIVE,
    val poster: String = "",
    val rating: String = "",
    val year: String = "",
    val plot: String = "",
    val containerExtension: String = "m3u8"
)

data class EpisodeItem(
    val id: String,
    val season: Int,
    val episodeNum: Int,
    val title: String,
    val url: String,
    val plot: String = ""
)

enum class PlayerQualityMode {
    LITE,
    QUALITY
}
