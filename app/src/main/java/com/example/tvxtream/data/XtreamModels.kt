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
    @SerializedName("info") val info: EpisodeInfo? = null
)
