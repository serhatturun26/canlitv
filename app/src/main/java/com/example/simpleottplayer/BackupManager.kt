package com.example.simpleottplayer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object BackupManager {

    private const val BACKUP_FILE_NAME = "ott_player_backup.json"

    fun exportBackup(
        context: Context,
        channels: List<ChannelItem>,
        favorites: Set<String>
    ): Result<File> = runCatching {
        val root = JSONObject().apply {
            put("version", 1)
            put("exportedAtMillis", System.currentTimeMillis())

            val favArray = JSONArray()
            favorites.forEach { favArray.put(it) }
            put("favorites", favArray)

            val channelArray = JSONArray()
            channels.forEach { ch ->
                val obj = JSONObject().apply {
                    put("name", ch.name)
                    put("streamUrl", ch.streamUrl)
                    put("group", ch.group)
                    put("isFavorite", ch.isFavorite || favorites.contains(ch.streamUrl))
                }
                channelArray.put(obj)
            }
            put("channels", channelArray)
        }

        val targetFile = File(context.filesDir, BACKUP_FILE_NAME)
        targetFile.writeText(root.toString(2), Charsets.UTF_8)
        targetFile
    }

    fun importBackup(context: Context): Result<BackupData> = runCatching {
        val file = File(context.filesDir, BACKUP_FILE_NAME)
        require(file.exists()) { "Yedek dosyası bulunamadı." }

        val rawJson = file.readText(Charsets.UTF_8)
        val root = JSONObject(rawJson)

        val restoredFavorites = mutableSetOf<String>()
        val favArray = root.optJSONArray("favorites") ?: JSONArray()
        for (i in 0 until favArray.length()) {
            val url = favArray.optString(i, "").trim()
            if (url.isNotEmpty()) restoredFavorites.add(url)
        }

        val restoredChannels = mutableListOf<ChannelItem>()
        val channelArray = root.optJSONArray("channels") ?: JSONArray()
        for (i in 0 until channelArray.length()) {
            val obj = channelArray.optJSONObject(i) ?: continue
            val name = obj.optString("name", "İsimsiz Kanal").ifBlank { "İsimsiz Kanal" }
            val streamUrl = obj.optString("streamUrl", "").trim()
            if (streamUrl.isEmpty()) continue
            val group = obj.optString("group", "Genel").ifBlank { "Genel" }
            val isFav = obj.optBoolean("isFavorite", false) || restoredFavorites.contains(streamUrl)
            if (isFav) restoredFavorites.add(streamUrl)

            restoredChannels.add(
                ChannelItem(
                    name = name,
                    streamUrl = streamUrl,
                    group = group,
                    isFavorite = isFav
                )
            )
        }

        BackupData(
            channels = restoredChannels,
            favorites = restoredFavorites
        )
    }

    data class BackupData(
        val channels: List<ChannelItem>,
        val favorites: Set<String>
    )
}
