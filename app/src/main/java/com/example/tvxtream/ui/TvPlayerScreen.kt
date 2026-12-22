private fun readPropString(obj: Any?, vararg names: String): String? {
    if (obj == null) return null
    val cls = obj.javaClass
    for (name in names) {
        val v = runCatching {
            val m = cls.methods.firstOrNull {
                it.name.equals(name, ignoreCase = true) && it.parameterCount == 0
            }
            if (m != null) {
                m.invoke(obj)
            } else {
                val field = cls.declaredFields.firstOrNull {
                    it.name.replace("_", "").equals(name.replace("_", ""), ignoreCase = true)
                }
                field?.apply { isAccessible = true }?.get(obj)
            }
        }.getOrNull()
        if (v is String && v.isNotBlank()) return v.trim()
        if (v is Number && v.toDouble() != 0.0) return v.toString()
        if (v is List<*>) {
            val first = v.firstOrNull()?.toString()?.trim()
            if (!first.isNullOrBlank()) return first
        }
    }
    return null
}

private suspend fun fetchVodDetailSafe(profile: XtreamProfile, vodId: Int): VodDetailMeta? {
    return runCatching {
        val api = XtreamApi.create(profile.host)
        val method = api.javaClass.methods.firstOrNull {
            it.name.contains("vod", ignoreCase = true) && it.name.contains("info", ignoreCase = true)
        } ?: return null

        val rawRes = when (method.parameterCount) {
            3 -> method.invoke(api, profile.username, profile.password, vodId)
            4 -> method.invoke(api, profile.username, profile.password, "get_vod_info", vodId)
            else -> return null
        } ?: return null

        val unwrapped = runCatching {
            val bodyMethod = rawRes.javaClass.methods.firstOrNull { it.name == "body" && it.parameterCount == 0 }
            bodyMethod?.invoke(rawRes) ?: rawRes
        }.getOrNull() ?: rawRes

        val infoObj = runCatching {
            val m = unwrapped.javaClass.methods.firstOrNull {
                it.name.equals("getInfo", ignoreCase = true) && it.parameterCount == 0
            }
            m?.invoke(unwrapped)
                ?: unwrapped.javaClass.declaredFields
                    .firstOrNull { it.name.equals("info", ignoreCase = true) }
                    ?.apply { isAccessible = true }
                    ?.get(unwrapped)
        }.getOrNull()

        fun pick(vararg keys: String): String? =
            readPropString(infoObj, *keys) ?: readPropString(unwrapped, *keys)

        VodDetailMeta(
            name = pick("getName", "name", "getTitle", "title", "o_name"),
            plot = pick("getPlot", "plot", "getDescription", "description", "overview", "plot_summary"),
            cast = pick("getCast", "cast", "getActors", "actors", "starring"),
            director = pick("getDirector", "director"),
            genre = pick("getGenre", "genre", "categories"),
            releaseDate = pick("getReleaseDate", "releaseDate", "release_date", "getYear", "year"),
            duration = pick("getDuration", "duration", "runtime"),
            rating = pick("getRating", "rating", "getRating5Based", "rating5Based", "tmdb_rating"),
            cover = pick("getMovieImage", "movieImage", "movie_image", "getCover", "cover"),
            backdrop = pick("getBackdropPath", "backdropPath", "backdrop_path", "backdrop")
        )
    }.getOrNull()
}
