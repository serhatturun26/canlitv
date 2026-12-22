package com.example.tvxtream.data

import com.google.gson.annotations.SerializedName

data class XtreamProfile(
    val id: String,
    val title: String,
    val host: String,
    val username: String,
    val password: String
)

data class XtreamCategory(
    @SerializedName("category_id") val categoryId: String,
    @SerializedName("category_name") val categoryName: String
)

data class LiveStreamItem(
    @SerializedName("stream_id") val streamId: Int,
    @SerializedName("name") val name: String,
    @SerializedName("stream_icon") val streamIcon: String? = null,
    @SerializedName("category_id") val categoryId: String? = null
)

data class VodStreamItem(
    @SerializedName("stream_id") val streamId: Int,
    @SerializedName("name") val name: String,
    @SerializedName("stream_icon") val streamIcon: String? = null,
    @SerializedName("rating") val rating: String? = null,
    @SerializedName("category_id") val categoryId: String? = null,
    @SerializedName("container_extension") val containerExtension: String? = null
)

data class SeriesItem(
    @SerializedName("series_id") val seriesId: Int,
    @SerializedName("name") val name: String,
    @SerializedName("cover") val cover: String? = null,
    @SerializedName("rating") val rating: String? = null,
    @SerializedName("rating_5based") val rating5Based: Float? = null,
    @SerializedName("plot") val plot: String? = null,
    @SerializedName("cast") val cast: String? = null,
    @SerializedName("director") val director: String? = null,
    @SerializedName("genre") val genre: String? = null,
    @SerializedName("category_id") val categoryId: String? = null
)

data class SeriesInfoMeta(
    @SerializedName("name") val name: String? = null,
    @SerializedName("cover") val cover: String? = null,
    @SerializedName("backdrop_path") val backdropPath: List<String>? = null,
    @SerializedName("plot") val plot: String? = null,
    @SerializedName("cast") val cast: String? = null,
    @SerializedName("director") val director: String? = null,
    @SerializedName("genre") val genre: String? = null,
    @SerializedName("rating_5based") val rating5Based: Float? = null
)

data class EpisodeInfo(
    @SerializedName("movie_image") val movieImage: String? = null,
    @SerializedName("image") val image: String? = null,
    @SerializedName("plot") val plot: String? = null
)

data class SeriesEpisode(
    @SerializedName("id") val id: String,
    @SerializedName("episode_num") val episodeNum: Int = 0,
    @SerializedName("title") val title: String = "",
    @SerializedName("container_extension") val containerExtension: String? = "mp4",
    @SerializedName("movie_image") val movieImage: String? = null,
    @SerializedName("info") val info: EpisodeInfo? = null
)

data class SeriesInfoResponse(
    @SerializedName("info") val info: SeriesInfoMeta? = null,
    @SerializedName("episodes") val episodes: Map<String, List<SeriesEpisode>> = emptyMap()
)

data class EpgListing(
    @SerializedName("title") val title: String? = null,
    @SerializedName("start") val start: String? = null,
    @SerializedName("end") val end: String? = null
)

data class ShortEpgResponse(
    @SerializedName("epg_listings") val listings: List<EpgListing> = emptyList()
)
