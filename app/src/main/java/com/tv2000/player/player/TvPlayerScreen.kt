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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private object TvUiTheme {
    val BgStart = Color(0xFF070C18)
    val BgEnd = Color(0xFF0C1528)
    val RailBg = Color(0xFF0A1120)
    val CardBg = Color(0xFF111B30)
    val CardFocusBg = Color(0xFF1A2A4A)
    val FocusBlue = Color(0xFF1E40AF)
    val CyanAccent = Color(0xFF38BDF8)
    val GoldAccent = Color(0xFFFBBF24)
    val TextMain = Color(0xFFF8FAFC)
    val TextSub = Color(0xFF94A3B8)
    val LineColor = Color(0xFF1E3252)
}

private enum class TvSection(val label: String) {
    HOME("Ana Sayfa"),
    LIVE("Canlı TV"),
    MOVIES("Filmler"),
    SERIES("Diziler"),
    SETTINGS("Ayarlar")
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

    var activeSection by remember {
        mutableStateOf(if (initialChannels.isEmpty()) TvSection.SETTINGS else TvSection.HOME)
    }
    var selectedTab by remember { mutableIntStateOf(savedTab) }
    var m3uUrl by remember { mutableStateOf(savedM3u) }

    var xtreamHost by remember { mutableStateOf(savedXtream.host) }
    var xtreamUser by remember { mutableStateOf(savedXtream.username) }
    var xtreamPass by remember { mutableStateOf(savedXtream.password) }

