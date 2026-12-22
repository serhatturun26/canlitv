package com.example.tvxtream.data

import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName

data class VodInfoResponse(
    val info: VodInfoMeta? = null,
    @SerializedName("movie_data")
    val movieData: Map<String, JsonElement>? = null
)

data class VodInfoMeta(
    val name: String? = null,
    val plot: String? = null,
    val description: String? = null,
    val cast: JsonElement? = null,
    val actors: JsonElement? = null,
    val starring: JsonElement? = null,
    @SerializedName("cast_images")
    val castImages: JsonElement? = null,
    @SerializedName("actors_images")
    val actorsImages: JsonElement? = null,
    @SerializedName("tmdb_cast")
    val tmdbCast: JsonElement? = null,
    val credits: JsonElement? = null,
    val director: JsonElement? = null,
    val genre: JsonElement? = null,
    @SerializedName("release_date")
    val releaseDate: String? = null,
    val duration: String? = null,
    val rating: JsonElement? = null,
    @SerializedName("movie_image")
    val movieImage: String? = null,
    val cover: String? = null,
    @SerializedName("backdrop_path")
    val backdropPath: List<String>? = null
)
