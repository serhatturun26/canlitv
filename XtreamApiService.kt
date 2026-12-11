package com.example.televizoclone.network

import retrofit2.http.GET
import retrofit2.http.Query

data class Category(
    val category_id: String,
    val category_name: String
)

data class LiveStream(
    val num: Int,
    val name: String,
    val stream_id: Int,
    val stream_icon: String?,
    val category_id: String
)

data class VodStream(
    val num: Int,
    val name: String,
    val stream_id: Int,
    val stream_icon: String?,
    val category_id: String,
    val container_extension: String?
)

interface XtreamApi {
    @GET("player_api.php")
    suspend fun getCategories(
        @Query("username") user: String,
        @Query("password") pass: String,
        @Query("action") action: String // "get_live_categories", "get_vod_categories", "get_series_categories"
    ): List<Category>

    @GET("player_api.php")
    suspend fun getLiveStreams(
        @Query("username") user: String,
        @Query("password") pass: String,
        @Query("action") action: String = "get_live_streams",
        @Query("category_id") categoryId: String? = null
    ): List<LiveStream>

    @GET("player_api.php")
    suspend fun getVodStreams(
        @Query("username") user: String,
        @Query("password") pass: String,
        @Query("action") action: String = "get_vod_streams",
        @Query("category_id") categoryId: String? = null
    ): List<VodStream>
}

object StreamUrlBuilder {
    // Xtream Canlı Yayın (.m3u8) URL Üretici
    fun buildLiveM3u8(host: String, user: String, pass: String, streamId: Int): String {
        val cleanHost = host.trimEnd('/')
        return "$cleanHost/live/$user/$pass/$streamId.m3u8"
    }

    // Xtream VOD (Film) URL Üretici
    fun buildVodUrl(host: String, user: String, pass: String, streamId: Int, ext: String = "mp4"): String {
        val cleanHost = host.trimEnd('/')
        return "$cleanHost/movie/$user/$pass/$streamId.$ext"
    }

    // Harici .m3u / .m3u8 Dosya Ayrıştırıcı
    fun parseM3uContent(m3uText: String): List<Pair<String, String>> {
        val channels = mutableListOf<Pair<String, String>>()
        val lines = m3uText.lines()
        var currentTitle = "Bilinmeyen Kanal"
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#EXTINF:")) {
                currentTitle = trimmed.substringAfterLast(",").trim()
            } else if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                channels.add(currentTitle to trimmed)
            }
        }
        return channels
    }
}
