package com.example.iptvplayer.network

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
    val container_extension: String? = null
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
}

object XtreamClient {
    private fun normalizeHost(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
        return withScheme.trimEnd('/')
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
        return "$clean/live/$user/$pass/$streamId.m3u8"
    }

    fun vodUrl(host: String, user: String, pass: String, streamId: Int, ext: String): String {
        val clean = normalizeHost(host)
        return "$clean/movie/$user/$pass/$streamId.$ext"
    }

    fun parseM3u(raw: String): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        var currentTitle = "Kanal"
        for (line in raw.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#EXTINF:")) {
                currentTitle = trimmed.substringAfterLast(",").trim().ifEmpty { "Kanal" }
            } else if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                result.add(currentTitle to trimmed)
            }
        }
        return result
    }
}
