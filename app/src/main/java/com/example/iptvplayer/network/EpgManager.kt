package com.example.iptvplayer.network

import android.util.Xml
import com.example.iptvplayer.model.EpgProgram
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale

class EpgManager {

    suspend fun fetchCurrentPrograms(xmltvUrl: String): Map<String, EpgProgram> =
        withContext(Dispatchers.IO) {
            val programsByChannel = mutableMapOf<String, MutableList<EpgProgram>>()
            val conn = (URL(xmltvUrl.trim()).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", "IPTVPlayer/1.0")
            }

            conn.inputStream.use { stream ->
                parseXmltv(stream, programsByChannel)
            }

            val now = System.currentTimeMillis()
            val currentMap = mutableMapOf<String, EpgProgram>()

            for ((channelId, list) in programsByChannel) {
                val active = list.firstOrNull { now in it.startMillis..it.stopMillis }
                    ?: list.minByOrNull { kotlin.math.abs(it.startMillis - now) }
                if (active != null) {
                    currentMap[channelId] = active
                }
            }
            currentMap
        }

    private fun parseXmltv(
        inputStream: InputStream,
        outMap: MutableMap<String, MutableList<EpgProgram>>
    ) {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(inputStream, null)

        var eventType = parser.eventType
        var currentChannel: String? = null
        var startMillis: Long? = null
        var stopMillis: Long? = null
        var titleText: String? = null
        var inProgramme = false

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "programme" -> {
                            inProgramme = true
                            currentChannel = parser.getAttributeValue(null, "channel")?.trim()
                            startMillis = parseXmltvTime(parser.getAttributeValue(null, "start"))
                            stopMillis = parseXmltvTime(parser.getAttributeValue(null, "stop"))
                            titleText = null
                        }
                        "title" -> {
                            if (inProgramme && titleText == null) {
                                titleText = parser.nextText()?.trim()
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "programme") {
                        val ch = currentChannel
                        val st = startMillis
                        val sp = stopMillis
                        val ti = titleText
                        if (!ch.isNullOrBlank() && st != null && sp != null && !ti.isNullOrBlank()) {
                            outMap.getOrPut(ch) { mutableListOf() }.add(
                                EpgProgram(
                                    channelId = ch,
                                    title = ti,
                                    startMillis = st,
                                    stopMillis = sp
                                )
                            )
                        }
                        inProgramme = false
                        currentChannel = null
                        startMillis = null
                        stopMillis = null
                        titleText = null
                    }
                }
            }
            eventType = parser.next()
        }
    }

    private fun parseXmltvTime(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
        val formats = listOf(
            SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US),
            SimpleDateFormat("yyyyMMddHHmmssZ", Locale.US),
            SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
        )
        for (fmt in formats) {
            try {
                return fmt.parse(cleaned)?.time
            } catch (_: Exception) {
            }
        }
        return null
    }
}
