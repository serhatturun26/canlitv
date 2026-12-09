package com.tv2000.player.player

import android.app.Activity
import android.content.Context
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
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
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.tv2000.player.model.MediaType
import com.tv2000.player.model.TvChannel
import com.tv2000.player.model.XtreamConfig
import com.tv2000.player.parser.PlaylistParser
import com.tv2000.player.qr.QrImportPayload
import com.tv2000.player.qr.QrImportSection
import com.tv2000.player.storage.TvStorage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private object HiremcoColors {
    val BgTop = Color(0xFF060B16)
    val BgBottom = Color(0xFF0A1222)
    val PanelDark = Color(0xFF0E172A)
    val PanelElevated = Color(0xFF162440)
    val SelectedBlue = Color(0xFF1D4ED8)
    val AccentCyan = Color(0xFF38BDF8)
    val AccentGold = Color(0xFFFBBF24)
    val AccentRed = Color(0xFFEF4444)
    val AccentGreen = Color(0xFF22C55E)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextMuted = Color(0xFF94A3B8)
    val BorderLine = Color(0xFF1E3A5F)
}

@OptIn(UnstableApi::class)
@Composable
fun TvPlayerScreen(
    onFullscreenChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? Activity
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
    var favoriteIds by remember { mutableStateOf(TvStorage.getFavoriteIds(context)) }
    var selectedMediaType by remember { mutableStateOf(MediaType.LIVE) }
    var detailItem by remember { mutableStateOf<TvChannel?>(null) }

    var activeTitle by remember {
        mutableStateOf(
            initialChannels.find { it.id == initialLastId }?.name
                ?: initialChannels.firstOrNull { it.mediaType == MediaType.LIVE && it.streamUrl.isNotBlank() }?.name
        )
    }
    var activeGroup by remember {
        mutableStateOf(
            initialChannels.find { it.id == initialLastId }?.group
                ?: initialChannels.firstOrNull { it.mediaType == MediaType.LIVE }?.group
                ?: "Canlı TV"
        )
    }
    var activeStreamUrl by remember {
        mutableStateOf(
            initialChannels.find { it.id == initialLastId }?.streamUrl
                ?: initialChannels.firstOrNull { it.mediaType == MediaType.LIVE && it.streamUrl.isNotBlank() }?.streamUrl
        )
    }
    var activeItemId by remember { mutableStateOf(initialLastId) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("Tümü") }
    var isFormExpanded by remember { mutableStateOf(initialChannels.isEmpty()) }
    var isFullscreenPlayer by remember { mutableStateOf(false) }
    var showOsdBanner by remember { mutableStateOf(false) }
    var osdTriggerCount by remember { mutableIntStateOf(0) }
    var resizeModeIndex by remember { mutableIntStateOf(1) }
    var isLoading by remember { mutableStateOf(false) }
    var clockText by remember { mutableStateOf("") }

    var statusMessage by remember {
        mutableStateOf(
            if (initialChannels.isNotEmpty()) {
                "Hiremco Uydu/IPTV Modu • ${initialChannels.size} içerik hazır"
            } else {
                "Kaynak eklemek için Giriş / Kurulum panelini kullanın."
            }
        )
    }

    // Kumanda Geri tuşu: Detay -> Tam Ekran -> Kurulum sırasıyla geri döner, uygulamayı hemen kapatmaz
    BackHandler(enabled = detailItem != null || isFullscreenPlayer || (isFormExpanded && allItems.isNotEmpty())) {
        when {
            detailItem != null -> detailItem = null
            isFullscreenPlayer -> isFullscreenPlayer = false
            isFormExpanded && allItems.isNotEmpty() -> isFormExpanded = false
        }
    }

    val resizeModes = listOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT to "Oran: 16:9",
        AspectRatioFrameLayout.RESIZE_MODE_FILL to "Oran: Tam Sığdır",
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Oran: Yakınlaştır"
    )

    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            clockText = fmt.format(Date())
            delay(15_000L)
        }
    }

    LaunchedEffect(osdTriggerCount) {
        if (osdTriggerCount > 0) {
            showOsdBanner = true
            delay(4000L)
            showOsdBanner = false
        }
    }

    LaunchedEffect(isFullscreenPlayer, detailItem) {
        onFullscreenChange(isFullscreenPlayer && detailItem == null)
    }

    DisposableEffect(Unit) {
        onDispose {
            onFullscreenChange(false)
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val itemsForType = remember(allItems, selectedMediaType) {
        allItems.filter { it.mediaType == selectedMediaType }
    }

    val categories = remember(itemsForType, favoriteIds) {
        val base = mutableListOf("Tümü")
        if (itemsForType.any { favoriteIds.contains(it.id) }) {
            base.add("★ Favoriler")
        }
        base.addAll(itemsForType.map { it.group }.distinct())
        base
    }

    val filteredItems = remember(itemsForType, searchQuery, selectedCategory, favoriteIds) {
        itemsForType.filter { item ->
            val matchesCategory = when (selectedCategory) {
                "Tümü" -> true
                "★ Favoriler" -> favoriteIds.contains(item.id)
                else -> item.group == selectedCategory
            }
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

    fun playLiveChannel(item: TvChannel, autoPlay: Boolean = true) {
        if (item.streamUrl.isBlank()) return
        activeItemId = item.id
        activeTitle = item.name
        activeGroup = item.group
        activeStreamUrl = item.streamUrl
        TvStorage.saveLastChannelId(context, item.id)
        osdTriggerCount++
        statusMessage = if (autoPlay) "Bağlanıyor: ${item.name}" else "Hazır: ${item.name}"
        exoPlayer.setMediaItem(MediaItem.fromUri(item.streamUrl))
        exoPlayer.prepare()
        if (autoPlay) exoPlayer.play() else exoPlayer.playWhenReady = false
    }

    fun zapChannel(delta: Int) {
        val liveList = filteredItems.filter { it.mediaType == MediaType.LIVE && it.streamUrl.isNotBlank() }
        if (liveList.isEmpty()) return
        val currentIndex = liveList.indexOfFirst { it.id == activeItemId }
        val nextIndex = if (currentIndex == -1) {
            0
        } else {
            (currentIndex + delta + liveList.size) % liveList.size
        }
        playLiveChannel(liveList[nextIndex], autoPlay = true)
    }

    fun onItemClicked(item: TvChannel) {
        if (item.mediaType == MediaType.MOVIE || item.mediaType == MediaType.SERIES) {
            exoPlayer.pause()
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            isFullscreenPlayer = false
            detailItem = item
        } else {
            if (activeItemId == item.id) {
                isFullscreenPlayer = true
                osdTriggerCount++
            } else {
                playLiveChannel(item, autoPlay = true)
            }
        }
    }

    fun applyLoadedItems(newItems: List<TvChannel>, shouldPlayFirst: Boolean = true) {
        allItems = newItems
        TvStorage.saveChannels(context, newItems)
        selectedCategory = "Tümü"
        searchQuery = ""
        detailItem = null
        isFullscreenPlayer = false

        if (newItems.isNotEmpty()) {
            isFormExpanded = false
            val firstLive = newItems.firstOrNull { it.mediaType == MediaType.LIVE && it.streamUrl.isNotBlank() }
                ?: newItems.firstOrNull { it.streamUrl.isNotBlank() }
            if (firstLive != null) {
                playLiveChannel(firstLive, autoPlay = shouldPlayFirst)
            }
            val liveCount = newItems.count { it.mediaType == MediaType.LIVE }
            val movieCount = newItems.count { it.mediaType == MediaType.MOVIE }
            val seriesCount = newItems.count { it.mediaType == MediaType.SERIES }
            statusMessage = "Canlı TV: $liveCount • Film: $movieCount • Dizi: $seriesCount"
        } else {
            statusMessage = "İçerik bulunamadı."
        }
    }

    fun loadM3uSource(urlToLoad: String = m3uUrl) {
        scope.launch {
            isLoading = true
            statusMessage = "M3U8 listesi taranıyor..."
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
            statusMessage = "Xtream sunucusuna bağlanılıyor..."
            TvStorage.saveSourceSettings(context, 1, m3uUrl, configToLoad)
            try {
                val result = PlaylistParser.loadFromXtream(configToLoad)
                applyLoadedItems(result, shouldPlayFirst = true)
            } catch (e: Exception) {
                statusMessage = e.message ?: "Xtream bağlantı hatası"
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
                statusMessage = "Sinyal Yok / Yayın Hatası (${error.errorCodeName})"
                activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    if (activeTitle != null) {
                        statusMessage = "Yayında: $activeTitle"
                    }
                } else {
                    activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
        exoPlayer.addListener(listener)

        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    val currentDetail = detailItem
    if (currentDetail != null) {
        MediaDetailScreen(
            item = currentDetail,
            xtreamConfig = XtreamConfig(xtreamHost, xtreamUser, xtreamPass),
            onBack = { detailItem = null },
            onPlaybackStarted = { id, title, url ->
                activeItemId = id
                activeTitle = title
                activeStreamUrl = url
                TvStorage.saveLastChannelId(context, id)
            }
        )
        return
    }

    if (isFullscreenPlayer) {
        val activeIndex = filteredItems.indexOfFirst { it.id == activeItemId }
        val chNumber = if (activeIndex >= 0) String.format(Locale.US, "%04d", activeIndex + 1) else "0001"

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                        when (keyEvent.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                                zapChannel(-1)
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                                zapChannel(1)
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_INFO -> {
                                osdTriggerCount++
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                }
        ) {
            AndroidView(
                factory = { ctx: Context ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                        keepScreenOn = true
                        resizeMode = resizeModes[resizeModeIndex].first
                        setFullscreenButtonClickListener { isFull ->
                            isFullscreenPlayer = isFull
                        }
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { playerView ->
                    playerView.keepScreenOn = true
                    playerView.resizeMode = resizeModes[resizeModeIndex].first
                    playerView.setFullscreenButtonClickListener { isFull ->
                        isFullscreenPlayer = isFull
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
            ) {
                HiremcoChip(
                    label = "CH-",
                    icon = Icons.Default.KeyboardArrowDown,
                    onClick = { zapChannel(1) }
                )
                HiremcoChip(
                    label = "CH+",
                    icon = Icons.Default.KeyboardArrowUp,
                    onClick = { zapChannel(-1) }
                )
                HiremcoChip(
                    label = resizeModes[resizeModeIndex].second.removePrefix("Oran: "),
                    icon = Icons.Default.AspectRatio,
                    onClick = { resizeModeIndex = (resizeModeIndex + 1) % resizeModes.size }
                )
                HiremcoChip(
                    label = "Liste",
                    icon = Icons.Default.FullscreenExit,
                    onClick = { isFullscreenPlayer = false }
                )
            }

            AnimatedVisibility(
                visible = showOsdBanner,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = HiremcoColors.PanelDark.copy(alpha = 0.92f),
                    border = BorderStroke(1.5.dp, HiremcoColors.AccentCyan)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(HiremcoColors.SelectedBlue)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = chNumber,
                                color = HiremcoColors.AccentGold,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.ExtraBold,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeTitle ?: "Kanal Seçilmedi",
                                color = HiremcoColors.TextPrimary,
                                fontWeight = FontWeight.ExtraBold,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Paket: $activeGroup  •  Canlı Yayın (HLS/IPTV)",
                                color = HiremcoColors.AccentCyan,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1
                            )
                        }
                        Text(
                            text = clockText,
                            color = HiremcoColors.AccentGold,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(HiremcoColors.BgTop, HiremcoColors.BgBottom)
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(HiremcoColors.SelectedBlue, HiremcoColors.AccentCyan)
                            )
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.SettingsInputAntenna,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "2000TV",
                            color = HiremcoColors.TextPrimary,
                            fontWeight = FontWeight.ExtraBold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "PRO",
                            color = HiremcoColors.BgTop,
                            fontWeight = FontWeight.ExtraBold,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(HiremcoColors.AccentGold)
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    Text(
                        text = statusMessage,
                        color = HiremcoColors.TextMuted,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 220.dp)
                    )
                }
            }

            if (allItems.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MediaType.entries.forEach { type ->
                        val count = allItems.count { it.mediaType == type }
                        HiremcoNavPill(
                            label = "${type.label} ($count)",
                            selected = selectedMediaType == type,
                            onClick = {
                                selectedMediaType = type
                                selectedCategory = "Tümü"
                            }
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (clockText.isNotEmpty()) {
                    Text(
                        text = clockText,
                        color = HiremcoColors.AccentGold,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
                if (allItems.isNotEmpty()) {
                    HiremcoChip(
                        label = "Yenile",
                        icon = Icons.Default.Refresh,
                        onClick = {
                            if (selectedTab == 1) loadXtreamSource() else loadM3uSource()
                        },
                        enabled = !isLoading
                    )
                }
                HiremcoChip(
                    label = "Tam Ekran",
                    icon = Icons.Default.Fullscreen,
                    onClick = {
                        isFullscreenPlayer = true
                        osdTriggerCount++
                    }
                )
                HiremcoChip(
                    label = if (isFormExpanded) "Kapat" else "Kurulum",
                    icon = if (isFormExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    onClick = { isFormExpanded = !isFormExpanded }
                )
            }
        }

        if (isFormExpanded) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = HiremcoColors.PanelDark,
                border = BorderStroke(1.dp, HiremcoColors.BorderLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        HiremcoNavPill(
                            label = "M3U8 / M3U",
                            selected = selectedTab == 0,
                            onClick = {
                                selectedTab = 0
                                TvStorage.saveSourceSettings(context, 0, m3uUrl, XtreamConfig(xtreamHost, xtreamUser, xtreamPass))
                            },
                            modifier = Modifier.weight(1f)
                        )
                        HiremcoNavPill(
                            label = "Xtream Codes",
                            selected = selectedTab == 1,
                            onClick = {
                                selectedTab = 1
                                TvStorage.saveSourceSettings(context, 1, m3uUrl, XtreamConfig(xtreamHost, xtreamUser, xtreamPass))
                            },
                            modifier = Modifier.weight(1f)
                        )
                        HiremcoNavPill(
                            label = "QR Kod ile Aktar",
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = m3uUrl,
                                    onValueChange = { m3uUrl = it },
                                    label = { Text("M3U8 veya M3U Liste Adresi") },
                                    singleLine = true,
                                    colors = hiremcoTextFieldColors(),
                                    modifier = Modifier.weight(1f)
                                )
                                HiremcoPrimaryButton(
                                    text = if (isLoading) "Yükleniyor..." else "Listeyi Aç",
                                    enabled = !isLoading,
                                    onClick = { loadM3uSource() }
                                )
                            }
                        }
                        1 -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = xtreamHost,
                                    onValueChange = { xtreamHost = it },
                                    label = { Text("Sunucu URL") },
                                    singleLine = true,
                                    colors = hiremcoTextFieldColors(),
                                    modifier = Modifier.weight(1.4f)
                                )
                                OutlinedTextField(
                                    value = xtreamUser,
                                    onValueChange = { xtreamUser = it },
                                    label = { Text("Kullanıcı") },
                                    singleLine = true,
                                    colors = hiremcoTextFieldColors(),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = xtreamPass,
                                    onValueChange = { xtreamPass = it },
                                    label = { Text("Şifre") },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    colors = hiremcoTextFieldColors(),
                                    modifier = Modifier.weight(1f)
                                )
                                HiremcoPrimaryButton(
                                    text = if (isLoading) "Bağlanıyor..." else "Bağlan",
                                    enabled = !isLoading,
                                    onClick = { loadXtreamSource() }
                                )
                            }
                        }
                        else -> {
                            QrImportSection(
                                onPayloadDetected = { payload -> handleQrPayload(payload) },
                                onError = { errMsg -> statusMessage = errMsg }
                            )
                        }
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = HiremcoColors.PanelDark,
                border = BorderStroke(1.dp, HiremcoColors.BorderLine),
                modifier = Modifier
                    .width(185.dp)
                    .fillMaxHeight()
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Ara...", style = MaterialTheme.typography.bodySmall) },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                tint = HiremcoColors.AccentGold,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.size(20.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Clear,
                                        contentDescription = "Temizle",
                                        tint = HiremcoColors.TextMuted,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        colors = hiremcoTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(categories, key = { it }) { category ->
                            val isSelected = selectedCategory == category
                            var isFocused by remember { mutableStateOf(false) }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        when {
                                            isSelected -> HiremcoColors.SelectedBlue
                                            isFocused -> HiremcoColors.PanelElevated
                                            else -> Color.Transparent
                                        }
                                    )
                                    .border(
                                        width = if (isFocused) 1.5.dp else 0.dp,
                                        color = if (isFocused) HiremcoColors.AccentGold else Color.Transparent,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .onFocusChanged { isFocused = it.isFocused }
                                    .focusable()
                                    .clickable { selectedCategory = category }
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = category,
                                    color = if (isSelected || isFocused) HiremcoColors.TextPrimary else HiremcoColors.TextMuted,
                                    fontWeight = if (isSelected || isFocused) FontWeight.Bold else FontWeight.Normal,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (selectedMediaType == MediaType.LIVE) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = HiremcoColors.PanelDark,
                    border = BorderStroke(1.dp, HiremcoColors.BorderLine),
                    modifier = Modifier
                        .weight(1.15f)
                        .fillMaxHeight()
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = selectedCategory,
                                color = HiremcoColors.AccentGold,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${filteredItems.size} Kanal",
                                color = HiremcoColors.TextMuted,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(filteredItems, key = { _, ch -> ch.id }) { index, channel ->
                                val isPlaying = activeItemId == channel.id
                                val isFav = favoriteIds.contains(channel.id)
                                var isFocused by remember { mutableStateOf(false) }
                                val numStr = String.format(Locale.US, "%04d", index + 1)

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            when {
                                                isFocused -> HiremcoColors.PanelElevated
                                                isPlaying -> HiremcoColors.SelectedBlue.copy(alpha = 0.75f)
                                                else -> Color.White.copy(alpha = 0.03f)
                                            }
                                        )
                                        .border(
                                            width = if (isFocused) 1.5.dp else 1.dp,
                                            color = when {
                                                isFocused -> HiremcoColors.AccentGold
                                                isPlaying -> HiremcoColors.AccentCyan
                                                else -> Color.Transparent
                                            },
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .onFocusChanged { isFocused = it.isFocused }
                                        .focusable()
                                        .clickable { onItemClicked(channel) }
                                        .padding(horizontal = 8.dp, vertical = 7.dp)
                                ) {
                                    Text(
                                        text = numStr,
                                        color = if (isPlaying || isFocused) HiremcoColors.AccentGold else HiremcoColors.AccentCyan,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color.White.copy(alpha = 0.08f))
                                    ) {
                                        if (!channel.logoUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = channel.logoUrl,
                                                contentDescription = channel.name,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.LiveTv,
                                                contentDescription = null,
                                                tint = HiremcoColors.AccentCyan,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = channel.name,
                                        color = HiremcoColors.TextPrimary,
                                        fontWeight = if (isPlaying || isFocused) FontWeight.Bold else FontWeight.Normal,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { favoriteIds = TvStorage.toggleFavorite(context, channel.id) },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            contentDescription = "Favori",
                                            tint = if (isFav) HiremcoColors.AccentGold else HiremcoColors.TextMuted,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = HiremcoColors.PanelDark,
                    border = BorderStroke(1.dp, HiremcoColors.BorderLine),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black)
                                .border(1.5.dp, HiremcoColors.AccentCyan.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        ) {
                            AndroidView(
                                factory = { ctx: Context ->
                                    PlayerView(ctx).apply {
                                        player = exoPlayer
                                        useController = true
                                        keepScreenOn = true
                                        resizeMode = resizeModes[resizeModeIndex].first
                                        setFullscreenButtonClickListener { isFull ->
                                            isFullscreenPlayer = isFull
                                        }
                                        layoutParams = FrameLayout.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                    }
                                },
                                update = { playerView ->
                                    playerView.keepScreenOn = true
                                    playerView.resizeMode = resizeModes[resizeModeIndex].first
                                    playerView.setFullscreenButtonClickListener { isFull ->
                                        isFullscreenPlayer = isFull
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = HiremcoColors.PanelElevated,
                            border = BorderStroke(1.dp, HiremcoColors.BorderLine),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = activeTitle ?: "Kanal Bekleniyor",
                                        color = HiremcoColors.TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (!activeStreamUrl.isNullOrBlank()) HiremcoColors.AccentGreen
                                                    else HiremcoColors.AccentRed
                                                )
                                        )
                                        Text(
                                            text = if (!activeStreamUrl.isNullOrBlank()) "CANLI" else "YOK",
                                            color = HiremcoColors.AccentGreen,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Paket: $activeGroup",
                                    color = HiremcoColors.AccentCyan,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    HiremcoChip(
                                        label = "Büyüt",
                                        icon = Icons.Default.Fullscreen,
                                        onClick = {
                                            isFullscreenPlayer = true
                                            osdTriggerCount++
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    HiremcoChip(
                                        label = resizeModes[resizeModeIndex].second.removePrefix("Oran: "),
                                        icon = Icons.Default.AspectRatio,
                                        onClick = { resizeModeIndex = (resizeModeIndex + 1) % resizeModes.size },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = HiremcoColors.PanelDark,
                    border = BorderStroke(1.dp, HiremcoColors.BorderLine),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 122.dp),
                        contentPadding = PaddingValues(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filteredItems, key = { it.id }) { vod ->
                            var isFocused by remember { mutableStateOf(false) }

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isFocused) HiremcoColors.PanelElevated else Color.White.copy(alpha = 0.04f),
                                border = BorderStroke(
                                    width = if (isFocused) 2.dp else 1.dp,
                                    color = if (isFocused) HiremcoColors.AccentGold else HiremcoColors.BorderLine
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { isFocused = it.isFocused }
                                    .focusable()
                                    .clickable { onItemClicked(vod) }
                            ) {
                                Column {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(155.dp)
                                            .background(HiremcoColors.PanelElevated)
                                    ) {
                                        if (!vod.logoUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = vod.logoUrl,
                                                contentDescription = vod.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = if (vod.mediaType == MediaType.MOVIE) Icons.Default.Movie else Icons.Default.VideoLibrary,
                                                contentDescription = null,
                                                tint = HiremcoColors.AccentGold,
                                                modifier = Modifier
                                                    .align(Alignment.Center)
                                                    .size(34.dp)
                                            )
                                        }

                                        if (!vod.rating.isNullOrBlank()) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(6.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(Color.Black.copy(alpha = 0.78f))
                                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Star,
                                                    contentDescription = null,
                                                    tint = HiremcoColors.AccentGold,
                                                    modifier = Modifier.size(11.dp)
                                                )
                                                Spacer(modifier = Modifier.width(2.dp))
                                                Text(
                                                    text = vod.rating,
                                                    color = HiremcoColors.AccentGold,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }

                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text(
                                            text = vod.name,
                                            color = HiremcoColors.TextPrimary,
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = vod.releaseYear ?: vod.group,
                                            color = HiremcoColors.AccentCyan,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HiremcoNavPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(
                when {
                    selected -> HiremcoColors.SelectedBlue
                    isFocused -> HiremcoColors.PanelElevated
                    else -> HiremcoColors.PanelDark
                }
            )
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = when {
                    isFocused -> HiremcoColors.AccentGold
                    selected -> HiremcoColors.AccentCyan
                    else -> HiremcoColors.BorderLine
                },
                shape = RoundedCornerShape(20.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            color = if (selected || isFocused) HiremcoColors.TextPrimary else HiremcoColors.TextMuted,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1
        )
    }
}

@Composable
private fun HiremcoChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    var isFocused by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (isFocused) HiremcoColors.SelectedBlue else HiremcoColors.PanelElevated)
            .border(
                width = if (isFocused) 1.5.dp else 1.dp,
                color = if (isFocused) HiremcoColors.AccentGold else HiremcoColors.BorderLine,
                shape = RoundedCornerShape(8.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable(enabled = enabled)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isFocused) HiremcoColors.AccentGold else HiremcoColors.AccentCyan,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            color = HiremcoColors.TextPrimary,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun HiremcoPrimaryButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = HiremcoColors.SelectedBlue,
            contentColor = Color.White
        ),
        modifier = Modifier
            .height(52.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .then(
                if (isFocused) {
                    Modifier.border(2.dp, HiremcoColors.AccentGold, RoundedCornerShape(8.dp))
                } else {
                    Modifier
                }
            )
    ) {
        Text(text = text, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun hiremcoTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = HiremcoColors.TextPrimary,
    unfocusedTextColor = HiremcoColors.TextPrimary,
    focusedBorderColor = HiremcoColors.AccentCyan,
    unfocusedBorderColor = HiremcoColors.BorderLine,
    focusedLabelColor = HiremcoColors.AccentGold,
    unfocusedLabelColor = HiremcoColors.TextMuted,
    cursorColor = HiremcoColors.AccentGold,
    focusedContainerColor = HiremcoColors.BgTop,
    unfocusedContainerColor = HiremcoColors.BgTop
)
