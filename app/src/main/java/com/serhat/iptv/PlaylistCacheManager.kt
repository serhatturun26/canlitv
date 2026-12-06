package com.serhat.iptv

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CachedPlaylistBundle(
    val server: String,
    val username: String,
    val password: String,
    val liveChannels: List<Channel>,
    val movieChannels: List<Channel>,
    val allSeries: List<SeriesItem>,
    val vodCategories: List<MediaCategory>,
    val seriesCategories: List<MediaCategory>
)

object PlaylistCacheManager {

    private const val CACHE_FILE_NAME = "fast_iptv_cache_v1.json"

    private fun cacheFile(context: Context): File {
        return File(context.filesDir, CACHE_FILE_NAME)
    }

    suspend fun saveXtreamBundle(context: Context, bundle: CachedPlaylistBundle) =
        withContext(Dispatchers.IO) {
            try {
                val root = JSONObject().apply {
                    put("server", bundle.server)
                    put("username", bundle.username)
                    put("password", bundle.password)
                    put("live", channelsToJson(bundle.liveChannels))
                    put("movies", channelsToJson(bundle.movieChannels))
                    put("series", seriesToJson(bundle.allSeries))
                    put("vod_cats", categoriesToJson(bundle.vodCategories))
                    put("series_cats", categoriesToJson(bundle.seriesCategories))
                }
                cacheFile(context).writeText(root.toString(), Charsets.UTF_8)
            } catch (_: Exception) {
            }
        }

    suspend fun loadXtreamBundle(context: Context): CachedPlaylistBundle? =
        withContext(Dispatchers.IO) {
            try {
                val file = cacheFile(context)
                if (!file.exists() || file.length() == 0L) return@withContext null

                val root = JSONObject(file.readText(Charsets.UTF_8))
                val server = root.optString("server", "")
                val username = root.optString("username", "")
                val password = root.optString("password", "")
                if (server.isBlank() || username.isBlank() || password.isBlank()) {
                    return@withContext null
                }

                CachedPlaylistBundle(
                    server = server,
                    username = username,
                    password = password,
                    liveChannels = jsonToChannels(root.optJSONArray("live")),
                    movieChannels = jsonToChannels(root.optJSONArray("movies")),
                    allSeries = jsonToSeries(root.optJSONArray("series")),
                    vodCategories = jsonToCategories(root.optJSONArray("vod_cats")),
                    seriesCategories = jsonToCategories(root.optJSONArray("series_cats"))
                )
            } catch (_: Exception) {
                null
            }
        }

    private fun channelsToJson(list: List<Channel>): JSONArray {
        val arr = JSONArray()
        for (ch in list) {
            arr.put(JSONObject().apply {
                put("num", ch.num)
                put("name", ch.name)
                put("streamUrl", ch.streamUrl)
                put("iconUrl", ch.iconUrl)
                put("plot", ch.plot)
                put("metaInfo", ch.metaInfo)
                put("categoryId", ch.categoryId)
            })
        }
        return arr
    }

    private fun jsonToChannels(arr: JSONArray?): List<Channel> {
        if (arr == null) return emptyList()
        val list = ArrayList<Channel>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            list.add(
                Channel(
                    num = obj.optInt("num", i + 1),
                    name = obj.optString("name", ""),
                    streamUrl = obj.optString("streamUrl", ""),
                    iconUrl = obj.optString("iconUrl", ""),
                    plot = obj.optString("plot", ""),
                    metaInfo = obj.optString("metaInfo", ""),
                    categoryId = obj.optString("categoryId", "")
                )
            )
        }
        return list
    }

    private fun seriesToJson(list: List<SeriesItem>): JSONArray {
        val arr = JSONArray()
        for (s in list) {
            arr.put(JSONObject().apply {
                put("seriesId", s.seriesId)
                put("name", s.name)
                put("coverUrl", s.coverUrl)
                put("plot", s.plot)
                put("metaInfo", s.metaInfo)
                put("categoryId", s.categoryId)
            })
        }
        return arr
    }

    private fun jsonToSeries(arr: JSONArray?): List<SeriesItem> {
        if (arr == null) return emptyList()
        val list = ArrayList<SeriesItem>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            list.add(
                SeriesItem(
                    seriesId = obj.optInt("seriesId", 0),
                    name = obj.optString("name", ""),
                    coverUrl = obj.optString("coverUrl", ""),
                    plot = obj.optString("plot", ""),
                    metaInfo = obj.optString("metaInfo", ""),
                    categoryId = obj.optString("categoryId", "")
                )
            )
        }
        return list
    }

    private fun categoriesToJson(list: List<MediaCategory>): JSONArray {
        val arr = JSONArray()
        for (c in list) {
            arr.put(JSONObject().apply {
                put("categoryId", c.categoryId)
                put("categoryName", c.categoryName)
            })
        }
        return arr
    }

    private fun jsonToCategories(arr: JSONArray?): List<MediaCategory> {
        if (arr == null) return emptyList()
        val list = ArrayList<MediaCategory>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("categoryId", "")
            val name = obj.optString("categoryName", "")
            if (id.isNotBlank()) {
                list.add(MediaCategory(id, name))
            }
        }
        return list
    }
}
