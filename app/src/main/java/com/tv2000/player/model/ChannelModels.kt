package com.tv2000.player.model

enum class MediaType(val label: String) {
    LIVE("Canlı TV"),
    MOVIE("Filmler"),
    SERIES("Diziler")
}

data class MediaMetaInfo(
    val releaseYear: String? = null,
    val rating: String? = null,
    val plot: String? = null
)

data class TvChannel(
    val id: String,
    val name: String,
    val group: String = "Genel",
    val streamUrl: String,
    val logoUrl: String? = null,
    val mediaType: MediaType = MediaType.LIVE,
    val seriesId: Int? = null,
    val containerExtension: String? = null,
    val releaseYear: String? = null,
    val rating: String? = null,
    val plot: String? = null
)

data class SeriesEpisode(
    val id: String,
    val title: String,
    val season: Int,
    val episodeNum: Int,
    val streamUrl: String
)

data class SeriesDetailResult(
    val meta: MediaMetaInfo,
    val episodes: List<SeriesEpisode>
)

data class XtreamConfig(
    val host: String,
    val username: String,
    val password: String
)
