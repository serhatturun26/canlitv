package com.serhat.simpleiptv

data class GridItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val iconRes: Int,
    val type: ItemType,
    val streamUrl: String = ""
)

enum class ItemType {
    CATEGORY_LIVE,
    CATEGORY_VOD,
    CATEGORY_SERIES,
    ADD_XTREAM,
    ADD_M3U,
    CHANNEL
}
