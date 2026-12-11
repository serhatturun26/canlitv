package com.example.iptvplayer.network

import android.net.Uri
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
