package com.tv2000.player.parser

import com.tv2000.player.model.TvChannel
import com.tv2000.player.model.XtreamConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

object PlaylistParser {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /**
     * Doğrudan tek bir .m3u8 / stream URL'si veya uzak .m3u / .m3u8 listesi yükler.
     */
    suspend fun loadFromM3uOrStreamUrl(rawUrl: String): List<TvChannel> = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        // Eğer kullanıcı doğrudan canlı yayın linki girdiyse (ör. .../playlist.m3u8)
        if (!trimmed.endsWith(".m3u", ignoreCase = true) && !trimmed.contains("get.php")) {
            return@withContext listOf(
                TvChannel(
                    id = "direct_1",
                    name = "Canlı Yayın (.m3u8)",
                    group = "Doğrudan Bağlantı",
                    streamUrl = trimmed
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
        val lines = content.lines().map { it.trim() }.filter { it.isNotEmpty() }

        var pendingName = "İsimsiz Kanal"
        var pendingGroup = "Genel"
        var pendingLogo: String? = null
        var index = 1

        for (line in lines) {
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                pendingName = line.substringAfterLast(",", "Kanal $index").trim()

                val groupMatch = Regex("""group-title="([^"]*)"""").find(line)
                pendingGroup = groupMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "Genel"

                val logoMatch = Regex("""tvg-logo="([^"]*)"""").find(line)
                pendingLogo = logoMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            } else if (!line.startsWith("#")) {
                channels.add(
                    TvChannel(
                        id = "m3u_$index",
                        name = pendingName,
                        group = pendingGroup,
                        streamUrl = line,
                        logoUrl = pendingLogo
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

    /**
     * Xtream Codes API üzerinden canlı kanalları (get_live_streams) çeker
     * ve oynatılabilir .m3u8 / ts yayın URL'lerini üretir.
     */
    suspend fun loadFromXtream(config: XtreamConfig): List<TvChannel> = withContext(Dispatchers.IO) {
        val baseHost = config.host.trim().removeSuffix("/")
        val normalizedHost = if (baseHost.startsWith("http://") || baseHost.startsWith("https://")) {
            baseHost
        } else {
            "http://$baseHost"
        }

        val user = config.username.trim()
        val pass = config.password.trim()

        val apiUrl = "$normalizedHost/player_api.php?username=$user&password=$pass&action=get_live_streams"
        val request = Request.Builder()
            .url(apiUrl)
            .header("User-Agent", "2000TV-Player/1.0")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("Xtream bağlantısı başarısız: HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            val array = JSONArray(body)
            val list = mutableListOf<TvChannel>()

            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val streamId = obj.optInt("stream_id", -1)
                if (streamId <= 0) continue

                val name = obj.optString("name", "Kanal $streamId")
                val catId = obj.optString("category_id", "Canlı TV")
                val icon = obj.optString("stream_icon", "").takeIf { it.isNotBlank() }

                // HLS (.m3u8) yayın bağlantısı
                val streamUrl = "$normalizedHost/live/$user/$pass/$streamId.m3u8"

                list.add(
                    TvChannel(
                        id = "xt_$streamId",
                        name = name,
                        group = "Kategori #$catId",
                        streamUrl = streamUrl,
                        logoUrl = icon
                    )
                )
            }
            list
        }
    }
}
