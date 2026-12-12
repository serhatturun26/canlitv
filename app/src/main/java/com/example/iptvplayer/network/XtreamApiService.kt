package com.example.iptvplayer.network

import android.net.Uri
import com.google.gson.annotations.SerializedName
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query

data class CategoryItem(
    val category_id: String,
    val category_name: String
)

data class StreamItem(
    val name: String,
    val stream_id: Int? = null,
    val series_id: Int? = null,
    val container_extension: String? = null,
    @SerializedName(value = "stream_icon", alternate = ["cover", "movie_image"])
    val stream_icon: String? = null,
    @SerializedName(value = "plot", alternate = ["description", "overview"])
    val plot: String? = null,
    @SerializedName(value = "rating", alternate = ["rating_5based"])
    val rating: String? = null,
    @SerializedName(value = "releasedate", alternate = ["releaseDate", "year"])
    val release_date: String? = null
)

data class SeriesEpisodeItem(
    val id: String? = null,
    val title: String? = null,
    val season: Int? = null,
    val episode_num: Int? = null,
    val container_extension: String? = null
)

data class SeriesInfoResponse(
    val episodes: Map<String, List<SeriesEpisodeItem>>? = null
)

interface XtreamService {
    @GET("player_api.php")
    suspend fun getCategories(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String
    ): List<CategoryItem>

    @GET("player_api.php")
    suspend fun getStreams(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String,
        @Query("category_id") categoryId: String
    ): List<StreamItem>

    @GET("player_api.php")
    suspend fun getSeriesInfo(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_series_info",
        @Query("series_id") seriesId: Int
    ): SeriesInfoResponse
}

object XtreamClient {

    fun normalizeHost(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""

        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }

        val uri = Uri.parse(withScheme)
        val scheme = uri.scheme ?: "http"
        val host = uri.host ?: return withScheme.trimEnd('/')
        val portPart = if (uri.port != -1) ":${uri.port}" else ""

        return "$scheme://$host$portPart"
    }

    fun resolveImageUrl(host: String, rawIcon: String?): String? {
        val icon = rawIcon?.trim().orEmpty()
        if (icon.isEmpty()) return null
        if (icon.startsWith("http://", ignoreCase = true) ||
            icon.startsWith("https://", ignoreCase = true)
        ) {
            return icon
        }
        val cleanHost = normalizeHost(host)
        if (cleanHost.isEmpty()) return null
        return "$cleanHost/${icon.trimStart('/')}"
    }

    fun create(baseUrl: String): XtreamService {
        val clean = normalizeHost(baseUrl)
        return Retrofit.Builder()
            .baseUrl("$clean/")
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(XtreamService::class.java)
    }

    fun liveM3u8Url(host: String, user: String, pass: String, streamId: Int): String {
        val clean = normalizeHost(host)
        return "$clean/live/${user.trim()}/${pass.trim()}/$streamId.m3u8"
    }

    fun liveTsUrl(host: String, user: String, pass: String, streamId: Int): String {
        val clean = normalizeHost(host)
        return "$clean/live/${user.trim()}/${pass.trim()}/$streamId.ts"
    }

    fun vodUrl(host: String, user: String, pass: String, streamId: Int, ext: String): String {
        val clean = normalizeHost(host)
        val cleanExt = ext.trim().removePrefix(".").ifEmpty { "mp4" }
        return "$clean/movie/${user.trim()}/${pass.trim()}/$streamId.$cleanExt"
    }

    fun seriesEpisodeUrl(host: String, user: String, pass: String, episodeId: String, ext: String): String {
        val clean = normalizeHost(host)
        val cleanExt = ext.trim().removePrefix(".").ifEmpty { "mp4" }
        return "$clean/series/${user.trim()}/${pass.trim()}/${episodeId.trim()}.$cleanExt"
    }

    fun parseM3u(raw: String): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        var currentTitle = "Kanal"

        for (line in raw.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#EXTINF:", ignoreCase = true)) {
                val afterComma = trimmed.substringAfterLast(",").trim()
                if (afterComma.isNotEmpty()) {
                    currentTitle = afterComma
                } else {
                    val tvgMatch = Regex("""tvg-name="([^"]+)"""").find(trimmed)
                    currentTitle = tvgMatch?.groupValues?.getOrNull(1)?.trim().orEmpty().ifEmpty { "Kanal" }
                }
            } else if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                result.add(currentTitle to trimmed)
                currentTitle = "Kanal"
            }
        }
        return result
    }
}
