    private val detailActivityLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val data = result.data ?: return@registerForActivityResult
            val seriesId = data.getStringExtra("EXTRA_SERIES_ID").orEmpty()
            val seriesName = data.getStringExtra("EXTRA_TITLE").orEmpty()
            val coverUrl = data.getStringExtra("EXTRA_COVER_URL").orEmpty()
            val plot = data.getStringExtra("EXTRA_PLOT").orEmpty()
            val meta = data.getStringExtra("EXTRA_META").orEmpty()
            val categoryId = data.getStringExtra("EXTRA_CATEGORY_ID").orEmpty()

            if (seriesId.isNotBlank() || seriesName.isNotBlank()) {
                val targetSeries = allSeries.firstOrNull { it.seriesId == seriesId } ?: SeriesItem(
                    seriesId = seriesId,
                    name = seriesName,
                    coverUrl = coverUrl,
                    plot = plot,
                    metaInfo = meta,
                    categoryId = categoryId
                )
                selectedSeriesItem = targetSeries
                loadEpisodesForSeries(targetSeries)
            } else {
                focusListSoon()
            }
        } else {
            focusListSoon()
        }
    }
