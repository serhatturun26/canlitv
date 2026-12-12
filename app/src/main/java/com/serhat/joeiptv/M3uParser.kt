package com.serhat.joeiptv

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader

object M3uParser {

    fun loadTurkishChannels(context: Context): List<Channel> {
        val sources = listOf(
            "tr.m3u" to "TR",
            "tr_onetv.m3u" to "OneTV",
            "tr_gem.m3u" to "GEM"
        )
        val allChannels = mutableListOf<Channel>()
        val seenUrls = HashSet<String>()

        for ((fileName, sourceLabel) in sources) {
            val parsed = parseAsset(context, fileName, sourceLabel)
            for (ch in parsed) {
                if (seenUrls.add(ch.url)) {
                    allChannels.add(ch)
                }
            }
        }
        return allChannels
    }

    private fun parseAsset(context: Context, fileName: String, sourceLabel: String): List<Channel> {
        val list = mutableListOf<Channel>()
        try {
            context.assets.open(fileName).use { inputStream ->
                BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { reader ->
                    var currentName: String? = null
                    var currentTvgId = ""

                    reader.forEachLine { rawLine ->
                        val line = rawLine.trim()
                        if (line.startsWith("#EXTINF:")) {
                            currentTvgId = extractAttribute(line, "tvg-id")
                            val commaIndex = line.lastIndexOf(',')
                            currentName = if (commaIndex != -1 && commaIndex + 1 < line.length) {
                                line.substring(commaIndex + 1).trim()
                            } else {
                                "Bilinmeyen Kanal"
                            }
                        } else if (line.isNotEmpty() && !line.startsWith("#") && currentName != null) {
                            list.add(
                                Channel(
                                    name = currentName!!,
                                    url = line,
                                    tvgId = currentTvgId.ifEmpty { sourceLabel },
                                    source = sourceLabel
                                )
                            )
                            currentName = null
                            currentTvgId = ""
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    private fun extractAttribute(extInfLine: String, attr: String): String {
        val key = "$attr=\""
        val start = extInfLine.indexOf(key)
        if (start == -1) return ""
        val valueStart = start + key.length
        val end = extInfLine.indexOf('"', valueStart)
        return if (end != -1) extInfLine.substring(valueStart, end) else ""
    }
}
