package com.example.tvxtream.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.util.Base64
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.tvxtream.data.*
import com.example.tvxtream.network.XtreamApi
import kotlinx.coroutines.launch
import java.nio.charset.StandardCharsets
import java.util.UUID

private enum class MainTab(val title: String) {
    LIVE("Canlı TV"),
    VOD("Filmler"),
    SERIES("Diziler"),
    HISTORY("Son İzlenen"),
    PROFILES("Hesaplar")
}

private fun normalizeHostInput(raw: String): String {
    val trimmed = raw.trim()
    val lastHttpIndex = maxOf(trimmed.lastIndexOf("http://"), trimmed.lastIndexOf("https://"))
    val candidate = if (lastHttpIndex > 0) trimmed.substring(lastHttpIndex) else trimmed
    return if (candidate.startsWith("http://") || candidate.startsWith("https://")) {
        candidate.removeSuffix("/")
    } else {
        "http://${candidate.removeSuffix("/")}"
    }
}

private fun decodeEpgTitle(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    return runCatching {
        val decoded = Base64.decode(raw, Base64.DEFAULT)
        val text = String(decoded, StandardCharsets.UTF_8).trim()
        if (text.isNotEmpty() && text.all { it.code >= 32 || it == '\n' }) text else raw
    }.getOrDefault(raw)
}

