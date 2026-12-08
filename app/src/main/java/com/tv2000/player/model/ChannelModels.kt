package com.tv2000.player.model

enum class MediaType(val label: String) {
    LIVE("Canlı TV"),
    MOVIE("Filmler"),
    SERIES("Diziler")
}

data class TvChannel(
    val id: String,
    val name: String,
    val group: String = "Genel",
    val streamUrl: String,
    val logoUrl: String? = null,
    val mediaType: MediaType = MediaType.LIVE,
    val seriesId: Int? = null,
    val containerExtension: String? = null
)

data class SeriesEpisode(
    val id: String,
    val title: String,
    val season: Int,
    val episodeNum: Int,
    val streamUrl: String
)

data class XtreamConfig(
    val host: String,
    val username: String,
    val password: String
)
