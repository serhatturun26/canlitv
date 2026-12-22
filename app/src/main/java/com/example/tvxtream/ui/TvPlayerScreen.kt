private fun jsonToDisplayText(el: com.google.gson.JsonElement?): String? {
    if (el == null || el.isJsonNull) return null
    return when {
        el.isJsonPrimitive -> el.asString.trim().takeIf { it.isNotEmpty() }
        el.isJsonArray -> el.asJsonArray
            .mapNotNull { item ->
                when {
                    item.isJsonNull -> null
                    item.isJsonPrimitive -> item.asString.trim().takeIf { it.isNotEmpty() }
                    item.isJsonObject -> {
                        val obj = item.asJsonObject
                        listOf("name", "actor", "title")
                            .firstNotNullOfOrNull { k ->
                                obj.get(k)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.trim()
                            }
                    }
                    else -> null
                }
            }
            .distinct()
            .joinToString(", ")
            .takeIf { it.isNotEmpty() }
        el.isJsonObject -> {
            val obj = el.asJsonObject
            listOf("actors", "cast", "starring", "name")
                .mapNotNull { k -> jsonToDisplayText(obj.get(k)) }
                .distinct()
                .joinToString(", ")
                .takeIf { it.isNotEmpty() }
        }
        else -> null
    }
}

private suspend fun fetchVodDetailSafe(profile: XtreamProfile, vodId: Int): VodDetailMeta? {
    return runCatching {
        val res = XtreamApi.create(profile.host)
            .getVodInfo(profile.username, profile.password, vodId = vodId)
        val info = res.info
        val movieData = res.movieData

        val castStr = jsonToDisplayText(info?.cast)
            ?: jsonToDisplayText(movieData?.get("cast"))
        val actorsStr = jsonToDisplayText(info?.actors)
            ?: jsonToDisplayText(info?.starring)
            ?: jsonToDisplayText(movieData?.get("actors"))
            ?: jsonToDisplayText(movieData?.get("starring"))

        val mergedActors = listOfNotNull(actorsStr, castStr)
            .flatMap { it.split(",", "/", ";") }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(", ")
            .ifBlank { null }

        VodDetailMeta(
            name = info?.name ?: jsonToDisplayText(movieData?.get("name")),
            plot = info?.plot ?: info?.description ?: jsonToDisplayText(movieData?.get("plot")),
            cast = castStr,
            actors = mergedActors,
            director = jsonToDisplayText(info?.director) ?: jsonToDisplayText(movieData?.get("director")),
            genre = jsonToDisplayText(info?.genre) ?: jsonToDisplayText(movieData?.get("genre")),
            releaseDate = info?.releaseDate ?: jsonToDisplayText(movieData?.get("release_date")),
            duration = info?.duration ?: jsonToDisplayText(movieData?.get("duration")),
            rating = jsonToDisplayText(info?.rating) ?: jsonToDisplayText(movieData?.get("rating")),
            cover = info?.movieImage ?: info?.cover ?: jsonToDisplayText(movieData?.get("stream_icon")),
            backdrop = info?.backdropPath?.firstOrNull()
        )
    }.getOrNull()
}
