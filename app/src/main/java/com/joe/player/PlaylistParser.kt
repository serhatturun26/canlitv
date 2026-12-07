package com.joe.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

enum class MediaKind {
    LIVE, MOVIE, SERIES, RADIO
}

data class MediaEntry(
    val id: String,
    val title: String,
    val streamUrl: String,
    val posterUrl: String? = null,
    val category: String = "Genel",
    val kind: MediaKind = MediaKind.LIVE,
    val rating: String? = null,
    val year: String? = null,
    val plot: String? = null,
    val cast: String? = null,
    val genres: String? = null,
    val progress: Float = 0f
)

data class LoadedCatalog(
    val liveChannels: List<MediaEntry> = emptyList(),
    val movies: List<MediaEntry> = emptyList(),
    val series: List<MediaEntry> = emptyList(),
    val radios: List<MediaEntry> = emptyList()
)

object PlaylistParser {

    data class XtreamCredentials(
        val baseUrl: String,
        val username: String,
        val password: String
    )

    fun parseXtreamFromInput(host: String, username: String, password: String): XtreamCredentials {
        val cleanHost = host.trim().removeSuffix("/")
        val base = if (cleanHost.startsWith("http://") || cleanHost.startsWith("https://")) {
            cleanHost
        } else {
            "http://$cleanHost"
        }
        return XtreamCredentials(base, username.trim(), password.trim())
    }

    fun buildXtreamM3uUrl(host: String, username: String, password: String, output: String = "m3u8"): String {
        val c = parseXtreamFromInput(host, username, password)
        return "${c.baseUrl}/get.php?username=${c.username}&password=${c.password}&type=m3u_plus&output=$output"
    }

    suspend fun loadCatalog(
        isXtream: Boolean,
        m3uOrStreamInput: String,
        xtreamHost: String,
        xtreamUser: String,
        xtreamPass: String
    ): LoadedCatalog = withContext(Dispatchers.IO) {
        if (!isXtream) {
            val trimmed = m3uOrStreamInput.trim()
            if (trimmed.isEmpty()) throw IllegalArgumentException("M3U8 veya yayın bağlantısı boş")
            if (trimmed.endsWith(".m3u8", ignoreCase = true) || trimmed.contains("/live/")) {
                val single = MediaEntry(
                    id = trimmed,
                    title = "Canlı Yayın",
                    streamUrl = trimmed,
                    category = "Ulusal",
                    kind = MediaKind.LIVE
                )
                return@withContext LoadedCatalog(liveChannels = listOf(single))
            }
            val raw = fetchText(trimmed)
            val parsed = parseM3u(raw)
            return@withContext LoadedCatalog(
                liveChannels = parsed.filter { it.kind == MediaKind.LIVE },
                movies = parsed.filter { it.kind == MediaKind.MOVIE },
                series = parsed.filter { it.kind == MediaKind.SERIES },
                radios = parsed.filter { it.kind == MediaKind.RADIO }
            )
        }

        val cred = parseXtreamFromInput(xtreamHost, xtreamUser, xtreamPass)
        if (cred.username.isEmpty() || cred.password.isEmpty()) {
            throw IllegalArgumentException("Xtream kullanıcı adı ve şifre gerekli")
        }

        val liveCats = safeJsonArray("${cred.baseUrl}/player_api.php?username=${cred.username}&password=${cred.password}&action=get_live_categories")
            .toCategoryMap()
        val vodCats = safeJsonArray("${cred.baseUrl}/player_api.php?username=${cred.username}&password=${cred.password}&action=get_vod_categories")
            .toCategoryMap()
        val seriesCats = safeJsonArray("${cred.baseUrl}/player_api.php?username=${cred.username}&password=${cred.password}&action=get_series_categories")
            .toCategoryMap()

        val liveStreams = safeJsonArray("${cred.baseUrl}/player_api.php?username=${cred.username}&password=${cred.password}&action=get_live_streams")
        val vodStreams = safeJsonArray("${cred.baseUrl}/player_api.php?username=${cred.username}&password=${cred.password}&action=get_vod_streams")
        val seriesList = safeJsonArray("${cred.baseUrl}/player_api.php?username=${cred.username}&password=${cred.password}&action=get_series")

        val liveItems = mutableListOf<MediaEntry>()
        val radioItems = mutableListOf<MediaEntry>()
        for (i in 0 until liveStreams.length()) {
            val obj = liveStreams.optJSONObject(i) ?: continue
            val sid = obj.optString("stream_id")
            if (sid.isBlank()) continue
            val name = obj.optString("name", "Kanal").trim()
            val catId = obj.optString("category_id")
            val catName = liveCats[catId] ?: "Ulusal"
            val icon = obj.optString("stream_icon").takeIf { it.isNotBlank() }
            val url = "${cred.baseUrl}/live/${cred.username}/${cred.password}/$sid.m3u8"
            val entry = MediaEntry(
                id = "live_$sid",
                title = name,
                streamUrl = url,
                posterUrl = icon,
                category = catName,
                kind = if (catName.contains("radyo", ignoreCase = true) || name.contains("radio", ignoreCase = true)) {
                    MediaKind.RADIO
                } else {
                    MediaKind.LIVE
                }
            )
            if (entry.kind == MediaKind.RADIO) radioItems.add(entry) else liveItems.add(entry)
        }

        val movieItems = mutableListOf<MediaEntry>()
        for (i in 0 until vodStreams.length()) {
            val obj = vodStreams.optJSONObject(i) ?: continue
            val sid = obj.optString("stream_id")
            if (sid.isBlank()) continue
            val ext = obj.optString("container_extension", "mp4").ifBlank { "mp4" }
            val name = obj.optString("name", "Film").trim()
            val catId = obj.optString("category_id")
            val catName = vodCats[catId] ?: "Filmler"
            val poster = obj.optString("stream_icon").takeIf { it.isNotBlank() }
            val rating = obj.optString("rating").takeIf { it.isNotBlank() && it != "0" }
            movieItems.add(
                MediaEntry(
                    id = "vod_$sid",
                    title = name,
                    streamUrl = "${cred.baseUrl}/movie/${cred.username}/${cred.password}/$sid.$ext",
                    posterUrl = poster,
                    category = catName,
                    kind = MediaKind.MOVIE,
                    rating = rating,
                    plot = obj.optString("plot").takeIf { it.isNotBlank() },
                    cast = obj.optString("cast").takeIf { it.isNotBlank() },
                    genres = obj.optString("genre").takeIf { it.isNotBlank() }
                )
            )
        }

        val seriesItems = mutableListOf<MediaEntry>()
        for (i in 0 until seriesList.length()) {
            val obj = seriesList.optJSONObject(i) ?: continue
            val seriesId = obj.optString("series_id")
            if (seriesId.isBlank()) continue
            val name = obj.optString("name", "Dizi").trim()
            val catId = obj.optString("category_id")
            val catName = seriesCats[catId] ?: "Diziler"
            val cover = obj.optString("cover").takeIf { it.isNotBlank() }
            val rating = obj.optString("rating").takeIf { it.isNotBlank() && it != "0" }
            val year = obj.optString("releaseDate").take(4).takeIf { it.length == 4 }
            seriesItems.add(
                MediaEntry(
                    id = "series_$seriesId",
                    title = name,
                    streamUrl = "${cred.baseUrl}/series/${cred.username}/${cred.password}/$seriesId.mp4",
                    posterUrl = cover,
                    category = catName,
                    kind = MediaKind.SERIES,
                    rating = rating,
                    year = year,
                    plot = obj.optString("plot").takeIf { it.isNotBlank() },
                    cast = obj.optString("cast").takeIf { it.isNotBlank() },
                    genres = obj.optString("genre").takeIf { it.isNotBlank() }
                )
            )
        }

        if (liveItems.isEmpty() && movieItems.isEmpty() && seriesItems.isEmpty()) {
            val m3uBody = fetchText(buildXtreamM3uUrl(xtreamHost, xtreamUser, xtreamPass))
            val fallback = parseM3u(m3uBody)
            return@withContext LoadedCatalog(
                liveChannels = fallback.filter { it.kind == MediaKind.LIVE },
                movies = fallback.filter { it.kind == MediaKind.MOVIE },
                series = fallback.filter { it.kind == MediaKind.SERIES },
                radios = fallback.filter { it.kind == MediaKind.RADIO }
            )
        }

        LoadedCatalog(
            liveChannels = liveItems,
            movies = movieItems,
            series = seriesItems,
            radios = radioItems
        )
    }

