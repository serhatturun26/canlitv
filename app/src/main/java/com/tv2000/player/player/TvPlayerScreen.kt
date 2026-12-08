package com.tv2000.player.player

import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.tv2000.player.model.MediaType
import com.tv2000.player.model.SeriesEpisode
import com.tv2000.player.model.TvChannel
import com.tv2000.player.model.XtreamConfig
import com.tv2000.player.parser.PlaylistParser
import com.tv2000.player.qr.QrImportPayload
import com.tv2000.player.qr.QrImportSection
import com.tv2000.player.storage.TvStorage
import kotlinx.coroutines.launch

private object Tv2000Colors {
    val Background = Color(0xFF090C12)
    val Surface = Color(0xFF141923)
    val SurfaceElevated = Color(0xFF1C2434)
    val ActiveChannelBg = Color(0xFF132A3A)
    val Gold = Color(0xFFF59E0B)
    val Cyan = Color(0xFF38BDF8)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val BorderIdle = Color(0xFF263042)
}

@OptIn(UnstableApi::class)
@Composable
fun TvPlayerScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val savedXtream = remember { TvStorage.getXtreamConfig(context) }
    val savedM3u = remember { TvStorage.getM3uUrl(context) }
    val savedTab = remember { TvStorage.getSelectedTab(context).coerceIn(0, 2) }
    val initialChannels = remember { TvStorage.loadChannels(context) }
    val initialLastId = remember { TvStorage.getLastChannelId(context) }

    var selectedTab by remember { mutableIntStateOf(savedTab) }
    var m3uUrl by remember { mutableStateOf(savedM3u) }

    var xtreamHost by remember { mutableStateOf(savedXtream.host) }
    var xtreamUser by remember { mutableStateOf(savedXtream.username) }
    var xtreamPass by remember { mutableStateOf(savedXtream.password) }

    var allItems by remember { mutableStateOf(initialChannels) }
    var selectedMediaType by remember { mutableStateOf(MediaType.LIVE) }
    var activeTitle by remember {
        mutableStateOf(
            initialChannels.find { it.id == initialLastId }?.name
                ?: initialChannels.firstOrNull { it.streamUrl.isNotBlank() }?.name
        )
    }
    var activeStreamUrl by remember {
        mutableStateOf(
            initialChannels.find { it.id == initialLastId }?.streamUrl
                ?: initialChannels.firstOrNull { it.streamUrl.isNotBlank() }?.streamUrl
        )
    }
    var activeItemId by remember { mutableStateOf(initialLastId) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("Tümü") }
    var isFormExpanded by remember { mutableStateOf(initialChannels.isEmpty()) }
    var isFullscreenPlayer by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }

    // Seçili dizinin bölümleri
    var selectedSeries by remember { mutableStateOf<TvChannel?>(null) }
    var seriesEpisodes by remember { mutableStateOf<List<SeriesEpisode>>(emptyList()) }
    var loadingEpisodes by remember { mutableStateOf(false) }

    var statusMessage by remember {
        mutableStateOf(
            if (initialChannels.isNotEmpty()) {
                "${initialChannels.size} kayıtlı içerik hazır."
            } else {
                "M3U8, Xtream veya QR Kod ile liste yükleyin."
            }
        )
    }

    val itemsForType = remember(allItems, selectedMediaType) {
        allItems.filter { it.mediaType == selectedMediaType }
    }

    val categories = remember(itemsForType) {
        listOf("Tümü") + itemsForType.map { it.group }.distinct()
    }

    val filteredItems = remember(itemsForType, searchQuery, selectedCategory) {
        itemsForType.filter { item ->
            val matchesCategory = selectedCategory == "Tümü" || item.group == selectedCategory
            val matchesQuery = searchQuery.isBlank() ||
                item.name.contains(searchQuery.trim(), ignoreCase = true) ||
                item.group.contains(searchQuery.trim(), ignoreCase = true)
            matchesCategory && matchesQuery
        }
    }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    fun playStream(id: String, title: String, url: String, autoPlay: Boolean = true) {
        if (url.isBlank()) return
        activeItemId = id
        activeTitle = title
        activeStreamUrl = url
        TvStorage.saveLastChannelId(context, id)
        statusMessage = if (autoPlay) "Yükleniyor: $title" else "Hazır: $title"
        exoPlayer.setMediaItem(MediaItem.fromUri(url))
        exoPlayer.prepare()
        if (autoPlay) {
            exoPlayer.play()
        } else {
            exoPlayer.playWhenReady = false
        }
    }

    fun onItemClicked(item: TvChannel) {
        if (item.mediaType == MediaType.SERIES && item.seriesId != null) {
            selectedSeries = item
            seriesEpisodes = emptyList()
            loadingEpisodes = true
            statusMessage = "Bölümler yükleniyor: ${item.name}"
            scope.launch {
                try {
                    val cfg = XtreamConfig(xtreamHost, xtreamUser, xtreamPass)
                    val eps = PlaylistParser.loadSeriesEpisodes(cfg, item.seriesId)
                    seriesEpisodes = eps
                    statusMessage = if (eps.isNotEmpty()) {
                        "${item.name} (${eps.size} bölüm)"
                    } else {
                        "${item.name} için bölüm bulunamadı."
                    }
                } catch (_: Exception) {
                    statusMessage = "Bölümler alınamadı."
                } finally {
                    loadingEpisodes = false
                }
            }
        } else {
            selectedSeries = null
            playStream(item.id, item.name, item.streamUrl, autoPlay = true)
        }
    }

    fun applyLoadedItems(newItems: List<TvChannel>, shouldPlayFirst: Boolean = true) {
        allItems = newItems
        TvStorage.saveChannels(context, newItems)
        selectedCategory = "Tümü"
        searchQuery = ""
        selectedSeries = null
        seriesEpisodes = emptyList()

        if (newItems.isNotEmpty()) {
            isFormExpanded = false
            val firstPlayable = newItems.firstOrNull { it.streamUrl.isNotBlank() }
            if (firstPlayable != null) {
                playStream(firstPlayable.id, firstPlayable.name, firstPlayable.streamUrl, autoPlay = shouldPlayFirst)
            }
            val liveCount = newItems.count { it.mediaType == MediaType.LIVE }
            val movieCount = newItems.count { it.mediaType == MediaType.MOVIE }
            val seriesCount = newItems.count { it.mediaType == MediaType.SERIES }
            statusMessage = "TV: $liveCount • Film: $movieCount • Dizi: $seriesCount"
        } else {
            statusMessage = "İçerik bulunamadı."
        }
    }

    fun loadM3uSource(urlToLoad: String = m3uUrl) {
        scope.launch {
            isLoading = true
            statusMessage = "M3U8 / liste yükleniyor..."
            val currentXtream = XtreamConfig(xtreamHost, xtreamUser, xtreamPass)
            TvStorage.saveSourceSettings(context, 0, urlToLoad, currentXtream)
            try {
                val result = PlaylistParser.loadFromM3uOrStreamUrl(urlToLoad)
                applyLoadedItems(result, shouldPlayFirst = true)
            } catch (e: Exception) {
                statusMessage = e.message ?: "Hata oluştu"
            } finally {
                isLoading = false
            }
        }
    }

    fun loadXtreamSource(configToLoad: XtreamConfig = XtreamConfig(xtreamHost, xtreamUser, xtreamPass)) {
        scope.launch {
            isLoading = true
            statusMessage = "Xtream kanalları, filmler ve diziler çekiliyor..."
            TvStorage.saveSourceSettings(context, 1, m3uUrl, configToLoad)
            try {
                val result = PlaylistParser.loadFromXtream(configToLoad)
                applyLoadedItems(result, shouldPlayFirst = true)
            } catch (e: Exception) {
                statusMessage = e.message ?: "Xtream hatası"
            } finally {
                isLoading = false
            }
        }
    }

    fun handleQrPayload(payload: QrImportPayload) {
        when (payload) {
            is QrImportPayload.M3u -> {
                m3uUrl = payload.url
                selectedTab = 0
                loadM3uSource(payload.url)
            }
            is QrImportPayload.Xtream -> {
                xtreamHost = payload.config.host
                xtreamUser = payload.config.username
                xtreamPass = payload.config.password
                selectedTab = 1
                loadXtreamSource(payload.config)
            }
        }
    }

    LaunchedEffect(Unit) {
        val currentUrl = activeStreamUrl
        if (!currentUrl.isNullOrBlank()) {
            exoPlayer.setMediaItem(MediaItem.fromUri(currentUrl))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = false
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                statusMessage = "Yayın hatası: ${error.errorCodeName}"
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && activeTitle != null) {
                    statusMessage = "Yayında: $activeTitle"
                }
            }
        }
        exoPlayer.addListener(listener)

        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0B0F17), Tv2000Colors.Background)
                )
            )
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        // Üst Marka Başlığı ve Kumanda Aksiyonları
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Tv2000Colors.Gold.copy(alpha = 0.16f))
                        .border(1.dp, Tv2000Colors.Gold.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                ) {
                    Icon(
                        imageVector = Icons.Default.LiveTv,
                        contentDescription = null,
                        tint = Tv2000Colors.Gold,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "2000TV",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = Tv2000Colors.TextPrimary
                    )
                    Text(
                        text = activeTitle ?: "Canlı TV • Film • Dizi",
                        style = MaterialTheme.typography.labelSmall,
                        color = Tv2000Colors.Gold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (allItems.isNotEmpty()) {
                    RemoteActionChip(
                        label = "Yenile",
                        icon = Icons.Default.Refresh,
                        onClick = {
                            if (selectedTab == 1) loadXtreamSource() else loadM3uSource()
                        },
                        enabled = !isLoading
                    )
                }
                RemoteActionChip(
                    label = if (isFullscreenPlayer) "Liste" else "Büyüt",
                    icon = if (isFullscreenPlayer) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                    onClick = { isFullscreenPlayer = !isFullscreenPlayer }
                )
                RemoteActionChip(
                    label = if (isFormExpanded) "Gizle" else "Giriş",
                    icon = if (isFormExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    onClick = { isFormExpanded = !isFormExpanded }
                )
            }
        }

        // Video Oynatıcı Alanı
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isFullscreenPlayer) Modifier.weight(1f) else Modifier.height(195.dp)
                )
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black)
                .border(
                    width = 1.5.dp,
                    color = if (!activeStreamUrl.isNullOrBlank()) Tv2000Colors.Cyan.copy(alpha = 0.55f) else Tv2000Colors.BorderIdle,
                    shape = RoundedCornerShape(14.dp)
                )
        ) {
            AndroidView(
                factory = { ctx: Context ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = "$statusMessage  •  ${filteredItems.size} öğe",
            style = MaterialTheme.typography.bodySmall,
            color = Tv2000Colors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        if (!isFullscreenPlayer) {
            if (isFormExpanded) {
                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    RemoteTabButton(
                        text = "M3U8",
                        selected = selectedTab == 0,
                        onClick = {
                            selectedTab = 0
                            TvStorage.saveSourceSettings(context, 0, m3uUrl, XtreamConfig(xtreamHost, xtreamUser, xtreamPass))
                        },
                        modifier = Modifier.weight(1f)
                    )
                    RemoteTabButton(
                        text = "Xtream",
                        selected = selectedTab == 1,
                        onClick = {
                            selectedTab = 1
                            TvStorage.saveSourceSettings(context, 1, m3uUrl, XtreamConfig(xtreamHost, xtreamUser, xtreamPass))
                        },
                        modifier = Modifier.weight(1f)
                    )
                    RemoteTabButton(
                        text = "QR Kod",
                        selected = selectedTab == 2,
                        onClick = {
                            selectedTab = 2
                            TvStorage.saveSourceSettings(context, 2, m3uUrl, XtreamConfig(xtreamHost, xtreamUser, xtreamPass))
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                when (selectedTab) {
                    0 -> {
                        OutlinedTextField(
                            value = m3uUrl,
                            onValueChange = { m3uUrl = it },
                            label = { Text("M3U8 veya M3U Liste Bağlantısı") },
                            singleLine = true,
                            colors = remoteTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        RemotePrimaryButton(
                            text = if (isLoading) "M3U8 Yükleniyor..." else "M3U8 Listesini Aç",
                            enabled = !isLoading,
                            onClick = { loadM3uSource() },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    1 -> {
                        OutlinedTextField(
                            value = xtreamHost,
                            onValueChange = { xtreamHost = it },
                            label = { Text("Xtream Sunucu (örn: http://panel.ornek.com:8080)") },
                            singleLine = true,
                            colors = remoteTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = xtreamUser,
                                onValueChange = { xtreamUser = it },
                                label = { Text("Kullanıcı Adı") },
                                singleLine = true,
                                colors = remoteTextFieldColors(),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = xtreamPass,
                                onValueChange = { xtreamPass = it },
                                label = { Text("Şifre") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                colors = remoteTextFieldColors(),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        RemotePrimaryButton(
                            text = if (isLoading) "Xtream Bağlanıyor..." else "Xtream ile Bağlan",
                            enabled = !isLoading,
                            onClick = { loadXtreamSource() },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    else -> {
                        QrImportSection(
                            onPayloadDetected = { payload -> handleQrPayload(payload) },
                            onError = { errMsg -> statusMessage = errMsg }
                        )
                    }
                }
            }

            if (allItems.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))

                // Canlı TV / Filmler / Diziler Mod Seçimi
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MediaType.entries.forEach { type ->
                        val count = allItems.count { it.mediaType == type }
                        RemoteTabButton(
                            text = "${type.label} ($count)",
                            selected = selectedMediaType == type,
                            onClick = {
                                selectedMediaType = type
                                selectedCategory = "Tümü"
                                selectedSeries = null
                                seriesEpisodes = emptyList()
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Arama Kutusu
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("${selectedMediaType.label} içinde ara...") },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, tint = Tv2000Colors.Gold)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Temizle", tint = Tv2000Colors.TextSecondary)
                            }
                        }
                    },
                    singleLine = true,
                    colors = remoteTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Gerçek Kategori İsimleri Yatay Listesi
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(categories, key = { it }) { category ->
                        RemoteCategoryChip(
                            label = category,
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Dizi seçildiyse bölümleri göster, değilse seçili türün listesini göster
            if (selectedSeries != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                ) {
                    Text(
                        text = "Bölümler: ${selectedSeries!!.name}",
                        color = Tv2000Colors.Gold,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    RemoteActionChip(
                        label = "Listeye Dön",
                        icon = Icons.Default.Clear,
                        onClick = {
                            selectedSeries = null
                            seriesEpisodes = emptyList()
                        }
                    )
                }

                if (loadingEpisodes) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        CircularProgressIndicator(color = Tv2000Colors.Gold)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(seriesEpisodes, key = { it.id }) { ep ->
                            val isPlayingEp = activeItemId == "ep_${ep.id}"
                            RemoteChannelCard(
                                title = ep.title,
                                subtitle = "Sezon ${ep.season} • Bölüm ${ep.episodeNum}",
                                icon = Icons.Default.PlayArrow,
                                isPlaying = isPlayingEp,
                                onClick = { playStream("ep_${ep.id}", ep.title, ep.streamUrl, autoPlay = true) }
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filteredItems, key = { it.id }) { item ->
                        val cardIcon = when (item.mediaType) {
                            MediaType.LIVE -> Icons.Default.PlayArrow
                            MediaType.MOVIE -> Icons.Default.Movie
                            MediaType.SERIES -> Icons.Default.VideoLibrary
                        }
                        val subtitleText = if (item.mediaType == MediaType.SERIES) {
                            "${item.group} • Bölümleri Aç"
                        } else {
                            item.group
                        }
                        RemoteChannelCard(
                            title = item.name,
                            subtitle = subtitleText,
                            icon = cardIcon,
                            isPlaying = activeItemId == item.id,
                            onClick = { onItemClicked(item) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteChannelCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isPlaying: Boolean,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    val bgColor = when {
        isFocused -> Tv2000Colors.SurfaceElevated
        isPlaying -> Tv2000Colors.ActiveChannelBg
        else -> Tv2000Colors.Surface
    }
    val borderColor = when {
        isFocused -> Tv2000Colors.Gold
        isPlaying -> Tv2000Colors.Cyan
        else -> Tv2000Colors.BorderIdle
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = BorderStroke(if (isFocused) 2.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (isPlaying || isFocused) Tv2000Colors.Gold.copy(alpha = 0.2f)
                        else Color.White.copy(alpha = 0.05f)
                    )
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isPlaying || isFocused) Tv2000Colors.Gold else Tv2000Colors.Cyan
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Tv2000Colors.TextPrimary,
                    fontWeight = if (isPlaying || isFocused) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = if (isPlaying) Tv2000Colors.Cyan else Tv2000Colors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RemoteCategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(
                when {
                    selected -> Tv2000Colors.Gold
                    isFocused -> Tv2000Colors.SurfaceElevated
                    else -> Tv2000Colors.Surface
                }
            )
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) Tv2000Colors.Cyan else Tv2000Colors.BorderIdle,
                shape = RoundedCornerShape(20.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = if (selected) Color(0xFF111318) else Tv2000Colors.TextPrimary,
            fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Normal,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RemoteTabButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) Tv2000Colors.Cyan.copy(alpha = 0.2f) else Tv2000Colors.Surface
            )
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = when {
                    isFocused -> Tv2000Colors.Gold
                    selected -> Tv2000Colors.Cyan
                    else -> Tv2000Colors.BorderIdle
                },
                shape = RoundedCornerShape(10.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
    ) {
        Text(
            text = text,
            color = if (selected || isFocused) Tv2000Colors.TextPrimary else Tv2000Colors.TextSecondary,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RemotePrimaryButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }

    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Tv2000Colors.Gold,
            contentColor = Color(0xFF111318)
        ),
        modifier = modifier
            .height(46.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .then(
                if (isFocused) {
                    Modifier.border(2.5.dp, Tv2000Colors.Cyan, RoundedCornerShape(10.dp))
                } else {
                    Modifier
                }
            )
    ) {
        Text(text = text, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun RemoteActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    var isFocused by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (isFocused) Tv2000Colors.SurfaceElevated else Tv2000Colors.Surface)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) Tv2000Colors.Gold else Tv2000Colors.BorderIdle,
                shape = RoundedCornerShape(10.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isFocused) Tv2000Colors.Gold else Tv2000Colors.Cyan,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            color = Tv2000Colors.TextPrimary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun remoteTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Tv2000Colors.TextPrimary,
    unfocusedTextColor = Tv2000Colors.TextPrimary,
    focusedBorderColor = Tv2000Colors.Gold,
    unfocusedBorderColor = Tv2000Colors.BorderIdle,
    focusedLabelColor = Tv2000Colors.Gold,
    unfocusedLabelColor = Tv2000Colors.TextSecondary,
    cursorColor = Tv2000Colors.Gold,
    focusedContainerColor = Tv2000Colors.Surface,
    unfocusedContainerColor = Tv2000Colors.Surface
)
