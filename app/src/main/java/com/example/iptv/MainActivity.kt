package com.example.iptv

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import com.example.iptv.model.EpisodeItem
import com.example.iptv.model.MediaContentType
import com.example.iptv.model.PlayerQualityMode
import com.example.iptv.model.StreamItem
import com.example.iptv.network.LocalQrServer
import com.example.iptv.network.PlaylistLoader
import com.example.iptv.ui.generateQrBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private fun Modifier.tvFocusHighlight(
    isFocused: Boolean,
    isActive: Boolean = false,
    idleBg: Color = Color.Transparent,
    idleBorder: Color = Color.Transparent,
    cornerRadius: Int = 8
): Modifier {
    val shape = RoundedCornerShape(cornerRadius.dp)
    val bgBrush = when {
        isFocused -> Brush.horizontalGradient(
            listOf(Color(0xFF38BDF8), Color(0xFF0284C7))
        )
        isActive -> Brush.horizontalGradient(
            listOf(Color(0xFF1D4ED8), Color(0xFF2563EB))
        )
        else -> Brush.horizontalGradient(listOf(idleBg, idleBg))
    }
    val borderColor = when {
        isFocused -> Color(0xFFE0F2FE)
        isActive -> Color(0xFF60A5FA)
        else -> idleBorder
    }
    val borderWidth = if (isFocused) 2.5.dp else 1.dp

    return this
        .clip(shape)
        .background(bgBrush)
        .border(borderWidth, borderColor, shape)
}

@Composable
private fun PosterImage(
    url: String,
    httpClient: OkHttpClient,
    modifier: Modifier = Modifier
) {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(url) {
        if (url.isBlank()) {
            bitmap = null
            return@LaunchedEffect
        }
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                httpClient.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }.getOrNull()
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF0F172A)),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = "Poster",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text("NO POSTER", color = Color(0xFF64748B), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}

class MainActivity : ComponentActivity() {
    private var qrServer: LocalQrServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("iptv_prefs", Context.MODE_PRIVATE)

