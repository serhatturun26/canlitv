package com.example.simpleottplayer

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class EpgProgram(
    val channelId: String,
    val title: String,
    val description: String,
    val startTimeMillis: Long,
    val stopTimeMillis: Long
)

object EpgParser {

    // XMLTV tarih formatları genellikle "yyyyMMddHHmmss Z" veya "yyyyMMddHHmmss" şeklindedir
    private val formatterWithZone = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
    private val formatterPlain = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)

    fun parseXmltv(xmlContent: String): Map<String, List<EpgProgram>> {
        val grouped = mutableMapOf<String, MutableList<EpgProgram>>()
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
        }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xmlContent))

        var eventType = parser.eventType
        var inProgramme = false
        var currentChannelId = ""
        var currentStart = 0L
        var currentStop = 0L
        var currentTitle = ""
        var currentDesc = ""
        var currentTag: String? = null

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name
                    if (currentTag.equals("programme", ignoreCase = true)) {
                        inProgramme = true
                        currentChannelId = parser.getAttributeValue(null, "channel").orEmpty().trim()
                        currentStart = parseXmltvDate(parser.getAttributeValue(null, "start"))
                        currentStop = parseXmltvDate(parser.getAttributeValue(null, "stop"))
                        currentTitle = ""
                        currentDesc = ""
                    }
                }

                XmlPullParser.TEXT -> {
                    if (inProgramme && currentTag != null) {
                        val text = parser.text.trim()
                        if (text.isNotEmpty()) {
                            when (currentTag.lowercase(Locale.US)) {
                                "title" -> if (currentTitle.isEmpty()) currentTitle = text
                                "desc" -> if (currentDesc.isEmpty()) currentDesc = text
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    if (inProgramme && parser.name.equals("programme", ignoreCase = true)) {
                        if (currentChannelId.isNotEmpty() && currentTitle.isNotEmpty()) {
                            val program = EpgProgram(
                                channelId = currentChannelId,
                                title = currentTitle,
                                description = currentDesc,
                                startTimeMillis = currentStart,
                                stopTimeMillis = currentStop
                            )
                            grouped.getOrPut(currentChannelId) { mutableListOf() }.add(program)
                        }
                        inProgramme = false
                    }
                    currentTag = null
                }
            }
            eventType = parser.next()
        }

        grouped.values.forEach { list ->
            list.sortBy { it.startTimeMillis }
        }
        return grouped
    }

    fun getCurrentProgram(programs: List<EpgProgram>?, nowMillis: Long = System.currentTimeMillis()): EpgProgram? {
        if (programs.isNullOrEmpty()) return null
        return programs.firstOrNull { nowMillis in it.startTimeMillis..it.stopTimeMillis }
    }

    private fun parseXmltvDate(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val cleaned = raw.trim()
        return try {
            (formatterWithZone.parse(cleaned) ?: Date(0L)).time
        } catch (_: Exception) {
            try {
                val shortPart = cleaned.take(14)
                (formatterPlain.parse(shortPart) ?: Date(0L)).time
            } catch (_: Exception) {
                0L
            }
        }
    }
}
