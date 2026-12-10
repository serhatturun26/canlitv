package com.tv2000.player.parser

import com.tv2000.player.model.MediaMetaInfo
import com.tv2000.player.model.MediaType
import com.tv2000.player.model.SeriesDetailResult
import com.tv2000.player.model.SeriesEpisode
import com.tv2000.player.model.TvChannel
import com.tv2000.player.model.XtreamConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object PlaylistParser {

    private const val MAX_LIVE_ITEMS = 3000
    private const val MAX_VOD_ITEMS = 3000
    private const val MAX_SERIES_ITEMS = 2000
    private const val MAX_M3U_ITEMS = 8000

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    data class VodFullDetail(
        val meta: MediaMetaInfo = MediaMetaInfo(),
        val genre: String? = null,
        val ageRating: String? = null,
        val director: String? = null,
        val cast: String? = null
    )

    data class SeriesFullDetail(
        val meta: MediaMetaInfo = MediaMetaInfo(),
        val genre: String? = null,
        val ageRating: String? = null,
        val director: String? = null,
        val cast: String? = null,
        val episodes: List<SeriesEpisode> = emptyList()
    )

    suspend fun loadFromM3uOrStreamUrl(rawUrl: String): List<TvChannel> = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        if (!trimmed.endsWith(".m3u", ignoreCase = true) && !trimmed.contains("get.php")) {
            return@withContext listOf(
                TvChannel(
                    id = "direct_1",
                    name = "Canlı Yayın (.m3u8)",
                    group = "Doğrudan Bağlantı",
                    streamUrl = trimmed,
                    mediaType = MediaType.LIVE
                )
            )
        }

        val request = Request.Builder()
            .url(trimmed)
            .header("User-Agent", "2000TV-Player/1.0")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("Liste alınamadı: HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            parseM3uContent(body)
        }
    }

    fun parseM3uContent(content: String): List<TvChannel> {
        val channels = mutableListOf<TvChannel>()
        var pendingName = "İsimsiz Kanal"
        var pendingGroup = "Genel"
        var pendingLogo: String? = null
        var index = 1

        content.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            if (channels.size >= MAX_M3U_ITEMS) return@forEach

            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                pendingName = line.substringAfterLast(",", "Kanal $index").trim()

                val groupMatch = Regex("""group-title="([^"]*)"""").find(line)
                pendingGroup = groupMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "Genel"

                val logoMatch = Regex("""tvg-logo="([^"]*)"""").find(line)
                pendingLogo = logoMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            } else if (!line.startsWith("#")) {
                val lowerGroup = pendingGroup.lowercase()
                val lowerUrl = line.lowercase()
                val detectedType = when {
                    lowerGroup.contains("dizi") || lowerGroup.contains("series") || lowerUrl.contains("/series/") ->
                        MediaType.SERIES
                    lowerGroup.contains("film") || lowerGroup.contains("movie") || lowerGroup.contains("sinema") ||
                        lowerGroup.contains("vod") || lowerUrl.contains("/movie/") ->
                        MediaType.MOVIE
                    else -> MediaType.LIVE
                }

                channels.add(
                    TvChannel(
                        id = "m3u_${detectedType.name}_$index",
                        name = pendingName,
                        group = pendingGroup,
                        streamUrl = line,
                        logoUrl = pendingLogo,
                        mediaType = detectedType
                    )
                )
                index++
                pendingName = "Kanal $index"
                pendingGroup = "Genel"
                pendingLogo = null
            }
        }
        return channels
    }

    private fun normalizeHost(rawHost: String): String {
        val trimmed = rawHost.trim().removeSuffix("/")
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    private fun fetchJsonArray(url: String): JSONArray {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "2000TV-Player/1.0")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("Sunucu yanıtı hatalı: HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty().trim()
            if (body.isEmpty() || !body.startsWith("[")) return JSONArray()
            return JSONArray(body)
        }
    }

    private fun fetchJsonObject(url: String): JSONObject? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "2000TV-Player/1.0")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string().orEmpty().trim()
            if (body.isEmpty() || !body.startsWith("{")) return null
            return JSONObject(body)
        }
    }

    private fun fetchCategoryMap(baseUrl: String, user: String, pass: String, action: String): Map<String, String> {
        return try {
            val arr = fetchJsonArray("$baseUrl/player_api.php?username=$user&password=$pass&action=$action")
            val map = mutableMapOf<String, String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("category_id", "").trim()
                val name = obj.optString("category_name", "").trim()
                if (id.isNotEmpty() && name.isNotEmpty()) {
                    map[id] = name
                }
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun extractYear(obj: JSONObject): String? {
        val candidates = listOf("releaseDate", "release_date", "year", "releasedate")
        for (key in candidates) {
            val raw = obj.optString(key, "").trim()
            if (raw.isNotEmpty() && raw != "null") {
                val yearMatch = Regex("""(19|20)\d{2}""").find(raw)
                return yearMatch?.value ?: raw
            }
        }
        return null
    }

    private fun extractRating(obj: JSONObject): String? {
        val candidates = listOf("rating", "rating_5based", "tmdb")
        for (key in candidates) {
            val raw = obj.optString(key, "").trim()
            if (raw.isNotEmpty() && raw != "null" && raw != "0" && raw != "0.0") {
                return raw
            }
        }
        return null
    }

    private fun extractPlot(obj: JSONObject): String? {
        val candidates = listOf("plot", "description", "overview")
        for (key in candidates) {
            val raw = obj.optString(key, "").trim()
            if (raw.isNotEmpty() && raw != "null") {
                return raw
            }
        }
        return null
    }

    private fun extractGenre(obj: JSONObject): String? {
        val raw = obj.optString("genre", "").trim()
        return raw.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    private fun extractAgeRating(obj: JSONObject): String? {
        for (key in listOf("mpaa_rating", "age_rating", "rating_mpaa")) {
            val raw = obj.optString(key, "").trim()
            if (raw.isNotEmpty() && !raw.equals("null", ignoreCase = true)) return raw
        }
        return null
    }

    private fun extractDirector(obj: JSONObject): String? {
        val raw = obj.optString("director", "").trim()
        return raw.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    private fun extractCast(obj: JSONObject): String? {
        for (key in listOf("cast", "actors")) {
            val raw = obj.optString(key, "").trim()
            if (raw.isNotEmpty() && !raw.equals("null", ignoreCase = true)) return raw
        }
        return null
    }

    suspend fun loadFromXtream(config: XtreamConfig): List<TvChannel> = withContext(Dispatchers.IO) {
        val host = normalizeHost(config.host)
        val user = config.username.trim()
        val pass = config.password.trim()
        if (host.isEmpty() || user.isEmpty() || pass.isEmpty()) {
            error("Sunucu, kullanıcı adı ve şifre gerekli.")
        }

        val result = mutableListOf<TvChannel>()

        val liveCatMap = fetchCategoryMap(host, user, pass, "get_live_categories")
        val liveArr = fetchJsonArray("$host/player_api.php?username=$user&password=$pass&action=get_live_streams")
        var liveAdded = 0
        for (i in 0 until liveArr.length()) {
            if (liveAdded >= MAX_LIVE_ITEMS) break
            val obj = liveArr.optJSONObject(i) ?: continue
            val streamId = obj.optInt("stream_id", -1)
            if (streamId <= 0) continue

            val name = obj.optString("name", "Kanal $streamId").trim()
            val catId = obj.optString("category_id", "").trim()
            val catName = liveCatMap[catId] ?: if (catId.isNotEmpty()) "Canlı #$catId" else "Canlı TV"
            val icon = obj.optString("stream_icon", "").takeIf { it.isNotBlank() }

            result.add(
                TvChannel(
                    id = "xt_live_$streamId",
                    name = name,
                    group = catName,
                    streamUrl = "$host/live/$user/$pass/$streamId.m3u8",
                    logoUrl = icon,
                    mediaType = MediaType.LIVE
                )
            )
            liveAdded++
        }

        val vodCatMap = fetchCategoryMap(host, user, pass, "get_vod_categories")
        val vodArr = fetchJsonArray("$host/player_api.php?username=$user&password=$pass&action=get_vod_streams")
        var vodAdded = 0
        for (i in 0 until vodArr.length()) {
            if (vodAdded >= MAX_VOD_ITEMS) break
            val obj = vodArr.optJSONObject(i) ?: continue
            val streamId = obj.optInt("stream_id", -1)
            if (streamId <= 0) continue

            val name = obj.optString("name", "Film $streamId").trim()
            val catId = obj.optString("category_id", "").trim()
            val catName = vodCatMap[catId] ?: if (catId.isNotEmpty()) "Film #$catId" else "Filmler"
            val icon = obj.optString("stream_icon", "").takeIf { it.isNotBlank() }
            val ext = obj.optString("container_extension", "mp4").ifBlank { "mp4" }

            result.add(
                TvChannel(
                    id = "xt_vod_$streamId",
                    name = name,
                    group = catName,
                    streamUrl = "$host/movie/$user/$pass/$streamId.$ext",
                    logoUrl = icon,
                    mediaType = MediaType.MOVIE,
                    containerExtension = ext,
                    releaseYear = extractYear(obj),
                    rating = extractRating(obj),
                    plot = extractPlot(obj)
                )
            )
            vodAdded++
        }

        val seriesCatMap = fetchCategoryMap(host, user, pass, "get_series_categories")
        val seriesArr = fetchJsonArray("$host/player_api.php?username=$user&password=$pass&action=get_series")
        var seriesAdded = 0
        for (i in 0 until seriesArr.length()) {
            if (seriesAdded >= MAX_SERIES_ITEMS) break
            val obj = seriesArr.optJSONObject(i) ?: continue
            val seriesId = obj.optInt("series_id", -1)
            if (seriesId <= 0) continue

            val name = obj.optString("name", "Dizi $seriesId").trim()
            val catId = obj.optString("category_id", "").trim()
            val catName = seriesCatMap[catId] ?: if (catId.isNotEmpty()) "Dizi #$catId" else "Diziler"
            val icon = obj.optString("cover", "").takeIf { it.isNotBlank() }

            result.add(
                TvChannel(
                    id = "xt_series_$seriesId",
                    name = name,
                    group = catName,
                    streamUrl = "",
                    logoUrl = icon,
                    mediaType = MediaType.SERIES,
                    seriesId = seriesId,
                    releaseYear = extractYear(obj),
                    rating = extractRating(obj),
                    plot = extractPlot(obj)
                )
            )
            seriesAdded++
        }

        result
    }

    suspend fun loadMovieMeta(config: XtreamConfig, vodId: Int): MediaMetaInfo = withContext(Dispatchers.IO) {
        val full = loadMovieFullDetail(config, vodId)
        full.meta
    }

    suspend fun loadMovieFullDetail(config: XtreamConfig, vodId: Int): VodFullDetail =
        withContext(Dispatchers.IO) {
            val host = normalizeHost(config.host)
            val user = config.username.trim()
            val pass = config.password.trim()
            val root = fetchJsonObject("$host/player_api.php?username=$user&password=$pass&action=get_vod_info&vod_id=$vodId")
                ?: return@withContext VodFullDetail()

            val info = root.optJSONObject("info") ?: root
            VodFullDetail(
                meta = MediaMetaInfo(
                    releaseYear = extractYear(info) ?: extractYear(root),
                    rating = extractRating(info) ?: extractRating(root),
                    plot = extractPlot(info) ?: extractPlot(root)
                ),
                genre = extractGenre(info) ?: extractGenre(root),
                ageRating = extractAgeRating(info) ?: extractAgeRating(root),
                director = extractDirector(info) ?: extractDirector(root),
                cast = extractCast(info) ?: extractCast(root)
            )
        }

    suspend fun loadSeriesDetail(config: XtreamConfig, seriesId: Int): SeriesDetailResult =
        withContext(Dispatchers.IO) {
            val full = loadSeriesFullDetail(config, seriesId)
            SeriesDetailResult(meta = full.meta, episodes = full.episodes)
        }

    suspend fun loadSeriesFullDetail(config: XtreamConfig, seriesId: Int): SeriesFullDetail =
        withContext(Dispatchers.IO) {
            val host = normalizeHost(config.host)
            val user = config.username.trim()
            val pass = config.password.trim()
            val root = fetchJsonObject("$host/player_api.php?username=$user&password=$pass&action=get_series_info&series_id=$seriesId")
                ?: return@withContext SeriesFullDetail()

            val info = root.optJSONObject("info") ?: root
            val meta = MediaMetaInfo(
                releaseYear = extractYear(info) ?: extractYear(root),
                rating = extractRating(info) ?: extractRating(root),
                plot = extractPlot(info) ?: extractPlot(root)
            )

            val episodesObj = root.optJSONObject("episodes")
            val episodesList = mutableListOf<SeriesEpisode>()
            if (episodesObj != null) {
                val seasonKeys = episodesObj.keys()
                while (seasonKeys.hasNext()) {
                    val seasonKey = seasonKeys.next()
                    val epArray = episodesObj.optJSONArray(seasonKey) ?: continue
                    for (i in 0 until epArray.length()) {
                        val epObj = epArray.optJSONObject(i) ?: continue
                        val epId = epObj.optString("id", "").trim()
                        if (epId.isEmpty()) continue

                        val ext = epObj.optString("container_extension", "mp4").ifBlank { "mp4" }
                        val seasonNum = epObj.optInt("season", seasonKey.toIntOrNull() ?: 1)
                        val epNum = epObj.optInt("episode_num", i + 1)
                        val rawTitle = epObj.optString("title", "").trim()
                        val displayTitle = if (rawTitle.isNotEmpty()) {
                            "S${seasonNum}E${epNum} - $rawTitle"
                        } else {
                            "Sezon $seasonNum • Bölüm $epNum"
                        }

                        episodesList.add(
                            SeriesEpisode(
                                id = epId,
                                title = displayTitle,
                                season = seasonNum,
                                episodeNum = epNum,
                                streamUrl = "$host/series/$user/$pass/$epId.$ext"
                            )
                        )
                    }
                }
            }

            SeriesFullDetail(
                meta = meta,
                genre = extractGenre(info) ?: extractGenre(root),
                ageRating = extractAgeRating(info) ?: extractAgeRating(root),
                director = extractDirector(info) ?: extractDirector(root),
                cast = extractCast(info) ?: extractCast(root),
                episodes = episodesList.sortedWith(compareBy({ it.season }, { it.episodeNum }))
            )
        }
}