        setContent {
            val scope = rememberCoroutineScope()
            val loader = remember { PlaylistLoader() }
            val httpClient = remember { OkHttpClient() }

            // Korunan renk paleti
            val bgDark = Color(0xFF090D16)
            val cardDark = Color(0xFF131A2D)
            val borderDark = Color(0xFF26324E)
            val accentBlue = Color(0xFF3B82F6)
            val focusCyan = Color(0xFF7DD3FC)
            val textMuted = Color(0xFF94A3B8)

            val darkColors = darkColorScheme(
                primary = accentBlue,
                background = bgDark,
                surface = cardDark,
                onPrimary = Color.White,
                onBackground = Color(0xFFF1F5F9),
                onSurface = Color(0xFFF1F5F9)
            )

            var isLoggedIn by remember { mutableStateOf(false) }
            var isFullscreen by remember { mutableStateOf(false) }
            var loginTab by remember { mutableStateOf(0) } // 0: Xtream, 1: M3U8, 2: QR
            var navSection by remember { mutableStateOf("Canlı TV") } // Canlı TV, Filmler, Diziler
            var showSearchBar by remember { mutableStateOf(false) }

            var mode by remember {
                mutableStateOf(
                    if (prefs.getString("mode", "LITE") == "QUALITY") PlayerQualityMode.QUALITY
                    else PlayerQualityMode.LITE
                )
            }
            var itemsAll by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
            var episodes by remember { mutableStateOf<List<EpisodeItem>>(emptyList()) }
            var showEpisodesDialog by remember { mutableStateOf(false) }
            var selectedSeriesName by remember { mutableStateOf("") }

            var recentUrls by remember {
                mutableStateOf(
                    prefs.getString("recent_urls", "").orEmpty()
                        .split("\n").filter { it.isNotBlank() }
                )
            }
            var favoriteUrls by remember {
                mutableStateOf(
                    prefs.getStringSet("favorite_urls", emptySet()).orEmpty().toSet()
                )
            }
            var selectedCategory by remember { mutableStateOf("Tümü") }
            var activeItem by remember { mutableStateOf<StreamItem?>(null) }
            var activePlayUrl by remember { mutableStateOf("") }
            var playerBadge by remember { mutableStateOf("HAZIR") }
            var retryTrigger by remember { mutableIntStateOf(0) }
            var searchQuery by remember { mutableStateOf("") }
            var status by remember { mutableStateOf("Hazır") }
            var isLoading by remember { mutableStateOf(false) }

            var host by remember { mutableStateOf(prefs.getString("host", "http://192.168.1.109:8080").orEmpty()) }
            var user by remember { mutableStateOf(prefs.getString("user", "").orEmpty()) }
            var pass by remember { mutableStateOf(prefs.getString("pass", "").orEmpty()) }
            var m3uInput by remember { mutableStateOf(prefs.getString("m3u_last", "").orEmpty()) }

            // Kumanda Geri tuşu hiyerarşisi: Tam Ekran -> Bölüm Penceresi -> Giriş Ekranı
            BackHandler(enabled = isLoggedIn || showEpisodesDialog || isFullscreen) {
                when {
                    isFullscreen -> isFullscreen = false
                    showEpisodesDialog -> showEpisodesDialog = false
                    isLoggedIn -> isLoggedIn = false
                }
            }

            val trackSelector = remember(mode) {
                DefaultTrackSelector(this).apply {
                    parameters = if (mode == PlayerQualityMode.LITE) {
                        buildUponParameters()
                            .setMaxVideoSize(1280, 720)
                            .setForceLowestBitrate(false)
                            .build()
                    } else {
                        buildUponParameters()
                            .clearVideoSizeConstraints()
                            .build()
                    }
                }
            }

            val loadControl = remember(mode) {
                val minBuf = if (mode == PlayerQualityMode.LITE) 5000 else 2500
                val maxBuf = if (mode == PlayerQualityMode.LITE) 18000 else 30000
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(minBuf, maxBuf, 1500, 3000)
                    .build()
            }

            val exoPlayer = remember(trackSelector, loadControl) {
                ExoPlayer.Builder(this)
                    .setTrackSelector(trackSelector)
                    .setLoadControl(loadControl)
                    .build()
            }

            DisposableEffect(exoPlayer) {
                val listener = object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        playerBadge = when (playbackState) {
                            Player.STATE_BUFFERING -> "YÜKLENİYOR"
                            Player.STATE_READY -> "CANLI"
                            Player.STATE_ENDED -> "BİTTİ"
                            else -> "HAZIR"
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        playerBadge = "YENİLENİYOR"
                        status = "Akış koptu, tekrar deneniyor..."
                        retryTrigger++
                    }
                }
                exoPlayer.addListener(listener)
                onDispose {
                    exoPlayer.removeListener(listener)
                    exoPlayer.release()
                }
            }

            LaunchedEffect(retryTrigger) {
                if (retryTrigger == 0 || activePlayUrl.isBlank() || activePlayUrl.startsWith("series://")) return@LaunchedEffect
                delay(1800)
                exoPlayer.setMediaItem(MediaItem.fromUri(activePlayUrl))
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }

            fun saveFavorites(set: Set<String>) {
                favoriteUrls = set
                prefs.edit().putStringSet("favorite_urls", set).apply()
            }

            fun playUrl(url: String, title: String, poster: String = "", group: String = "", expandOnSame: Boolean = false) {
                val isSameUrl = activePlayUrl == url && url.isNotBlank()
                activePlayUrl = url
                activeItem = StreamItem(
                    id = title,
                    name = title,
                    group = group,
                    url = url,
                    poster = poster
                )
                if (isSameUrl && expandOnSame) {
                    isFullscreen = true
                    if (!exoPlayer.isPlaying) {
                        exoPlayer.playWhenReady = true
                    }
                    return
                }
                playerBadge = "YÜKLENİYOR"
                val updatedRecent = (listOf(url) + recentUrls.filterNot { it == url }).take(40)
                recentUrls = updatedRecent
                prefs.edit().putString("recent_urls", updatedRecent.joinToString("\n")).apply()
                exoPlayer.setMediaItem(MediaItem.fromUri(url))
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }

