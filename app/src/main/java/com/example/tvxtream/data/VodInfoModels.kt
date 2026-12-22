package com.example.tvxtream.data

import com.google.gson.annotations.SerializedName

data class VodInfoResponse(
    val info: VodInfoMeta? = null
)

data class VodInfoMeta(
    val name: String? = null,
    val plot: String? = null,
    val description: String? = null,
    val cast: String? = null,
    val actors: String? = null,
    val starring: String? = null,
    val director: String? = null,
    val genre: String? = null,
    @SerializedName("release_date")
    val releaseDate: String? = null,
    val duration: String? = null,
    val rating: String? = null,
    @SerializedName("movie_image")
    val movieImage: String? = null,
    val cover: String? = null,
    @SerializedName("backdrop_path")
    val backdropPath: List<String>? = null
)
