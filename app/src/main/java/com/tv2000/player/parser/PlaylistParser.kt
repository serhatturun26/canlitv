    data class VodFullDetail(
        val meta: MediaMetaInfo = MediaMetaInfo(),
        val genre: String? = null,
        val ageRating: String? = null,
        val director: String? = null,
        val cast: String? = null
    )

    data class SeriesFullDetail(
        val meta: MediaMetaInfo = MediaMetaInfo(),
        val genre: String? = null,
        val ageRating: String? = null,
        val director: String? = null,
        val cast: String? = null,
        val episodes: List<SeriesEpisode> = emptyList()
    )

    private fun extractGenre(obj: JSONObject): String? {
        val raw = obj.optString("genre", "").trim()
        return raw.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    private fun extractAgeRating(obj: JSONObject): String? {
        for (key in listOf("mpaa_rating", "age_rating", "rating_mpaa")) {
            val raw = obj.optString(key, "").trim()
            if (raw.isNotEmpty() && !raw.equals("null", ignoreCase = true)) return raw
        }
        return null
    }

    private fun extractDirector(obj: JSONObject): String? {
        val raw = obj.optString("director", "").trim()
        return raw.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    private fun extractCast(obj: JSONObject): String? {
        for (key in listOf("cast", "actors")) {
            val raw = obj.optString(key, "").trim()
            if (raw.isNotEmpty() && !raw.equals("null", ignoreCase = true)) return raw
        }
        return null
    }

    suspend fun loadMovieFullDetail(config: XtreamConfig, vodId: Int): VodFullDetail =
        withContext(Dispatchers.IO) {
            val host = normalizeHost(config.host)
            val user = config.username.trim()
            val pass = config.password.trim()
            val root = fetchJsonObject("$host/player_api.php?username=$user&password=$pass&action=get_vod_info&vod_id=$vodId")
                ?: return@withContext VodFullDetail()

            val info = root.optJSONObject("info") ?: root
            VodFullDetail(
                meta = MediaMetaInfo(
                    releaseYear = extractYear(info) ?: extractYear(root),
                    rating = extractRating(info) ?: extractRating(root),
                    plot = extractPlot(info) ?: extractPlot(root)
                ),
                genre = extractGenre(info) ?: extractGenre(root),
                ageRating = extractAgeRating(info) ?: extractAgeRating(root),
                director = extractDirector(info) ?: extractDirector(root),
                cast = extractCast(info) ?: extractCast(root)
            )
        }

    suspend fun loadSeriesFullDetail(config: XtreamConfig, seriesId: Int): SeriesFullDetail =
        withContext(Dispatchers.IO) {
            val host = normalizeHost(config.host)
            val user = config.username.trim()
            val pass = config.password.trim()
            val root = fetchJsonObject("$host/player_api.php?username=$user&password=$pass&action=get_series_info&series_id=$seriesId")
                ?: return@withContext SeriesFullDetail()

            val info = root.optJSONObject("info") ?: root
            val meta = MediaMetaInfo(
                releaseYear = extractYear(info) ?: extractYear(root),
                rating = extractRating(info) ?: extractRating(root),
                plot = extractPlot(info) ?: extractPlot(root)
            )

            val episodesObj = root.optJSONObject("episodes")
            val episodesList = mutableListOf<SeriesEpisode>()
            if (episodesObj != null) {
                val seasonKeys = episodesObj.keys()
                while (seasonKeys.hasNext()) {
                    val seasonKey = seasonKeys.next()
                    val epArray = episodesObj.optJSONArray(seasonKey) ?: continue
                    for (i in 0 until epArray.length()) {
                        val epObj = epArray.optJSONObject(i) ?: continue
                        val epId = epObj.optString("id", "").trim()
                        if (epId.isEmpty()) continue

                        val ext = epObj.optString("container_extension", "mp4").ifBlank { "mp4" }
                        val seasonNum = epObj.optInt("season", seasonKey.toIntOrNull() ?: 1)
                        val epNum = epObj.optInt("episode_num", i + 1)
                        val rawTitle = epObj.optString("title", "").trim()
                        val displayTitle = if (rawTitle.isNotEmpty()) {
                            "S${seasonNum}E${epNum} - $rawTitle"
                        } else {
                            "Sezon $seasonNum • Bölüm $epNum"
                        }

                        episodesList.add(
                            SeriesEpisode(
                                id = epId,
                                title = displayTitle,
                                season = seasonNum,
                                episodeNum = epNum,
                                streamUrl = "$host/series/$user/$pass/$epId.$ext"
                            )
                        )
                    }
                }
            }

            SeriesFullDetail(
                meta = meta,
                genre = extractGenre(info) ?: extractGenre(root),
                ageRating = extractAgeRating(info) ?: extractAgeRating(root),
                director = extractDirector(info) ?: extractDirector(root),
                cast = extractCast(info) ?: extractCast(root),
                episodes = episodesList.sortedWith(compareBy({ it.season }, { it.episodeNum }))
            )
        }
