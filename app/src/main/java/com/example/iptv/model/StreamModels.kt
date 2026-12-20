package com.example.iptv.model

data class StreamItem(
    val name: String,
    val group: String,
    val url: String,
    val logo: String = ""
)

enum class PlayerQualityMode {
    LITE,
    QUALITY
}
