package com.example.tvxtream.data

import com.google.gson.annotations.SerializedName

data class XtreamCategory(
    @SerializedName("category_id") val categoryId: String,
    @SerializedName("category_name") val categoryName: String
)

data class LiveStreamItem(
    @SerializedName("stream_id") val streamId: Int,
    @SerializedName("name") val name: String,
    @SerializedName("category_id") val categoryId: String?
)

data class VodStreamItem(
    @SerializedName("stream_id") val streamId: Int,
    @SerializedName("name") val name: String,
    @SerializedName("container_extension") val containerExtension: String?
)

data class SeriesItem(
    @SerializedName("series_id") val seriesId: Int,
    @SerializedName("name") val name: String
)
