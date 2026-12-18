package com.serhat.simpleiptv

data class GridItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val iconRes: Int,
    val type: ItemType,
    val streamUrl: String = "",
    val seriesId: String = "",
    val seasonNum: String = "",
    val posterUrl: String = "",
    val infoText: String = "",
    val customListId: String = ""
)

enum class ItemType {
    CATEGORY_LIVE,
    CATEGORY_VOD,
    CATEGORY_SERIES,
    CATEGORY_FAVORITES,
    CATEGORY_CONTINUE,
    CATEGORY_CUSTOM_LISTS,
    CUSTOM_LIST_FOLDER,
    SERIES_ITEM,
    SEASON_ITEM,
    CHANNEL
}