            fun handleItemSelect(item: StreamItem) {
                val isSameItem = activeItem?.url == item.url && item.url.isNotBlank()
                activeItem = item
                if (item.mediaType == MediaContentType.SERIES && item.url.startsWith("series://")) {
                    selectedSeriesName = item.name
                    status = "Bölümler yükleniyor..."
                    scope.launch {
                        val eps = loader.loadSeriesEpisodes(host, user, pass, item.id)
                        episodes = eps
                        showEpisodesDialog = true
                        status = "${item.name}: ${eps.size} bölüm"
                    }
                } else {
                    playUrl(
                        url = item.url,
                        title = item.name,
                        poster = item.poster,
                        group = item.group,
                        expandOnSame = isSameItem
                    )
                }
            }

            fun applyPayload(payload: String) {
                val trimmed = payload.trim()
                if (trimmed.isEmpty()) return
                isLoading = true

                if (trimmed.startsWith("xtream|", ignoreCase = true)) {
                    val parts = trimmed.split("|")
                    if (parts.size >= 4) {
                        host = parts[1].trim()
                        user = parts[2].trim()
                        pass = parts[3].trim()
                        prefs.edit()
                            .putString("host", host)
                            .putString("user", user)
                            .putString("pass", pass)
                            .apply()
                        scope.launch {
                            runCatching {
                                val list = loader.loadXtreamAll(host, user, pass)
                                itemsAll = list
                                selectedCategory = "Tümü"
                                val liveCount = list.count { it.mediaType == MediaContentType.LIVE }
                                val vodCount = list.count { it.mediaType == MediaContentType.MOVIE }
                                val serCount = list.count { it.mediaType == MediaContentType.SERIES }
                                status = "Canlı:$liveCount Film:$vodCount Dizi:$serCount"
                                isLoggedIn = list.isNotEmpty()
                                list.firstOrNull { it.mediaType == MediaContentType.LIVE }?.let { handleItemSelect(it) }
                            }.onFailure { status = "Xtream hatası: ${it.message}" }
                            isLoading = false
                        }
                    } else {
                        status = "Geçersiz Xtream bilgisi"
                        isLoading = false
                    }
                } else if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                    prefs.edit().putString("m3u_last", trimmed).apply()
                    scope.launch {
                        runCatching {
                            val content = withContext(Dispatchers.IO) {
                                httpClient.newCall(Request.Builder().url(trimmed).build())
                                    .execute().use { it.body?.string().orEmpty() }
                            }
                            val list = loader.parseM3u8Content(content)
                            itemsAll = list
                            selectedCategory = "Tümü"
                            status = "M3U8: ${list.size} içerik"
                            isLoggedIn = list.isNotEmpty()
                            list.firstOrNull()?.let { handleItemSelect(it) }
                        }.onFailure { status = "M3U8 URL hatası: ${it.message}" }
                        isLoading = false
                    }
                } else {
                    prefs.edit().putString("m3u_last", trimmed).apply()
                    val list = loader.parseM3u8Content(trimmed)
                    itemsAll = list
                    selectedCategory = "Tümü"
                    status = "M3U8: ${list.size} içerik"
                    isLoggedIn = list.isNotEmpty()
                    list.firstOrNull()?.let { handleItemSelect(it) }
                    isLoading = false
                }
            }

            DisposableEffect(Unit) {
                val server = LocalQrServer(8080, "192.168.1.109") { incoming ->
                    runOnUiThread { applyPayload(incoming) }
                }.also { it.start() }
                qrServer = server
                onDispose { server.stop() }
            }

            val qrUrl = remember { qrServer?.getQrUrl() ?: "http://192.168.1.109:8080" }

            val sectionItems = remember(itemsAll, navSection) {
                val targetType = when (navSection) {
                    "Diziler" -> MediaContentType.SERIES
                    "Filmler" -> MediaContentType.MOVIE
                    else -> MediaContentType.LIVE
                }
                itemsAll.filter { it.mediaType == targetType }
            }

            val categories = remember(sectionItems) {
                val groups = sectionItems.map { it.group.ifBlank { "Genel" } }.distinct()
                listOf("Favoriler", "Son İzlenenler", "Tümü") + groups
            }

            val visibleItems = remember(sectionItems, selectedCategory, searchQuery, favoriteUrls, recentUrls) {
                sectionItems.filter { item ->
                    val catMatch = when (selectedCategory) {
                        "Favoriler" -> favoriteUrls.contains(item.url)
                        "Son İzlenenler" -> recentUrls.contains(item.url)
                        "Tümü" -> true
                        else -> item.group.ifBlank { "Genel" } == selectedCategory
                    }
                    val searchMatch = searchQuery.isBlank() || item.name.contains(searchQuery, ignoreCase = true)
                    catMatch && searchMatch
                }
            }

            MaterialTheme(colorScheme = darkColors) {
                if (!isLoggedIn) {
                    val firstTabFocus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { firstTabFocus.requestFocus() } }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(bgDark)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(accentBlue)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("IPTV PLAYER TV", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("Xtream, M3U8 veya QR Kod ile bağlan", color = textMuted, fontSize = 13.sp)
                        Spacer(Modifier.height(14.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(cardDark)
                                .border(1.dp, borderDark, RoundedCornerShape(10.dp))
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("Xtream", "M3U8", "QR Kod").forEachIndexed { idx, label ->
                                var focused by remember { mutableStateOf(false) }
                                val selected = loginTab == idx
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .then(if (idx == 0) Modifier.focusRequester(firstTabFocus) else Modifier)
                                        .onFocusChanged { focused = it.isFocused }
                                        .focusable()
                                        .tvFocusHighlight(isFocused = focused, isActive = selected)
                                        .clickable { loginTab = idx }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(cardDark)
                                .border(1.dp, borderDark, RoundedCornerShape(14.dp))
                                .padding(16.dp)
                        ) {
                            when (loginTab) {
                                0 -> {
                                    OutlinedTextField(host, { host = it }, label = { Text("Host / URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedTextField(user, { user = it }, label = { Text("Kullanıcı Adı") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedTextField(pass, { pass = it }, label = { Text("Şifre") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                                    Spacer(Modifier.height(12.dp))
                                    Button(
                                        onClick = { applyPayload("xtream|$host|$user|$pass") },
                                        enabled = !isLoading,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth().height(48.dp)
                                    ) {
                                        Text(if (isLoading) "Yükleniyor..." else "Xtream ile Giriş")
                                    }
                                }
                                1 -> {
                                    OutlinedTextField(m3uInput, { m3uInput = it }, label = { Text("M3U8 URL veya İçeriği") }, minLines = 5, maxLines = 8, modifier = Modifier.fillMaxWidth())
                                    Spacer(Modifier.height(12.dp))
                                    Button(
                                        onClick = { applyPayload(m3uInput) },
                                        enabled = !isLoading,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth().height(48.dp)
                                    ) {
                                        Text(if (isLoading) "Yükleniyor..." else "M3U8 ile Giriş")
                                    }
                                }
                                2 -> {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                                        Text("Aynı ağdaki telefondan okut:", color = textMuted, fontSize = 12.sp)
                                        Text(qrUrl, color = focusCyan, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
                                        val bmp = remember(qrUrl) { generateQrBitmap(qrUrl) }
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "QR Kod",
                                            modifier = Modifier
                                                .size(210.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color.White)
                                                .padding(6.dp)
                                        )
                                    }
                                }
                            }
                            if (status.isNotBlank()) {
                                Text(status, color = textMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                            }
                        }
                    }
                } else if (isFullscreen) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black)
                            .focusable()
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyUp &&
                                    (ev.key == Key.Back || ev.key == Key.Escape || ev.key == Key.NavigateBack)
                                ) {
                                    isFullscreen = false
                                    true
                                } else {
                                    false
                                }
                            }
                    ) {
                        AndroidView(
                            factory = { ctx -> PlayerView(ctx).apply { player = exoPlayer } },
                            update = { it.player = exoPlayer },
                            modifier = Modifier.fillMaxSize()
                        )
                        var exitFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .onFocusChanged { exitFocused = it.isFocused }
                                .focusable()
                                .tvFocusHighlight(isFocused = exitFocused, idleBg = cardDark.copy(alpha = 0.85f))
                                .clickable { isFullscreen = false }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text("Küçült (Geri)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(bgDark)
                            .padding(6.dp)
                    ) {
                        if (showSearchBar) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = { Text("Ara") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // 1) EN SOL MENÜ
                            Column(
                                modifier = Modifier
                                    .width(96.dp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(cardDark)
                                    .border(1.dp, borderDark, RoundedCornerShape(10.dp))
                                    .padding(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(accentBlue)
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("TV", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                                }

                                listOf("Arama", "Canlı TV", "Filmler", "Diziler").forEach { item ->
                                    var focused by remember { mutableStateOf(false) }
                                    val selected = if (item == "Arama") showSearchBar else navSection == item
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onFocusChanged { focused = it.isFocused }
                                            .focusable()
                                            .tvFocusHighlight(isFocused = focused, isActive = selected)
                                            .clickable {
                                                if (item == "Arama") showSearchBar = !showSearchBar
                                                else {
                                                    navSection = item
                                                    selectedCategory = "Tümü"
                                                }
                                            }
                                            .padding(horizontal = 6.dp, vertical = 10.dp)
                                    ) {
                                        Text(item, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    }
                                }

                                Spacer(Modifier.weight(1f))

                                var modeFocused by remember { mutableStateOf(false) }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { modeFocused = it.isFocused }
                                        .focusable()
                                        .tvFocusHighlight(isFocused = modeFocused, idleBg = bgDark)
                                        .clickable {
                                            mode = if (mode == PlayerQualityMode.LITE) {
                                                prefs.edit().putString("mode", "QUALITY").apply()
                                                PlayerQualityMode.QUALITY
                                            } else {
                                                prefs.edit().putString("mode", "LITE").apply()
                                                PlayerQualityMode.LITE
                                            }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        if (mode == PlayerQualityMode.LITE) "Mod: LITE" else "Mod: KALİTE",
                                        color = if (modeFocused) Color.White else focusCyan,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                var loginFocused by remember { mutableStateOf(false) }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { loginFocused = it.isFocused }
                                        .focusable()
                                        .tvFocusHighlight(isFocused = loginFocused, idleBg = bgDark)
                                        .clickable { isLoggedIn = false }
                                        .padding(horizontal = 6.dp, vertical = 8.dp)
                                ) {
                                    Text("Giriş / QR", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            // 2) TÜM KATEGORİLER
                            LazyColumn(
                                modifier = Modifier
                                    .weight(0.25f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(cardDark)
                                    .border(1.dp, borderDark, RoundedCornerShape(10.dp))
                                    .padding(4.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                itemsIndexed(categories) { _, cat ->
                                    var focused by remember { mutableStateOf(false) }
                                    val selected = cat == selectedCategory
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onFocusChanged { focused = it.isFocused }
                                            .focusable()
                                            .tvFocusHighlight(isFocused = focused, isActive = selected, cornerRadius = 7)
                                            .clickable { selectedCategory = cat }
                                            .padding(horizontal = 8.dp, vertical = 9.dp)
                                    ) {
                                        Text(
                                            text = cat,
                                            color = if (focused || selected) Color.White else textMuted,
                                            fontSize = 11.sp,
                                            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }

                            // 3) NUMARALI İÇERİKLER (1. tıklama açar, 2. tıklama büyütür)
                            LazyColumn(
                                modifier = Modifier
                                    .weight(0.33f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(cardDark)
                                    .border(1.dp, borderDark, RoundedCornerShape(10.dp))
                                    .padding(4.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                itemsIndexed(visibleItems) { index, item ->
                                    var rowFocused by remember { mutableStateOf(false) }
                                    var starFocused by remember { mutableStateOf(false) }
                                    val selected = item.url == activeItem?.url
                                    val isFav = favoriteUrls.contains(item.url)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onFocusChanged { rowFocused = it.isFocused }
                                            .focusable()
                                            .tvFocusHighlight(
                                                isFocused = rowFocused,
                                                isActive = selected,
                                                idleBg = bgDark,
                                                cornerRadius = 7
                                            )
                                            .clickable { handleItemSelect(item) }
                                            .padding(horizontal = 8.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${index + 1}",
                                            color = if (rowFocused || selected) Color.White else focusCyan,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.width(28.dp)
                                        )
                                        Text(
                                            text = item.name,
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = if (rowFocused || selected) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = if (isFav) "★" else "☆",
                                            color = if (starFocused) Color(0xFFFDE047) else Color.White,
                                            fontSize = 13.sp,
                                            modifier = Modifier
                                                .padding(start = 4.dp)
                                                .onFocusChanged { starFocused = it.isFocused }
                                                .focusable()
                                                .clickable {
                                                    val next = if (isFav) favoriteUrls - item.url else favoriteUrls + item.url
                                                    saveFavorites(next)
                                                }
                                        )
                                    }
                                }
                            }

                            // 4) SAĞ ÖNİZLEME, POSTER & DETAY PANELİ
                            Column(
                                modifier = Modifier
                                    .weight(0.42f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(cardDark)
                                    .border(1.dp, borderDark, RoundedCornerShape(10.dp))
                                    .padding(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(165.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(1.5.dp, focusCyan, RoundedCornerShape(8.dp))
                                        .background(Color.Black)
                                        .clickable { isFullscreen = true }
                                ) {
                                    AndroidView(
                                        factory = { ctx -> PlayerView(ctx).apply { player = exoPlayer } },
                                        update = { it.player = exoPlayer },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Text(
                                        text = playerBadge,
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(6.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(accentBlue.copy(alpha = 0.85f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                    var fsFocused by remember { mutableStateOf(false) }
                                    Text(
                                        text = "TAM EKRAN",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(6.dp)
                                            .onFocusChanged { fsFocused = it.isFocused }
                                            .focusable()
                                            .tvFocusHighlight(isFocused = fsFocused, idleBg = cardDark.copy(alpha = 0.85f), cornerRadius = 6)
                                            .clickable { isFullscreen = true }
                                            .padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(bgDark)
                                        .padding(8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    PosterImage(
                                        url = activeItem?.poster.orEmpty(),
                                        httpClient = httpClient,
                                        modifier = Modifier.width(74.dp).fillMaxHeight()
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = activeItem?.name ?: "Yayın seçilmedi",
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            maxLines = 2
                                        )
                                        Text(
                                            text = activeItem?.group.orEmpty(),
                                            color = focusCyan,
                                            fontSize = 10.sp,
                                            maxLines = 1
                                        )
                                        val meta = listOfNotNull(
                                            activeItem?.year?.takeIf { it.isNotBlank() },
                                            activeItem?.rating?.takeIf { it.isNotBlank() }?.let { "★ $it" },
                                            if (mode == PlayerQualityMode.LITE) "LITE" else "KALİTE"
                                        ).joinToString(" • ")
                                        Text(meta, color = textMuted, fontSize = 10.sp, maxLines = 1)
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = activeItem?.plot?.takeIf { it.isNotBlank() } ?: status,
                                            color = textMuted,
                                            fontSize = 10.sp,
                                            maxLines = 4
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (showEpisodesDialog) {
                        AlertDialog(
                            onDismissRequest = { showEpisodesDialog = false },
                            containerColor = cardDark,
                            title = { Text(selectedSeriesName, color = Color.White, fontSize = 15.sp) },
                            text = {
                                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                                    itemsIndexed(episodes) { _, ep ->
                                        ListItem(
                                            headlineContent = { Text(ep.title, color = Color.White, fontSize = 13.sp) },
                                            supportingContent = {
                                                if (ep.plot.isNotBlank()) Text(ep.plot, color = textMuted, fontSize = 11.sp, maxLines = 2)
                                            },
                                            modifier = Modifier.clickable {
                                                showEpisodesDialog = false
                                                playUrl(ep.url, ep.title, activeItem?.poster.orEmpty(), selectedSeriesName)
                                            }
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showEpisodesDialog = false }) { Text("Kapat") }
                            }
                        )
                    }
                }
            }
        }
    }
}