    private fun JSONArray.toCategoryMap(): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (i in 0 until length()) {
            val item: JSONObject = optJSONObject(i) ?: continue
            val id = item.optString("category_id")
            val name = item.optString("category_name").trim()
            if (id.isNotBlank() && name.isNotBlank()) {
                map[id] = name
            }
        }
        return map
    }

    private fun safeJsonArray(url: String): JSONArray {
        return runCatching {
            val raw = fetchText(url).trim()
            if (raw.startsWith("[")) JSONArray(raw) else JSONArray()
        }.getOrDefault(JSONArray())
    }

    private fun fetchText(urlString: String): String {
        return try {
            val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 45_000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Connection", "close")
            }
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("Sunucu yanıtı: HTTP $code")
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: SocketTimeoutException) {
            throw IllegalStateException("Sunucu zaman aşımına uğradı (timeout)")
        }
    }

    fun parseM3u(content: String): List<MediaEntry> {
        val lines = content.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val result = mutableListOf<MediaEntry>()
        var title = "Kanal"
        var group = "Ulusal"
        var logo: String? = null

        val groupRegex = Regex("""group-title=["']([^"']*)["']""", RegexOption.IGNORE_CASE)
        val logoRegex = Regex("""tvg-logo=["']([^"']*)["']""", RegexOption.IGNORE_CASE)

        for (line in lines) {
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                group = groupRegex.find(line)?.groupValues?.get(1)?.trim()?.ifBlank { "Ulusal" } ?: "Ulusal"
                logo = logoRegex.find(line)?.groupValues?.get(1)?.trim()?.ifBlank { null }
                val comma = line.lastIndexOf(',')
                if (comma != -1 && comma + 1 < line.length) {
                    title = line.substring(comma + 1).trim()
                }
            } else if (!line.startsWith("#")) {
                val lowerGroup = group.lowercase()
                val kind = when {
                    lowerGroup.contains("film") || lowerGroup.contains("movie") || lowerGroup.contains("vod") -> MediaKind.MOVIE
                    lowerGroup.contains("dizi") || lowerGroup.contains("series") -> MediaKind.SERIES
                    lowerGroup.contains("radyo") || lowerGroup.contains("radio") -> MediaKind.RADIO
                    else -> MediaKind.LIVE
                }
                result.add(
                    MediaEntry(
                        id = "${result.size}_${line.hashCode()}",
                        title = title,
                        streamUrl = line,
                        posterUrl = logo,
                        category = group,
                        kind = kind
                    )
                )
                title = "Kanal"
                group = "Ulusal"
                logo = null
            }
        }
        return result
    }
}