    var allItems by remember { mutableStateOf(initialChannels) }
    var favoriteIds by remember { mutableStateOf(TvStorage.getFavoriteIds(context)) }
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
                ?: "ULUSAL"
        )
    }
    var activeLogo by remember {
        mutableStateOf(
            initialChannels.find { it.id == initialLastId }?.logoUrl
                ?: initialChannels.firstOrNull { it.mediaType == MediaType.LIVE }?.logoUrl
        )
    }
    var activeStreamUrl by remember {
        mutableStateOf(
            initialChannels.find { it.id == initialLastId }?.streamUrl
                ?: initialChannels.firstOrNull { it.mediaType == MediaType.LIVE && it.streamUrl.isNotBlank() }?.streamUrl
        )
    }
    var activeItemId by remember { mutableStateOf(initialLastId) }

    var selectedCategory by remember { mutableStateOf("Tümü") }
    var searchQuery by remember { mutableStateOf("") }
    var showSearchBar by remember { mutableStateOf(false) }

    var isLivePlayerActive by remember { mutableStateOf(false) }
    var showLiveSideMenu by remember { mutableStateOf(false) }
    var showChannelOsd by remember { mutableStateOf(false) }
    var osdCounter by remember { mutableIntStateOf(0) }
    var resizeModeIndex by remember { mutableIntStateOf(1) }

    var isLoading by remember { mutableStateOf(false) }
    var clockText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf("") }
    var statusMessage by remember {
        mutableStateOf(
            if (initialChannels.isNotEmpty()) "${initialChannels.size} içerik hazır"
            else "Liste eklemek için Ayarlar menüsünü açın"
        )
    }

    val resizeModes = listOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT to "16:9",
        AspectRatioFrameLayout.RESIZE_MODE_FILL to "Tam Sığdır",
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Yakınlaştır"
    )

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = false
        }
    }

    fun clearScreenWakeLock() {
        activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    fun setScreenWakeLock(active: Boolean) {
        if (active) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            clearScreenWakeLock()
        }
    }

    fun stopLivePlayback() {
        exoPlayer.playWhenReady = false
        exoPlayer.pause()
        exoPlayer.stop()
        clearScreenWakeLock()
    }

    fun playLiveChannel(item: TvChannel, openPlayer: Boolean = true) {
        if (item.streamUrl.isBlank()) return
        activeItemId = item.id
        activeTitle = item.name
        activeGroup = item.group.ifBlank { "ULUSAL" }
        activeLogo = item.logoUrl
        activeStreamUrl = item.streamUrl
        TvStorage.saveLastChannelId(context, item.id)

        if (openPlayer) {
            isLivePlayerActive = true
            showLiveSideMenu = false
        }
        osdCounter++
        statusMessage = "Yayında: ${item.name}"
        exoPlayer.setMediaItem(MediaItem.fromUri(item.streamUrl))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        exoPlayer.play()
    }

    val liveChannelsAll = remember(allItems) {
        allItems.filter { it.mediaType == MediaType.LIVE && it.streamUrl.isNotBlank() }
    }

    val liveCategories = remember(liveChannelsAll, favoriteIds) {
        val list = mutableListOf("Tümü")
        if (liveChannelsAll.any { favoriteIds.contains(it.id) }) {
            list.add("Favorite")
        }
        list.addAll(liveChannelsAll.map { it.group.ifBlank { "DİĞER" } }.distinct())
        list
    }

    val visibleLiveChannels = remember(liveChannelsAll, selectedCategory, searchQuery, favoriteIds) {
        liveChannelsAll.filter { ch ->
            val catOk = when (selectedCategory) {
                "Tümü" -> true
                "Favorite" -> favoriteIds.contains(ch.id)
                else -> (ch.group.ifBlank { "DİĞER" }) == selectedCategory
            }
            val qOk = searchQuery.isBlank() || ch.name.contains(searchQuery.trim(), ignoreCase = true)
            catOk && qOk
        }
    }

    fun zapLiveChannel(delta: Int) {
        val pool = if (visibleLiveChannels.isNotEmpty()) visibleLiveChannels else liveChannelsAll
        if (pool.isEmpty()) return
        val idx = pool.indexOfFirst { it.id == activeItemId }
        val nextIdx = if (idx == -1) 0 else (idx + delta + pool.size) % pool.size
        playLiveChannel(pool[nextIdx], openPlayer = true)
    }

    fun onVodSelected(vod: TvChannel) {
        if (vod.mediaType == MediaType.MOVIE || vod.mediaType == MediaType.SERIES) {
            stopLivePlayback()
            isLivePlayerActive = false
            detailItem = vod
        }
    }

    fun applyLoadedItems(newItems: List<TvChannel>) {
        allItems = newItems
        TvStorage.saveChannels(context, newItems)
        selectedCategory = "Tümü"
        searchQuery = ""
        detailItem = null
        stopLivePlayback()
        isLivePlayerActive = false

        if (newItems.isNotEmpty()) {
            activeSection = TvSection.HOME
            val firstLive = newItems.firstOrNull { it.mediaType == MediaType.LIVE && it.streamUrl.isNotBlank() }
            if (firstLive != null) {
                activeItemId = firstLive.id
                activeTitle = firstLive.name
                activeGroup = firstLive.group.ifBlank { "ULUSAL" }
                activeLogo = firstLive.logoUrl
                activeStreamUrl = firstLive.streamUrl
            }
            val liveCount = newItems.count { it.mediaType == MediaType.LIVE }
            val movieCount = newItems.count { it.mediaType == MediaType.MOVIE }
            val seriesCount = newItems.count { it.mediaType == MediaType.SERIES }
            statusMessage = "Canlı: $liveCount • Film: $movieCount • Dizi: $seriesCount"
        } else {
            statusMessage = "İçerik bulunamadı"
        }
    }

    fun normalizeXtreamHost(rawHost: String): String {
        val trimmed = rawHost.trim().removeSuffix("/")
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    fun loadM3u(url: String = m3uUrl) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) {
            statusMessage = "M3U8 veya M3U bağlantısı girin"
            return
        }
        m3uUrl = cleanUrl
        scope.launch {
            isLoading = true
            statusMessage = "M3U8 listesi yenileniyor..."
            TvStorage.saveSourceSettings(context, 0, cleanUrl, XtreamConfig(xtreamHost, xtreamUser, xtreamPass))
            try {
                val list = withContext(Dispatchers.IO) {
                    PlaylistParser.loadFromM3uOrStreamUrl(cleanUrl)
                }
                applyLoadedItems(list)
            } catch (t: Throwable) {
                statusMessage = "Yenileme hatası: ${t.localizedMessage ?: t.message ?: t::class.simpleName}"
            } finally {
                isLoading = false
            }
        }
    }

    fun loadXtream(cfg: XtreamConfig = XtreamConfig(xtreamHost, xtreamUser, xtreamPass)) {
        val cleanCfg = XtreamConfig(
            host = normalizeXtreamHost(cfg.host),
            username = cfg.username.trim(),
            password = cfg.password.trim()
        )
        if (cleanCfg.host.isBlank() || cleanCfg.username.isBlank() || cleanCfg.password.isBlank()) {
            statusMessage = "Xtream için Sunucu URL, Kullanıcı ve Şifre girin"
            return
        }
        xtreamHost = cleanCfg.host
        xtreamUser = cleanCfg.username
        xtreamPass = cleanCfg.password

        scope.launch {
            isLoading = true
            statusMessage = "Xtream listesi yenileniyor..."
            TvStorage.saveSourceSettings(context, 1, m3uUrl, cleanCfg)
            try {
                val list = withContext(Dispatchers.IO) {
                    PlaylistParser.loadFromXtream(cleanCfg)
                }
                applyLoadedItems(list)
            } catch (t: Throwable) {
                statusMessage = "Yenileme hatası: ${t.localizedMessage ?: t.message ?: t::class.simpleName}"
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
                loadM3u(payload.url)
            }
            is QrImportPayload.Xtream -> {
                xtreamHost = payload.config.host
                xtreamUser = payload.config.username
                xtreamPass = payload.config.password
                selectedTab = 1
                loadXtream(payload.config)
            }
        }
    }

    BackHandler(
        enabled = detailItem != null || showLiveSideMenu || isLivePlayerActive || showSearchBar || activeSection != TvSection.HOME
    ) {
        when {
            detailItem != null -> detailItem = null
            showLiveSideMenu -> showLiveSideMenu = false
            isLivePlayerActive -> {
                stopLivePlayback()
                isLivePlayerActive = false
            }
            showSearchBar -> {
                showSearchBar = false
                searchQuery = ""
            }
            activeSection != TvSection.HOME -> {
                selectedCategory = "Tümü"
                activeSection = TvSection.HOME
            }
        }
    }

    LaunchedEffect(Unit) {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val dateFmt = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
        while (true) {
            val now = Date()
            clockText = timeFmt.format(now)
            dateText = dateFmt.format(now)
            delay(15_000L)
        }
    }

    LaunchedEffect(osdCounter) {
        if (osdCounter > 0) {
            showChannelOsd = true
            delay(4500L)
            showChannelOsd = false
        }
    }

    LaunchedEffect(isLivePlayerActive, detailItem) {
        val activeFullscreen = isLivePlayerActive && detailItem == null
        onFullscreenChange(activeFullscreen)
        if (!activeFullscreen) {
            stopLivePlayback()
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                statusMessage = "Yayın Hatası: ${error.errorCodeName}"
                clearScreenWakeLock()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && (!isLivePlayerActive || detailItem != null)) {
                    stopLivePlayback()
                } else {
                    setScreenWakeLock(isPlaying && isLivePlayerActive && detailItem == null)
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            stopLivePlayback()
            onFullscreenChange(false)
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

    if (isLivePlayerActive) {
        val pool = if (visibleLiveChannels.isNotEmpty()) visibleLiveChannels else liveChannelsAll
        val currentIdx = pool.indexOfFirst { it.id == activeItemId }.coerceAtLeast(0)
        val chCode = String.format(Locale.US, "%03d", currentIdx + 1)
        val catTotal = liveCategories.size.coerceAtLeast(1)
        val catCurrent = (liveCategories.indexOf(selectedCategory).coerceAtLeast(0) + 1)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onPreviewKeyEvent { ev ->
                    if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                        when (ev.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                                if (!showLiveSideMenu) {
                                    zapLiveChannel(-1)
                                    true
                                } else false
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                                if (!showLiveSideMenu) {
                                    zapLiveChannel(1)
                                    true
                                } else false
                            }
                            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                                if (!showLiveSideMenu) {
                                    showLiveSideMenu = true
                                    true
                                } else false
                            }
                            KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_MENU -> {
                                osdCounter++
                                true
                            }
                            else -> false
                        }
                    } else false
                }
        ) {
            AndroidView(
                factory = { ctx: Context ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        keepScreenOn = true
                        resizeMode = resizeModes[resizeModeIndex].first
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { pv ->
                    pv.keepScreenOn = true
                    pv.resizeMode = resizeModes[resizeModeIndex].first
                },
                modifier = Modifier
                    .fillMaxSize()
                    .clickable {
                        if (!showLiveSideMenu) showLiveSideMenu = true
                        else osdCounter++
                    }
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(14.dp)
            ) {
                TopPillAction(
                    label = resizeModes[resizeModeIndex].second,
                    icon = Icons.Default.AspectRatio,
                    onClick = { resizeModeIndex = (resizeModeIndex + 1) % resizeModes.size }
                )
                TopPillAction(
                    label = if (showLiveSideMenu) "Menüyü Kapat" else "Kanal Listesi",
                    icon = Icons.Default.LiveTv,
                    onClick = { showLiveSideMenu = !showLiveSideMenu }
                )
            }

            AnimatedVisibility(
                visible = showLiveSideMenu,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight(0.84f)
                    .fillMaxWidth(0.68f)
                    .padding(start = 16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xE60B1324))
                        .border(1.5.dp, TvUiTheme.CyanAccent, RoundedCornerShape(10.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .width(155.dp)
                                .fillMaxHeight()
                                .background(Color(0xF0080E1A))
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "Kategori [$catCurrent/$catTotal]",
                                color = TvUiTheme.TextMain,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                items(liveCategories, key = { it }) { cat ->
                                    val sel = selectedCategory == cat
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (sel) TvUiTheme.FocusBlue else Color.Transparent)
                                            .clickable { selectedCategory = cat }
                                            .padding(horizontal = 8.dp, vertical = 7.dp)
                                    ) {
                                        Text(
                                            text = cat.uppercase(Locale.getDefault()),
                                            color = if (sel) TvUiTheme.TextMain else TvUiTheme.TextSub,
                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(8.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.End,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp)
                            ) {
                                Text(
                                    text = "[${(currentIdx + 1).coerceAtMost(pool.size)}/${pool.size}]",
                                    color = TvUiTheme.GoldAccent,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                itemsIndexed(pool, key = { _, ch -> ch.id }) { idx, ch ->
                                    val isCur = ch.id == activeItemId
                                    val noStr = String.format(Locale.US, "%04d", idx + 1)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (isCur) TvUiTheme.FocusBlue else Color.White.copy(alpha = 0.03f))
                                            .clickable { playLiveChannel(ch, openPlayer = true) }
                                            .padding(horizontal = 8.dp, vertical = 7.dp)
                                    ) {
                                        if (!ch.logoUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = ch.logoUrl,
                                                contentDescription = ch.name,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.size(22.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }
                                        Text(
                                            text = "$noStr ${ch.name}",
                                            color = if (isCur) TvUiTheme.TextMain else TvUiTheme.TextSub,
                                            fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF070C16))
                            .padding(vertical = 6.dp, horizontal = 8.dp)
                    ) {
                        FooterBadge(dotColor = TvUiTheme.GoldAccent, text = "Favori Liste") {
                            selectedCategory = if (selectedCategory == "Favorite") "Tümü" else "Favorite"
                        }
                        FooterBadge(dotColor = Color(0xFF22C55E), text = "Favorite") {
                            activeItemId?.let { id ->
                                favoriteIds = TvStorage.toggleFavorite(context, id)
                            }
                        }
                        FooterBadge(dotColor = TvUiTheme.GoldAccent, text = "Ara") {
                            stopLivePlayback()
                            showLiveSideMenu = false
                            isLivePlayerActive = false
                            activeSection = TvSection.LIVE
                            showSearchBar = true
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = showChannelOsd && !showLiveSideMenu,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(14.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xE8080E1A),
                    border = BorderStroke(1.dp, TvUiTheme.LineColor)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .padding(4.dp)
                        ) {
                            if (!activeLogo.isNullOrBlank()) {
                                AsyncImage(
                                    model = activeLogo,
                                    contentDescription = activeTitle,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.LiveTv,
                                    contentDescription = null,
                                    tint = TvUiTheme.CyanAccent,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "$chCode | ${activeTitle ?: "KANAL"}",
                                color = TvUiTheme.TextMain,
                                fontWeight = FontWeight.ExtraBold,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "EPG Bilgisi Yok",
                                color = TvUiTheme.TextSub,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "Kategori: $activeGroup",
                                color = TvUiTheme.CyanAccent,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = clockText,
                                color = TvUiTheme.TextMain,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = dateText,
                                color = TvUiTheme.TextSub,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = resizeModes[resizeModeIndex].second,
                                color = TvUiTheme.GoldAccent,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
        return
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.horizontalGradient(listOf(TvUiTheme.RailBg, TvUiTheme.BgStart, TvUiTheme.BgEnd)))
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .width(156.dp)
                .fillMaxHeight()
                .background(Color(0x99060A14))
                .padding(horizontal = 10.dp, vertical = 14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 10.dp, start = 4.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Brush.linearGradient(listOf(TvUiTheme.FocusBlue, TvUiTheme.CyanAccent)))
                ) {
                    Text(
                        text = "TV",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "2000TV",
                        color = TvUiTheme.TextMain,
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = statusMessage,
                        color = TvUiTheme.TextSub,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            SideNavItem(
                label = "Canlı TV",
                icon = Icons.Default.LiveTv,
                selected = activeSection == TvSection.LIVE,
                onClick = {
                    selectedCategory = "Tümü"
                    activeSection = TvSection.LIVE
                }
            )
            SideNavItem(
                label = "Filmler",
                icon = Icons.Default.Movie,
                selected = activeSection == TvSection.MOVIES,
                onClick = {
                    selectedCategory = "Tümü"
                    activeSection = TvSection.MOVIES
                }
            )
            SideNavItem(
                label = "Diziler",
                icon = Icons.Default.VideoLibrary,
                selected = activeSection == TvSection.SERIES,
                onClick = {
                    selectedCategory = "Tümü"
                    activeSection = TvSection.SERIES
                }
            )
            SideNavItem(
                label = "Ayarlar",
                icon = Icons.Default.Settings,
                selected = activeSection == TvSection.SETTINGS,
                onClick = { activeSection = TvSection.SETTINGS }
            )

            Spacer(modifier = Modifier.weight(1f))

            if (activeStreamUrl != null) {
                TopPillAction(
                    label = "Yayına Dön",
                    icon = Icons.Default.Fullscreen,
                    onClick = {
                        val url = activeStreamUrl ?: return@TopPillAction
                        isLivePlayerActive = true
                        osdCounter++
                        exoPlayer.setMediaItem(MediaItem.fromUri(url))
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = true
                        exoPlayer.play()
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
            ) {
                Text(
                    text = when (activeSection) {
                        TvSection.HOME -> "2000TV VİTRİN"
                        TvSection.LIVE -> "CANLI TV"
                        TvSection.MOVIES -> "FİLMLER"
                        TvSection.SERIES -> "DİZİLER"
                        TvSection.SETTINGS -> "AYARLAR & LİSTE YÜKLEME"
                    },
                    color = TvUiTheme.TextMain,
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleMedium
                )

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (showSearchBar && activeSection != TvSection.SETTINGS) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Ara...", style = MaterialTheme.typography.bodySmall) },
                            singleLine = true,
                            trailingIcon = {
                                IconButton(onClick = {
                                    searchQuery = ""
                                    showSearchBar = false
                                }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Kapat", tint = TvUiTheme.TextSub)
                                }
                            },
                            modifier = Modifier.width(190.dp)
                        )
                    }

                    if (allItems.isNotEmpty() && activeSection != TvSection.SETTINGS) {
                        TopPillAction(
                            label = "Yenile",
                            icon = Icons.Default.Refresh,
                            enabled = !isLoading,
                            onClick = { if (selectedTab == 1) loadXtream() else loadM3u() }
                        )
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = clockText,
                            color = TvUiTheme.TextMain,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = dateText,
                            color = TvUiTheme.TextSub,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            when (activeSection) {
                TvSection.HOME -> {
                    val recentMovies = remember(allItems) {
                        allItems.filter { it.mediaType == MediaType.MOVIE }.take(12)
                    }
                    val recentSeries = remember(allItems) {
                        allItems.filter { it.mediaType == MediaType.SERIES }.take(12)
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Text(
                            text = "Yeni Eklenen Filmler",
                            color = TvUiTheme.TextMain,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (recentMovies.isEmpty()) {
                            EmptyHintCard("Henüz film listesi yüklenmedi. Ayarlar bölümünden M3U8 veya Xtream ekleyebilirsiniz.")
                        } else {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                items(recentMovies, key = { it.id }) { movie ->
                                    PosterCard(item = movie, onClick = { onVodSelected(movie) })
                                }
                            }
                        }

                        Text(
                            text = "Yeni Eklenen Diziler",
                            color = TvUiTheme.TextMain,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (recentSeries.isEmpty()) {
                            EmptyHintCard("Henüz dizi listesi yüklenmedi.")
                        } else {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                items(recentSeries, key = { it.id }) { series ->
                                    PosterCard(item = series, onClick = { onVodSelected(series) })
                                }
                            }
                        }
                    }
                }

                TvSection.LIVE -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .width(175.dp)
                                .fillMaxHeight()
                        ) {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(liveCategories, key = { it }) { cat ->
                                    val sel = selectedCategory == cat
                                    CategoryRowItem(
                                        label = cat,
                                        selected = sel,
                                        onClick = { selectedCategory = cat }
                                    )
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                itemsIndexed(visibleLiveChannels, key = { _, ch -> ch.id }) { idx, ch ->
                                    val isFav = favoriteIds.contains(ch.id)
                                    val num = String.format(Locale.US, "%04d", idx + 1)
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (ch.id == activeItemId) TvUiTheme.FocusBlue.copy(alpha = 0.7f) else TvUiTheme.CardBg,
                                        border = BorderStroke(1.dp, TvUiTheme.LineColor),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { playLiveChannel(ch, openPlayer = true) }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                        ) {
                                            Text(
                                                text = num,
                                                color = TvUiTheme.GoldAccent,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Text(
                                                text = ch.name,
                                                color = TvUiTheme.TextMain,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(
                                                onClick = { favoriteIds = TvStorage.toggleFavorite(context, ch.id) },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                                    contentDescription = "Favori",
                                                    tint = if (isFav) TvUiTheme.GoldAccent else TvUiTheme.TextSub,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.End,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp)
                            ) {
                                FooterBadge(dotColor = TvUiTheme.GoldAccent, text = "Ara") {
                                    showSearchBar = !showSearchBar
                                }
                            }
                        }
                    }
                }

                TvSection.MOVIES, TvSection.SERIES -> {
                    val targetType = if (activeSection == TvSection.MOVIES) MediaType.MOVIE else MediaType.SERIES
                    val poolByType = remember(allItems, targetType) {
                        allItems.filter { it.mediaType == targetType }
                    }
                    val vodCategories = remember(poolByType, favoriteIds) {
                        val list = mutableListOf("Tümü")
                        if (poolByType.any { favoriteIds.contains(it.id) }) list.add("Favorite")
                        list.addAll(poolByType.map { it.group.ifBlank { "GENEL" } }.distinct())
                        list
                    }
                    val gridItems = remember(poolByType, selectedCategory, searchQuery, favoriteIds) {
                        poolByType.filter { item ->
                            val cOk = when (selectedCategory) {
                                "Tümü" -> true
                                "Favorite" -> favoriteIds.contains(item.id)
                                else -> (item.group.ifBlank { "GENEL" }) == selectedCategory
                            }
                            val qOk = searchQuery.isBlank() || item.name.contains(searchQuery.trim(), ignoreCase = true)
                            cOk && qOk
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Column(
                            modifier = Modifier
                                .width(175.dp)
                                .fillMaxHeight()
                        ) {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(vodCategories, key = { it }) { cat ->
                                    CategoryRowItem(
                                        label = cat,
                                        selected = selectedCategory == cat,
                                        onClick = { selectedCategory = cat }
                                    )
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 116.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                items(gridItems, key = { it.id }) { vod ->
                                    PosterCard(
                                        item = vod,
                                        onClick = { onVodSelected(vod) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.End,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp)
                            ) {
                                FooterBadge(dotColor = TvUiTheme.GoldAccent, text = "Ara") {
                                    showSearchBar = !showSearchBar
                                }
                            }
                        }
                    }
                }

                TvSection.SETTINGS -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = TvUiTheme.CardBg,
                        border = BorderStroke(1.dp, TvUiTheme.LineColor),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TopPillAction(
                                    label = "M3U8 / M3U",
                                    icon = Icons.Default.LiveTv,
                                    onClick = { selectedTab = 0 }
                                )
                                TopPillAction(
                                    label = "Xtream Codes",
                                    icon = Icons.Default.Settings,
                                    onClick = { selectedTab = 1 }
                                )
                                TopPillAction(
                                    label = "QR Kod ile Aktar",
                                    icon = Icons.Default.Fullscreen,
                                    onClick = { selectedTab = 2 }
                                )
                            }

                            when (selectedTab) {
                                0 -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = m3uUrl,
                                            onValueChange = { m3uUrl = it },
                                            label = { Text("M3U8 veya M3U Bağlantısı") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            enabled = !isLoading,
                                            onClick = { loadM3u() },
                                            colors = ButtonDefaults.buttonColors(containerColor = TvUiTheme.FocusBlue)
                                        ) {
                                            Text(if (isLoading) "Yükleniyor..." else "Listeyi Aç", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                1 -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = xtreamHost,
                                            onValueChange = { xtreamHost = it },
                                            label = { Text("Sunucu URL") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1.3f)
                                        )
                                        OutlinedTextField(
                                            value = xtreamUser,
                                            onValueChange = { xtreamUser = it },
                                            label = { Text("Kullanıcı") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = xtreamPass,
                                            onValueChange = { xtreamPass = it },
                                            label = { Text("Şifre") },
                                            singleLine = true,
                                            visualTransformation = PasswordVisualTransformation(),
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            enabled = !isLoading,
                                            onClick = { loadXtream() },
                                            colors = ButtonDefaults.buttonColors(containerColor = TvUiTheme.FocusBlue)
                                        ) {
                                            Text(if (isLoading) "Bağlanıyor..." else "Bağlan", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                else -> {
                                    QrImportSection(
                                        onPayloadDetected = { payload -> handleQrPayload(payload) },
                                        onError = { msg -> statusMessage = msg }
                                    )
                                }
                            }

                            Text(
                                text = statusMessage,
                                color = TvUiTheme.GoldAccent,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SideNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    selected -> TvUiTheme.FocusBlue
                    focused -> TvUiTheme.CardFocusBg
                    else -> Color.Transparent
                }
            )
            .border(
                width = if (focused) 1.5.dp else 0.dp,
                color = if (focused) TvUiTheme.GoldAccent else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected || focused) TvUiTheme.GoldAccent else TvUiTheme.TextSub,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            color = if (selected || focused) TvUiTheme.TextMain else TvUiTheme.TextSub,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1
        )
    }
}

@Composable
private fun CategoryRowItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(7.dp))
            .background(
                when {
                    selected -> TvUiTheme.FocusBlue
                    focused -> TvUiTheme.CardFocusBg
                    else -> TvUiTheme.CardBg.copy(alpha = 0.55f)
                }
            )
            .border(
                width = if (focused) 1.5.dp else 1.dp,
                color = if (focused) TvUiTheme.GoldAccent else TvUiTheme.LineColor,
                shape = RoundedCornerShape(7.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = if (selected || focused) TvUiTheme.TextMain else TvUiTheme.TextSub,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Normal,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PosterCard(
    item: TvChannel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = TvUiTheme.CardBg,
        border = BorderStroke(
            width = if (focused) 2.dp else 1.dp,
            color = if (focused) TvUiTheme.GoldAccent else TvUiTheme.LineColor
        ),
        modifier = modifier
            .width(114.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .background(TvUiTheme.CardFocusBg)
            ) {
                if (!item.logoUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = item.logoUrl,
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Movie,
                        contentDescription = null,
                        tint = TvUiTheme.GoldAccent,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(30.dp)
                    )
                }

                if (!item.rating.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.Black.copy(alpha = 0.78f))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = TvUiTheme.GoldAccent,
                            modifier = Modifier.size(11.dp)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = item.rating,
                            color = TvUiTheme.GoldAccent,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Text(
                text = item.name,
                color = TvUiTheme.TextMain,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun EmptyHintCard(text: String) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = TvUiTheme.CardBg,
        border = BorderStroke(1.dp, TvUiTheme.LineColor),
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(12.dp)) {
            Text(text = text, color = TvUiTheme.TextSub, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun TopPillAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = TvUiTheme.CardFocusBg,
        border = BorderStroke(1.dp, TvUiTheme.LineColor),
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = TvUiTheme.CyanAccent,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                color = TvUiTheme.TextMain,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun FooterBadge(
    dotColor: Color,
    text: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(dotColor)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = text,
            color = TvUiTheme.TextMain,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold
        )
    }
}
