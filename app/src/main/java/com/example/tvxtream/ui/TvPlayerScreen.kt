val backdropUrl = meta?.backdropPath?.firstOrNull()?.takeIf { it.isNotBlank() }
    ?: meta?.cover?.takeIf { it.isNotBlank() }
    ?: activeSerie.cover

item {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .background(Color(0xFF232323))
    ) {
        if (!backdropUrl.isNullOrBlank()) {
            AsyncImage(
                model = backdropUrl,
                contentDescription = activeSerie.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            colors = listOf(
                                Color(0x66000000),
                                Color(0xCC2B2B2B),
                                Color(0xFF2B2B2B)
                            )
                        )
                    )
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                expandedSeasonKey = null
                selectedSeries = null
                selectedSeriesMeta = null
            }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { favorites = storage.toggleFavorite(favKey) }) {
                if (favorites.contains(favKey)) {
                    Icon(Icons.Default.Star, null, tint = AccentGold)
                } else {
                    Text("☆", color = Color.White, style = MaterialTheme.typography.titleLarge)
                }
            }
            IconButton(onClick = { openSeries(activeSerie) }) {
                Icon(Icons.Default.Refresh, null, tint = Color.White)
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                meta?.name ?: activeSerie.name,
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Normal
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(5) { idx ->
                    Text(
                        if (idx < ratingStars) "★" else "☆",
                        color = Color(0xFF60A5FA),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}
