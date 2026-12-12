package com.example.simpleottplayer

object M3uParser {

    private val groupRegex = Regex("""group-title="([^"]*)"""")

    fun parse(content: String): List<ChannelItem> {
        val result = mutableListOf<ChannelItem>()
        var currentName: String? = null
        var currentGroup = "Genel"

        content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { line ->
                when {
                    line.startsWith("#EXTINF", ignoreCase = true) -> {
                        currentGroup = groupRegex.find(line)?.groupValues?.getOrNull(1)
                            ?.takeIf { it.isNotBlank() }
                            ?: "Genel"

                        // Virgül sonrasındaki metin genellikle kanal adıdır
                        val commaIndex = line.lastIndexOf(',')
                        currentName = if (commaIndex != -1 && commaIndex + 1 < line.length) {
                            line.substring(commaIndex + 1).trim().ifBlank { "İsimsiz Kanal" }
                        } else {
                            "İsimsiz Kanal"
                        }
                    }

                    !line.startsWith("#") -> {
                        val name = currentName ?: "İsimsiz Kanal"
                        result.add(
                            ChannelItem(
                                name = name,
                                streamUrl = line,
                                group = currentGroup
                            )
                        )
                        currentName = null
                        currentGroup = "Genel"
                    }
                }
            }

        return result
    }
}