@Composable
fun TvPlayerScreen() {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val storage = remember { ProfileStorage(context) }

    var profiles by remember { mutableStateOf(storage.loadProfiles()) }
    var activeId by remember { mutableStateOf(storage.loadActiveProfileId()) }
    val activeProfile = profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()

    var profileTitle by remember { mutableStateOf(activeProfile?.title ?: "Ana Hesap") }
    var host by remember { mutableStateOf(activeProfile?.host ?: "") }
    var username by remember { mutableStateOf(activeProfile?.username ?: "") }
    var password by remember { mutableStateOf(activeProfile?.password ?: "") }

    var preferTs by remember { mutableStateOf(storage.loadPreferTs()) }
    var favorites by remember { mutableStateOf(storage.loadFavorites()) }
    var history by remember { mutableStateOf(storage.loadHistory()) }

    var selectedTab by remember { mutableStateOf(MainTab.LIVE) }
    var searchQuery by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Hesap seçin veya girip Bağlan'a basın") }
    var isLoading by remember { mutableStateOf(false) }

    var liveCategories by remember { mutableStateOf<List<XtreamCategory>>(emptyList()) }
    var selectedLiveCat by remember { mutableStateOf<String?>(null) }
    var liveStreams by remember { mutableStateOf<List<LiveStreamItem>>(emptyList()) }
    var currentLiveIndex by remember { mutableStateOf(-1) }
    var epgText by remember { mutableStateOf<String?>(null) }

    var vodCategories by remember { mutableStateOf<List<XtreamCategory>>(emptyList()) }
    var selectedVodCat by remember { mutableStateOf<String?>(null) }
    var vodStreams by remember { mutableStateOf<List<VodStreamItem>>(emptyList()) }

    var seriesCategories by remember { mutableStateOf<List<XtreamCategory>>(emptyList()) }
    var selectedSeriesCat by remember { mutableStateOf<String?>(null) }
    var seriesList by remember { mutableStateOf<List<SeriesItem>>(emptyList()) }

    var selectedSeries by remember { mutableStateOf<SeriesItem?>(null) }
    var seriesSeasons by remember { mutableStateOf<List<Pair<String, List<SeriesEpisode>>>>(emptyList()) }
    var selectedSeason by remember { mutableStateOf<String?>(null) }
    var loadingEpisodes by remember { mutableStateOf(false) }

    var nowPlayingTitle by remember { mutableStateOf("Yayın seçilmedi") }
    var currentUrl by remember { mutableStateOf<String?>(null) }
    var fallbackUrl by remember { mutableStateOf<String?>(null) }
    var isFullscreen by remember { mutableStateOf(false) }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val alt = fallbackUrl
                if (alt != null && alt != currentUrl) {
                    fallbackUrl = null
                    currentUrl = alt
                    status = "Alternatif akış deneniyor..."
                } else {
                    status = "Oynatma hatası: ${error.errorCodeName}"
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    LaunchedEffect(isFullscreen) {
        activity?.requestedOrientation = if (isFullscreen) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    BackHandler(enabled = isFullscreen) {
        isFullscreen = false
    }

    BackHandler(enabled = !isFullscreen && selectedTab == MainTab.SERIES && selectedSeries != null) {
        selectedSeries = null
        seriesSeasons = emptyList()
        selectedSeason = null
    }

    LaunchedEffect(currentUrl) {
        val url = currentUrl ?: return@LaunchedEffect
        exoPlayer.setMediaItem(MediaItem.fromUri(url))
        exoPlayer.prepare()
        exoPlayer.play()
    }

    fun applyProfile(profile: XtreamProfile) {
        activeId = profile.id
        storage.saveActiveProfileId(profile.id)
        profileTitle = profile.title
        host = profile.host
        username = profile.username
        password = profile.password
        liveCategories = emptyList()
        liveStreams = emptyList()
        vodCategories = emptyList()
        vodStreams = emptyList()
        seriesCategories = emptyList()
        seriesList = emptyList()
        selectedSeries = null
        seriesSeasons = emptyList()
        selectedSeason = null
        selectedLiveCat = null
        selectedVodCat = null
        selectedSeriesCat = null
        currentLiveIndex = -1
    }

    fun loadAllCatalog(cleanHost: String, cleanUser: String, cleanPass: String) {
        scope.launch {
            isLoading = true
            status = "Katalog yükleniyor..."
            runCatching {
                val api = XtreamApi.create(cleanHost)
                liveCategories = api.getLiveCategories(cleanUser, cleanPass)
                liveStreams = api.getLiveStreams(cleanUser, cleanPass)
                vodCategories = api.getVodCategories(cleanUser, cleanPass)
                vodStreams = api.getVodStreams(cleanUser, cleanPass)
                seriesCategories = api.getSeriesCategories(cleanUser, cleanPass)
                seriesList = api.getSeries(cleanUser, cleanPass)
                status = "Canlı: ${liveStreams.size} · Film: ${vodStreams.size} · Dizi: ${seriesList.size}"
            }.onFailure { e ->
                status = "Bağlantı hatası: ${e.localizedMessage ?: "Sunucuya ulaşılamadı"}"
            }
            isLoading = false
        }
    }

    fun fetchEpgForLive(streamId: Int) {
        val cleanHost = normalizeHostInput(host)
        val u = username.trim()
        val p = password.trim()
        if (cleanHost.isBlank() || u.isBlank() || p.isBlank()) return
        scope.launch {
            runCatching {
                val res = XtreamApi.create(cleanHost).getShortEpg(u, p, streamId = streamId, limit = 1)
                val first = res.listings.firstOrNull()
                val title = decodeEpgTitle(first?.title)
                epgText = if (!title.isNullOrBlank()) {
                    val range = listOfNotNull(first?.start, first?.end).joinToString(" - ")
                    if (range.isNotBlank()) "Şimdi: $title ($range)" else "Şimdi: $title"
                } else {
                    null
                }
            }.onFailure {
                epgText = null
            }
        }
    }

    fun playLive(item: LiveStreamItem, index: Int? = null) {
        val cleanHost = normalizeHostInput(host)
        val u = username.trim()
        val p = password.trim()
        val primaryExt = if (preferTs) "ts" else "m3u8"
        val secondaryExt = if (preferTs) "m3u8" else "ts"
        val primaryUrl = "$cleanHost/live/$u/$p/${item.streamId}.$primaryExt"
        val secondaryUrl = "$cleanHost/live/$u/$p/${item.streamId}.$secondaryExt"

        currentLiveIndex = index ?: liveStreams.indexOfFirst { it.streamId == item.streamId }
        nowPlayingTitle = item.name
        epgText = null
        fallbackUrl = secondaryUrl
        currentUrl = primaryUrl
        status = "Açılıyor: ${item.name}"
        history = storage.pushHistory(
            WatchHistoryItem(
                id = "live_${item.streamId}",
                title = item.name,
                subtitle = if (preferTs) "Canlı · TS" else "Canlı · HLS",
                url = primaryUrl,
                fallbackUrl = secondaryUrl,
                isLive = true,
                streamId = item.streamId
            )
        )
        fetchEpgForLive(item.streamId)
    }

    fun stepLiveChannel(delta: Int) {
        if (liveStreams.isEmpty()) return
        val base = if (currentLiveIndex >= 0) currentLiveIndex else 0
        val nextIndex = (base + delta + liveStreams.size) % liveStreams.size
        playLive(liveStreams[nextIndex], nextIndex)
    }

    fun playVod(item: VodStreamItem) {
        val cleanHost = normalizeHostInput(host)
        val u = username.trim()
        val p = password.trim()
        val ext = item.containerExtension?.ifBlank { "mp4" } ?: "mp4"
        val url = "$cleanHost/movie/$u/$p/${item.streamId}.$ext"
        nowPlayingTitle = item.name
        epgText = null
        fallbackUrl = null
        currentUrl = url
        status = "Film açılıyor: ${item.name}"
        history = storage.pushHistory(
            WatchHistoryItem(
                id = "vod_${item.streamId}",
                title = item.name,
                subtitle = "Film · ${ext.uppercase()}",
                url = url
            )
        )
    }

    fun openSeriesEpisodes(serie: SeriesItem) {
        val cleanHost = normalizeHostInput(host)
        val u = username.trim()
        val p = password.trim()
        selectedSeries = serie
        seriesSeasons = emptyList()
        selectedSeason = null
        loadingEpisodes = true
        scope.launch {
            runCatching {
                val info = XtreamApi.create(cleanHost).getSeriesInfo(u, p, seriesId = serie.seriesId)
                val sorted = info.episodes.entries
                    .sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }
                    .map { it.key to it.value }
                seriesSeasons = sorted
                selectedSeason = sorted.firstOrNull()?.first
                status = "${serie.name}: ${sorted.size} sezon yüklendi"
            }.onFailure { e ->
                status = "Bölümler alınamadı: ${e.localizedMessage ?: "Hata"}"
            }
            loadingEpisodes = false
        }
    }

    fun playEpisode(serieName: String, season: String, ep: SeriesEpisode) {
        val cleanHost = normalizeHostInput(host)
        val u = username.trim()
        val p = password.trim()
        val ext = ep.containerExtension?.ifBlank { "mp4" } ?: "mp4"
        val epLabel = if (ep.title.isNotBlank()) ep.title else "Bölüm ${ep.episodeNum}"
        val title = "$serieName · S${season}B${ep.episodeNum} - $epLabel"
        val url = "$cleanHost/series/$u/$p/${ep.id}.$ext"
        nowPlayingTitle = title
        epgText = null
        fallbackUrl = null
        currentUrl = url
        status = "Açılıyor: $title"
        history = storage.pushHistory(
            WatchHistoryItem(
                id = "ep_${ep.id}",
                title = title,
                subtitle = "Dizi · ${ext.uppercase()}",
                url = url
            )
        )
    }

    val darkScheme = darkColorScheme(
        primary = Color(0xFF4EA8DE),
        onPrimary = Color(0xFF06131E),
        background = Color(0xFF0B0F17),
        onBackground = Color.White,
        surface = Color(0xFF141B26),
        onSurface = Color.White
    )

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedLabelColor = Color(0xFF4EA8DE),
        unfocusedLabelColor = Color(0xFF9FB0C3),
        focusedBorderColor = Color(0xFF4EA8DE),
        unfocusedBorderColor = Color(0xFF334155),
        cursorColor = Color.White
    )

    MaterialTheme(colorScheme = darkScheme) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .onPreviewKeyEvent { event ->
                    if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                        when (event.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_CHANNEL_UP -> {
                                stepLiveChannel(1)
                                true
                            }
                            KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                                stepLiveChannel(-1)
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                }
        ) {
            val isCompactPhone = maxWidth < 600.dp

            @Composable
            fun PlayerBox(modifier: Modifier) {
                Box(modifier = modifier.background(Color.Black)) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = true
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        }
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xB8000000))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = nowPlayingTitle,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            if (liveStreams.isNotEmpty()) {
                                TextButton(
                                    onClick = { stepLiveChannel(-1) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text("◀", color = Color(0xFFCBD5E1))
                                }
                                TextButton(
                                    onClick = { stepLiveChannel(1) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text("▶", color = Color(0xFFCBD5E1))
                                }
                            }
                            TextButton(
                                onClick = { isFullscreen = !isFullscreen },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    if (isFullscreen) "Küçült" else "Tam Ekran",
                                    color = Color(0xFF8AB4F8)
                                )
                            }
                        }
                        if (!epgText.isNullOrBlank()) {
                            Text(
                                text = epgText!!,
                                color = Color(0xFFCBD5E1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            if (isFullscreen) {
                PlayerBox(modifier = Modifier.fillMaxSize())
                return@BoxWithConstraints
            }

            @Composable
            fun TvRowCard(
                title: String,
                subtitle: String? = null,
                isFavorite: Boolean = false,
                onFavoriteClick: (() -> Unit)? = null,
                onClick: () -> Unit
            ) {
                var focused by remember { mutableStateOf(false) }
                Surface(
                    color = if (focused) Color(0xFF1F2D42) else Color(0xFF141B26),
                    shape = RoundedCornerShape(10.dp),
                    border = if (focused) BorderStroke(2.dp, Color(0xFF4EA8DE)) else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused }
                        .focusable()
                        .clickable { onClick() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal
                            )
                            if (!subtitle.isNullOrBlank()) {
                                Text(
                                    text = subtitle,
                                    color = Color(0xFF94A3B8),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (onFavoriteClick != null) {
                            Text(
                                text = if (isFavorite) "★" else "☆",
                                color = if (isFavorite) Color(0xFFFBBF24) else Color(0xFF94A3B8),
                                modifier = Modifier
                                    .clickable { onFavoriteClick() }
                                    .padding(start = 10.dp, end = 2.dp)
                            )
                        }
                    }
                }
            }

            @Composable
            fun CategoryChips(
                categories: List<XtreamCategory>,
                selectedId: String?,
                onSelect: (String?) -> Unit
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedId == null,
                            onClick = { onSelect(null) },
                            label = { Text("Tümü") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = selectedId == "FAV",
                            onClick = { onSelect("FAV") },
                            label = { Text("Favoriler") }
                        )
                    }
                    items(categories, key = { it.categoryId }) { cat ->
                        FilterChip(
                            selected = selectedId == cat.categoryId,
                            onClick = { onSelect(cat.categoryId) },
                            label = { Text(cat.categoryName, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            }

            @Composable
            fun CatalogSection(modifier: Modifier) {
                Column(
                    modifier = modifier.padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(MainTab.entries) { tab ->
                            FilterChip(
                                selected = selectedTab == tab,
                                onClick = {
                                    selectedTab = tab
                                    if (tab != MainTab.SERIES) selectedSeries = null
                                },
                                label = { Text(tab.title) }
                            )
                        }
                    }

                    if (isLoading || loadingEpisodes) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Text(status, color = Color(0xFFCBD5E1), style = MaterialTheme.typography.bodySmall)

                    when (selectedTab) {
                        MainTab.LIVE -> {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = { Text("Kanal ara") },
                                singleLine = true,
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )
                            CategoryChips(liveCategories, selectedLiveCat) { selectedLiveCat = it }

                            val filtered = liveStreams.filter { item ->
                                val favKey = "live_${item.streamId}"
                                val catOk = when (selectedLiveCat) {
                                    null -> true
                                    "FAV" -> favorites.contains(favKey)
                                    else -> item.categoryId == selectedLiveCat
                                }
                                val qOk = searchQuery.isBlank() || item.name.contains(searchQuery, ignoreCase = true)
                                catOk && qOk
                            }

                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(filtered, key = { it.streamId }) { ch ->
                                    val favKey = "live_${ch.streamId}"
                                    val realIndex = liveStreams.indexOfFirst { it.streamId == ch.streamId }
                                    TvRowCard(
                                        title = ch.name,
                                        subtitle = if (preferTs) "TS akışı" else "HLS (.m3u8)",
                                        isFavorite = favorites.contains(favKey),
                                        onFavoriteClick = { favorites = storage.toggleFavorite(favKey) },
                                        onClick = { playLive(ch, realIndex) }
                                    )
                                }
                            }
                        }

                        MainTab.VOD -> {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = { Text("Film ara") },
                                singleLine = true,
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )
                            CategoryChips(vodCategories, selectedVodCat) { selectedVodCat = it }

                            val filtered = vodStreams.filter { item ->
                                val favKey = "vod_${item.streamId}"
                                val catOk = when (selectedVodCat) {
                                    null -> true
                                    "FAV" -> favorites.contains(favKey)
                                    else -> item.categoryId == selectedVodCat
                                }
                                val qOk = searchQuery.isBlank() || item.name.contains(searchQuery, ignoreCase = true)
                                catOk && qOk
                            }

                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(filtered, key = { it.streamId }) { movie ->
                                    val favKey = "vod_${movie.streamId}"
                                    val sub = listOfNotNull(
                                        movie.containerExtension?.uppercase(),
                                        movie.rating?.takeIf { it.isNotBlank() }?.let { "★ $it" }
                                    ).joinToString(" · ")
                                    TvRowCard(
                                        title = movie.name,
                                        subtitle = sub.ifBlank { null },
                                        isFavorite = favorites.contains(favKey),
                                        onFavoriteClick = { favorites = storage.toggleFavorite(favKey) },
                                        onClick = { playVod(movie) }
                                    )
                                }
                            }
                        }

                        MainTab.SERIES -> {
                            val activeSerie = selectedSeries
                            if (activeSerie != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            selectedSeries = null
                                            seriesSeasons = emptyList()
                                            selectedSeason = null
                                        }
                                    ) {
                                        Text("← Diziler")
                                    }
                                    Text(
                                        text = activeSerie.name,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (seriesSeasons.isNotEmpty()) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(items = seriesSeasons, key = { it.first }) { (sKey, _) ->
                                            FilterChip(
                                                selected = selectedSeason == sKey,
                                                onClick = { selectedSeason = sKey },
                                                label = { Text("Sezon $sKey") }
                                            )
                                        }
                                    }
                                }

                                val episodes = seriesSeasons.firstOrNull { it.first == selectedSeason }?.second.orEmpty()
                                LazyColumn(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(episodes, key = { it.id }) { ep ->
                                        val label = if (ep.title.isNotBlank()) {
                                            "${ep.episodeNum}. ${ep.title}"
                                        } else {
                                            "Bölüm ${ep.episodeNum}"
                                        }
                                        TvRowCard(
                                            title = label,
                                            subtitle = ep.containerExtension?.uppercase(),
                                            onClick = {
                                                playEpisode(activeSerie.name, selectedSeason ?: "1", ep)
                                            }
                                        )
                                    }
                                }
                            } else {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    label = { Text("Dizi ara") },
                                    singleLine = true,
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                CategoryChips(seriesCategories, selectedSeriesCat) { selectedSeriesCat = it }

                                val filtered = seriesList.filter { item ->
                                    val catOk = when (selectedSeriesCat) {
                                        null -> true
                                        "FAV" -> false
                                        else -> item.categoryId == selectedSeriesCat
                                    }
                                    val qOk = searchQuery.isBlank() || item.name.contains(searchQuery, ignoreCase = true)
                                    catOk && qOk
                                }

                                LazyColumn(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(filtered, key = { it.seriesId }) { serie ->
                                        TvRowCard(
                                            title = serie.name,
                                            subtitle = serie.rating?.takeIf { it.isNotBlank() }?.let { "★ $it" },
                                            onClick = { openSeriesEpisodes(serie) }
                                        )
                                    }
                                }
                            }
                        }

                        MainTab.HISTORY -> {
                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(history, key = { it.id }) { item ->
                                    TvRowCard(
                                        title = item.title,
                                        subtitle = item.subtitle,
                                        onClick = {
                                            nowPlayingTitle = item.title
                                            fallbackUrl = item.fallbackUrl
                                            currentUrl = item.url
                                            epgText = null
                                            status = "Açılıyor: ${item.title}"
                                            if (item.isLive && item.streamId != null) {
                                                currentLiveIndex = liveStreams.indexOfFirst { it.streamId == item.streamId }
                                                fetchEpgForLive(item.streamId)
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        MainTab.PROFILES -> {
                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                item {
                                    OutlinedTextField(
                                        value = profileTitle,
                                        onValueChange = { profileTitle = it },
                                        label = { Text("Profil Adı") },
                                        singleLine = true,
                                        colors = fieldColors,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                item {
                                    OutlinedTextField(
                                        value = host,
                                        onValueChange = { host = it },
                                        label = { Text("Host URL") },
                                        placeholder = { Text("http://sunucu:8080", color = Color(0xFF64748B)) },
                                        singleLine = true,
                                        colors = fieldColors,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                item {
                                    OutlinedTextField(
                                        value = username,
                                        onValueChange = { username = it },
                                        label = { Text("Kullanıcı") },
                                        singleLine = true,
                                        colors = fieldColors,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                item {
                                    OutlinedTextField(
                                        value = password,
                                        onValueChange = { password = it },
                                        label = { Text("Şifre") },
                                        singleLine = true,
                                        colors = fieldColors,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Canlı yayında TS önceliklendir", color = Color.White)
                                        Switch(
                                            checked = preferTs,
                                            onCheckedChange = {
                                                preferTs = it
                                                storage.savePreferTs(it)
                                            }
                                        )
                                    }
                                }
                                item {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                val cleanHost = normalizeHostInput(host)
                                                val cleanUser = username.trim()
                                                val cleanPass = password.trim()
                                                val newProfile = XtreamProfile(
                                                    id = activeId ?: UUID.randomUUID().toString(),
                                                    title = profileTitle.ifBlank { "Xtream Hesap" },
                                                    host = cleanHost,
                                                    username = cleanUser,
                                                    password = cleanPass
                                                )
                                                val updated = profiles.filterNot { it.id == newProfile.id } + newProfile
                                                profiles = updated
                                                activeId = newProfile.id
                                                storage.saveProfiles(updated)
                                                storage.saveActiveProfileId(newProfile.id)
                                                host = cleanHost
                                                loadAllCatalog(cleanHost, cleanUser, cleanPass)
                                                selectedTab = MainTab.LIVE
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("Kaydet ve Bağlan")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                activeId = null
                                                profileTitle = "Yeni Hesap"
                                                host = ""
                                                username = ""
                                                password = ""
                                            }
                                        ) {
                                            Text("Yeni")
                                        }
                                    }
                                }
                                items(profiles, key = { it.id }) { prof ->
                                    TvRowCard(
                                        title = prof.title,
                                        subtitle = "${prof.host} · ${prof.username}",
                                        onClick = {
                                            applyProfile(prof)
                                            loadAllCatalog(prof.host, prof.username, prof.password)
                                            selectedTab = MainTab.LIVE
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isCompactPhone) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PlayerBox(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(225.dp)
                    )
                    CatalogSection(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CatalogSection(
                        modifier = Modifier
                            .width(380.dp)
                            .fillMaxHeight()
                            .padding(vertical = 10.dp)
                    )
                    PlayerBox(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(vertical = 10.dp, horizontal = 10.dp)
                    )
                }
            }
        }
    }
}
