package com.tv2000.player.model

data class TvChannel(
    val id: String,
    val name: String,
    val group: String = "Genel",
    val streamUrl: String,
    val logoUrl: String? = null
)

data class XtreamConfig(
    val host: String,
    val username: String,
    val password: String
)
