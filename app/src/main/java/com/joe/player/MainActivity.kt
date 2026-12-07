package com.joe.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

private val OrangeAccent = Color(0xFFFF8C00)
private val PureBlack = Color(0xFF000000)
private val CardDark = Color(0xFF1A1A1A)
private val CardBorderDark = Color(0xFF333333)
private val NavBarDark = Color(0xFF141414)

private val JoeOrangeScheme = darkColorScheme(
    primary = OrangeAccent,
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF2B1A05),
    onPrimaryContainer = Color(0xFFFFE0B2),
    secondary = OrangeAccent,
    background = PureBlack,
    onBackground = Color.White,
    surface = PureBlack,
    onSurface = Color.White,
    surfaceVariant = CardDark,
    onSurfaceVariant = Color(0xFFB3B3B3),
    outline = CardBorderDark
)

private enum class BottomTab(val label: String, val icon: ImageVector) {
    HOME("Ana Sayfa", Icons.Default.Home),
    LIVE("Canlı TV", Icons.Default.PlayArrow),
    RADIO("Radyo", Icons.Default.Star),
    VOD("Dizi & Film", Icons.Default.Menu),
    SETTINGS("Ayarlar", Icons.Default.Settings)
}

private object ImageCache {
    val bitmaps = ConcurrentHashMap<String, Bitmap>()

    suspend fun load(url: String): Bitmap? {
        bitmaps[url]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 10_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14)")
                }
                conn.inputStream.use { stream ->
                    BitmapFactory.decodeStream(stream)?.also { bmp ->
                        bitmaps[url] = bmp
                    }
                }
            }.getOrNull()
        }
    }
}

class MainActivity : ComponentActivity() {
    private var player: ExoPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        player = ExoPlayer.Builder(this).build()
        setContent {
            MaterialTheme(colorScheme = JoeOrangeScheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = PureBlack) {
                    JoeMediaApp(exoPlayer = player!!)
                }
            }
        }
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}

@Composable
private fun RemotePosterImage(
    url: String?,
    contentDescription: String?,
    contentScale: ContentScale,
    modifier: Modifier = Modifier
) {
    var bitmap by remember(url) { mutableStateOf(url?.let { ImageCache.bitmaps[it] }) }

    LaunchedEffect(url) {
        if (!url.isNullOrBlank() && bitmap == null) {
            bitmap = ImageCache.load(url)
        }
    }

    val currentBitmap = bitmap
    if (currentBitmap != null) {
        Image(
            bitmap = currentBitmap.asImageBitmap(),
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier.background(CardDark)
        ) {
            Text(
                text = (contentDescription ?: "JOE").take(2).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = OrangeAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun JoeMediaApp(exoPlayer: ExoPlayer) {
    val context = LocalContext.current
    val store = remember { FavoritesStore(context) }
    val saved = remember { store.loadSourceConfig() }
    val scope = rememberCoroutineScope()

    var currentTab by remember { mutableStateOf(BottomTab.HOME) }
    var detailItem by remember { mutableStateOf<MediaEntry?>(null) }
    var playingItem by remember { mutableStateOf<MediaEntry?>(null) }

    var isXtream by remember { mutableStateOf(saved.mode == 1) }
    var m3uInput by remember { mutableStateOf(saved.m3uUrl) }
    var host by remember { mutableStateOf(saved.xtreamHost) }
    var user by remember { mutableStateOf(saved.xtreamUser) }
    var pass by remember { mutableStateOf(saved.xtreamPass) }

    var catalog by remember { mutableStateOf(LoadedCatalog()) }
    var recentChannels by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var favoriteIds by remember { mutableStateOf(store.getFavoriteUrls()) }
    var isLoading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("Ayarlar sekmesinden Xtream veya M3U8 yükleyin.") }

    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    var liveCategoryFilter by remember { mutableStateOf<String?>(null) }
    var showCategoryPicker by remember { mutableStateOf(false) }

    var vodMode by remember { mutableStateOf("Diziler") }
    var vodCategoryFilter by remember { mutableStateOf<String?>(null) }
    var showVodCategoryPicker by remember { mutableStateOf(false) }

    fun startPlayback(item: MediaEntry, fromStart: Boolean = true) {
        playingItem = item
        if (item.kind == MediaKind.LIVE || item.kind == MediaKind.RADIO) {
            recentChannels = listOf(item) + recentChannels.filterNot { it.streamUrl == item.streamUrl }
        }
        exoPlayer.setMediaItem(MediaItem.fromUri(item.streamUrl))
        exoPlayer.prepare()
        if (!fromStart && item.progress > 0f && exoPlayer.duration > 0) {
            exoPlayer.seekTo((exoPlayer.duration * item.progress).toLong())
        }
        exoPlayer.playWhenReady = true
    }

    fun triggerLoad() {
        store.saveSourceConfig(
            SavedSourceConfig(
                mode = if (isXtream) 1 else 0,
                m3uUrl = m3uInput,
                xtreamHost = host,
                xtreamUser = user,
                xtreamPass = pass
            )
        )
        scope.launch {
            isLoading = true
            statusMessage = "İçerikler yükleniyor..."
            try {
                val loaded = PlaylistParser.loadCatalog(isXtream, m3uInput, host, user, pass)
                catalog = loaded
                statusMessage = "Yüklendi: ${loaded.liveChannels.size} TV • ${loaded.movies.size} Film • ${loaded.series.size} Dizi"
                currentTab = BottomTab.HOME
            } catch (e: Exception) {
                statusMessage = "Hata: ${e.localizedMessage ?: "Bağlantı başarısız"}"
            } finally {
                isLoading = false
            }
        }
    }

    BackHandler(enabled = playingItem != null || detailItem != null || searchOpen) {
        when {
            playingItem != null -> {
                exoPlayer.pause()
                playingItem = null
            }
            detailItem != null -> detailItem = null
            searchOpen -> {
                searchOpen = false
                searchQuery = ""
            }
        }
    }

    // 1. TAM EKRAN OYNATICI
    if (playingItem != null) {
        val current = playingItem!!
        var isPaused by remember { mutableStateOf(!exoPlayer.playWhenReady) }
        val pool = if (current.kind == MediaKind.RADIO) catalog.radios else catalog.liveChannels

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PureBlack)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = {
                    exoPlayer.pause()
                    playingItem = null
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri", tint = Color.White)
                }
                Text(
                    text = current.title.uppercase(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = false
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SmallPlayerPill("-5s") {
                        exoPlayer.seekTo((exoPlayer.currentPosition - 5_000).coerceAtLeast(0))
                    }
                    SmallPlayerPill(if (isPaused) "▶ Oynat" else "❚❚ Duraklat") {
                        isPaused = !isPaused
                        exoPlayer.playWhenReady = !isPaused
                    }
                    SmallPlayerPill("+15s") {
                        exoPlayer.seekTo(exoPlayer.currentPosition + 15_000)
                    }
                }
            }

            if (pool.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(pool.take(25), key = { it.id }) { ch ->
                        ChannelLogoCard(
                            item = ch,
                            isFavorite = favoriteIds.contains(ch.streamUrl),
                            isSelected = ch.streamUrl == current.streamUrl,
                            onToggleFavorite = { favoriteIds = store.toggleFavorite(ch.streamUrl) },
                            onClick = { startPlayback(ch) },
                            modifier = Modifier.width(155.dp)
                        )
                    }
                }
            }

            Slider(
                value = if (exoPlayer.duration > 0) {
                    (exoPlayer.currentPosition.toFloat() / exoPlayer.duration.toFloat()).coerceIn(0f, 1f)
                } else 0.5f,
                onValueChange = { frac ->
                    if (exoPlayer.duration > 0) {
                        exoPlayer.seekTo((exoPlayer.duration * frac).toLong())
                    }
                },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color(0xFFEF4444),
                    inactiveTrackColor = Color(0xFF3F3F46)
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "CANLI YAYIN",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White
                )
                Text(
                    text = current.category,
                    style = MaterialTheme.typography.labelMedium,
                    color = OrangeAccent
                )
            }
        }
        return
    }

    // 2. DİZİ / FİLM DETAY EKRANI
    if (detailItem != null) {
        val item = detailItem!!
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PureBlack)
                .verticalScroll(rememberScrollState())
        ) {
            Box(modifier = Modifier.fillMaxWidth().height(230.dp)) {
                RemotePosterImage(
                    url = item.posterUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x66000000))
                )
                IconButton(
                    onClick = { detailItem = null },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                        .background(Color(0x88000000), CircleShape)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri", tint = Color.White)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .offset(y = (-24).dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CardDark,
                    border = BorderStroke(1.dp, CardBorderDark),
                    modifier = Modifier.width(125.dp).height(180.dp)
                ) {
                    RemotePosterImage(
                        url = item.posterUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!item.rating.isNullOrBlank()) {
                            Surface(color = OrangeAccent, shape = RoundedCornerShape(999.dp)) {
                                Text(
                                    text = "IMDB ${item.rating}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.Black,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (!item.year.isNullOrBlank()) {
                            Surface(color = OrangeAccent, shape = RoundedCornerShape(999.dp)) {
                                Text(
                                    text = item.year,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.Black,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Surface(color = OrangeAccent, shape = RoundedCornerShape(10.dp)) {
                            Text(
                                text = item.category,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.Black,
                                maxLines = 2,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (!item.genres.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = item.genres,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFD4D4D8)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OrangeOutlineActionChip("Baştan ...", Modifier.weight(1f)) { startPlayback(item, fromStart = true) }
                OrangeOutlineActionChip("Devam ...", Modifier.weight(1f)) { startPlayback(item, fromStart = false) }
                OrangeOutlineActionChip("Fragman", Modifier.weight(1f)) { startPlayback(item, fromStart = true) }
            }

            Spacer(modifier = Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { item.progress.coerceIn(0f, 1f) },
                color = OrangeAccent,
                trackColor = Color(0xFF27272A),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(4.dp)
            )

            if (!item.plot.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = item.plot,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFE4E4E7),
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            }

            if (!item.cast.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Oyuncular: ${item.cast}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFA1A1AA),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
        return
    }

    // 3. ANA SEKME EKRANLARI + ALT BAR
    Scaffold(
        containerColor = PureBlack,
        bottomBar = {
            Surface(color = NavBarDark, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(top = 6.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    BottomTab.entries.forEach { tab ->
                        val selected = currentTab == tab
                        var focused by remember { mutableStateOf(false) }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .onFocusChanged { focused = it.isFocused }
                                .focusable()
                                .clickable { currentTab = tab }
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = if (selected || focused) OrangeAccent else Color(0xFF9CA3AF),
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected || focused) OrangeAccent else Color(0xFF9CA3AF),
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.height(5.dp))
                            Box(
                                modifier = Modifier
                                    .width(44.dp)
                                    .height(2.5.dp)
                                    .background(if (selected) OrangeAccent else Color.Transparent)
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(PureBlack)
        ) {
            when (currentTab) {
                BottomTab.HOME -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Color.White)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color.Transparent,
                                border = BorderStroke(1.dp, OrangeAccent),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(color = OrangeAccent, shape = RoundedCornerShape(6.dp)) {
                                        Text(
                                            text = "DUYURU",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color.Black,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    Text(
                                        text = statusMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        SectionHeader("Son İzlenen Kanallar")
                        if (recentChannels.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(recentChannels, key = { it.id }) { ch ->
                                    ChannelLogoCard(
                                        item = ch,
                                        isFavorite = favoriteIds.contains(ch.streamUrl),
                                        isSelected = false,
                                        onToggleFavorite = { favoriteIds = store.toggleFavorite(ch.streamUrl) },
                                        onClick = { startPlayback(ch) },
                                        modifier = Modifier.width(165.dp)
                                    )
                                }
                            }
                        } else {
                            EmptyHintCard("Henüz izlenen kanal yok. Canlı TV sekmesinden yayın başlatın.")
                        }

                        SectionHeader("Filmler")
                        if (catalog.movies.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(catalog.movies.take(20), key = { it.id }) { movie ->
                                    PosterCard(item = movie, onClick = { detailItem = movie })
                                }
                            }
                        } else {
                            EmptyHintCard("Film listesi için Ayarlar sekmesinden Xtream bağlantısı yükleyin.")
                        }

                        SectionHeader("Diziler")
                        if (catalog.series.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(catalog.series.take(20), key = { it.id }) { show ->
                                    PosterCard(item = show, onClick = { detailItem = show })
                                }
                            }
                        } else {
                            EmptyHintCard("Dizi listesi için Ayarlar sekmesinden Xtream bağlantısı yükleyin.")
                        }
                    }
                }

                BottomTab.LIVE, BottomTab.RADIO -> {
                    val baseList = if (currentTab == BottomTab.LIVE) catalog.liveChannels else catalog.radios
                    val categories = remember(baseList) { baseList.map { it.category }.distinct() }
                    val filtered = remember(baseList, liveCategoryFilter, searchQuery, searchOpen) {
                        baseList.filter { item ->
                            val catOk = liveCategoryFilter == null || item.category == liveCategoryFilter
                            val qOk = !searchOpen || searchQuery.isBlank() ||
                                item.title.contains(searchQuery.trim(), ignoreCase = true)
                            catOk && qOk
                        }
                    }

                    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                        TopFilterBar(
                            searchOpen = searchOpen,
                            searchQuery = searchQuery,
                            onSearchQueryChange = { searchQuery = it },
                            onToggleSearch = {
                                searchOpen = !searchOpen
                                if (!searchOpen) searchQuery = ""
                            },
                            leftChipText = liveCategoryFilter ?: "Kategoriler",
                            leftChipSelected = true,
                            onLeftChipClick = { showCategoryPicker = true },
                            rightChipText = "Düzenle",
                            onRightChipClick = { liveCategoryFilter = null }
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        if (filtered.isEmpty()) {
                            EmptyHintCard("Bu kategoride yayın bulunamadı.")
                        } else if (liveCategoryFilter != null || searchOpen) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(filtered, key = { it.id }) { ch ->
                                    ChannelLogoCard(
                                        item = ch,
                                        isFavorite = favoriteIds.contains(ch.streamUrl),
                                        isSelected = false,
                                        onToggleFavorite = { favoriteIds = store.toggleFavorite(ch.streamUrl) },
                                        onClick = { startPlayback(ch) }
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(categories, key = { it }) { cat ->
                                    val catChannels = baseList.filter { it.category == cat }
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = cat,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            items(catChannels.take(15), key = { it.id }) { ch ->
                                                ChannelLogoCard(
                                                    item = ch,
                                                    isFavorite = favoriteIds.contains(ch.streamUrl),
                                                    isSelected = false,
                                                    onToggleFavorite = { favoriteIds = store.toggleFavorite(ch.streamUrl) },
                                                    onClick = { startPlayback(ch) },
                                                    modifier = Modifier.width(160.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showCategoryPicker) {
                        AlertDialog(
                            onDismissRequest = { showCategoryPicker = false },
                            containerColor = CardDark,
                            title = { Text("Kategori Seç", color = Color.White) },
                            text = {
                                LazyColumn {
                                    item {
                                        TextButton(onClick = {
                                            liveCategoryFilter = null
                                            showCategoryPicker = false
                                        }) {
                                            Text("Tümü", color = OrangeAccent)
                                        }
                                    }
                                    items(categories) { cat ->
                                        TextButton(onClick = {
                                            liveCategoryFilter = cat
                                            showCategoryPicker = false
                                        }) {
                                            Text(cat, color = Color.White)
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showCategoryPicker = false }) {
                                    Text("Kapat", color = OrangeAccent)
                                }
                            }
                        )
                    }
                }

                BottomTab.VOD -> {
                    val sourceVod = if (vodMode == "Diziler") catalog.series else catalog.movies
                    val vodCategories = remember(sourceVod) { sourceVod.map { it.category }.distinct() }
                    val filteredVod = remember(sourceVod, vodCategoryFilter, searchQuery, searchOpen) {
                        sourceVod.filter { item ->
                            val cOk = vodCategoryFilter == null || item.category == vodCategoryFilter
                            val sOk = !searchOpen || searchQuery.isBlank() ||
                                item.title.contains(searchQuery.trim(), ignoreCase = true)
                            cOk && sOk
                        }
                    }

                    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.clickable { vodCategoryFilter = null }
                            )
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Ara",
                                tint = Color.White,
                                modifier = Modifier.clickable { searchOpen = !searchOpen }
                            )
                            OrangePillChip("Filmler", selected = vodMode == "Filmler") {
                                vodMode = "Filmler"
                                vodCategoryFilter = null
                            }
                            OrangePillChip("Diziler", selected = vodMode == "Diziler") {
                                vodMode = "Diziler"
                                vodCategoryFilter = null
                            }
                            OrangePillChip(vodCategoryFilter ?: "Kategori", selected = false) {
                                showVodCategoryPicker = true
                            }
                        }

                        if (searchOpen) {
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Film veya dizi ara...") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        if (filteredVod.isEmpty()) {
                            EmptyHintCard("Gösterilecek $vodMode bulunamadı.")
                        } else if (vodCategoryFilter != null || searchOpen) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(3),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(filteredVod, key = { it.id }) { item ->
                                    PosterCard(item = item, onClick = { detailItem = item }, modifier = Modifier.fillMaxWidth())
                                }
                            }
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(vodCategories, key = { it }) { cat ->
                                    val itemsInCat = sourceVod.filter { it.category == cat }
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = cat,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            items(itemsInCat.take(15), key = { it.id }) { item ->
                                                PosterCard(item = item, onClick = { detailItem = item })
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showVodCategoryPicker) {
                        AlertDialog(
                            onDismissRequest = { showVodCategoryPicker = false },
                            containerColor = CardDark,
                            title = { Text("Kategori Seç", color = Color.White) },
                            text = {
                                LazyColumn {
                                    item {
                                        TextButton(onClick = {
                                            vodCategoryFilter = null
                                            showVodCategoryPicker = false
                                        }) {
                                            Text("Tümü", color = OrangeAccent)
                                        }
                                    }
                                    items(vodCategories) { cat ->
                                        TextButton(onClick = {
                                            vodCategoryFilter = cat
                                            showVodCategoryPicker = false
                                        }) {
                                            Text(cat, color = Color.White)
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showVodCategoryPicker = false }) {
                                    Text("Kapat", color = OrangeAccent)
                                }
                            }
                        )
                    }
                }

                BottomTab.SETTINGS -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Yayın Kaynağı (Xtream / M3U8)",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OrangePillChip("M3U8 / URL", selected = !isXtream) { isXtream = false }
                            OrangePillChip("Xtream Codes", selected = isXtream) { isXtream = true }
                        }

                        if (!isXtream) {
                            OutlinedTextField(
                                value = m3uInput,
                                onValueChange = { m3uInput = it },
                                label = { Text(".m3u8 veya .m3u Linki") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            OutlinedTextField(
                                value = host,
                                onValueChange = { host = it },
                                label = { Text("Host (örn. http://panel:8080)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = user,
                                onValueChange = { user = it },
                                label = { Text("Kullanıcı Adı") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = pass,
                                onValueChange = { pass = it },
                                label = { Text("Şifre") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Button(
                            enabled = !isLoading,
                            onClick = { triggerLoad() },
                            colors = ButtonDefaults.buttonColors(containerColor = OrangeAccent, contentColor = Color.Black),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text(
                                text = if (isLoading) "Yükleniyor..." else "Yükle ve Kaydet",
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFD4D4D8)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallPlayerPill(text: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color(0xCC000000),
        border = BorderStroke(1.dp, OrangeAccent),
        modifier = Modifier
            .focusable()
            .clickable { onClick() }
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = Color.White
    )
}

@Composable
private fun EmptyHintCard(text: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CardDark,
        border = BorderStroke(1.dp, CardBorderDark),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF9CA3AF),
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Composable
private fun TopFilterBar(
    searchOpen: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onToggleSearch: () -> Unit,
    leftChipText: String,
    leftChipSelected: Boolean,
    onLeftChipClick: () -> Unit,
    rightChipText: String,
    onRightChipClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.clickable { onRightChipClick() }
            )
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "Ara",
                tint = Color.White,
                modifier = Modifier.clickable { onToggleSearch() }
            )
            OrangePillChip(leftChipText, selected = leftChipSelected, onClick = onLeftChipClick)
            OrangePillChip(rightChipText, selected = false, onClick = onRightChipClick)
        }
        if (searchOpen) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Kanal ara...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun OrangePillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) OrangeAccent else Color.Transparent,
        border = BorderStroke(
            width = if (focused) 2.dp else 1.dp,
            color = if (focused) Color.White else OrangeAccent
        ),
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) Color.Black else Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun OrangeOutlineActionChip(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = PureBlack,
        border = BorderStroke(
            width = if (focused) 2.dp else 1.dp,
            color = if (focused) Color.White else OrangeAccent
        ),
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ChannelLogoCard(
    item: MediaEntry,
    isFavorite: Boolean,
    isSelected: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CardDark,
        border = BorderStroke(
            width = if (focused || isSelected) 2.dp else 1.dp,
            color = when {
                focused -> Color.White
                isSelected -> OrangeAccent
                else -> CardBorderDark
            }
        ),
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(106.dp).padding(8.dp)) {
            Icon(
                imageVector = Icons.Default.Favorite,
                contentDescription = "Favori",
                tint = if (isFavorite) OrangeAccent else Color(0xFF8E8E93),
                modifier = Modifier
                    .size(18.dp)
                    .align(Alignment.TopEnd)
                    .clickable { onToggleFavorite() }
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(top = 6.dp)
            ) {
                if (!item.posterUrl.isNullOrBlank()) {
                    RemotePosterImage(
                        url = item.posterUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.height(54.dp).fillMaxWidth()
                    )
                } else {
                    Text(
                        text = item.title.take(3).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = OrangeAccent
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = item.title.uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PosterCard(
    item: MediaEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.width(126.dp)
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = CardDark,
            border = BorderStroke(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) OrangeAccent else CardBorderDark
            ),
            modifier = Modifier.fillMaxWidth().height(185.dp)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                RemotePosterImage(
                    url = item.posterUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (!item.rating.isNullOrBlank()) {
                    Surface(
                        color = Color(0xCC18181B),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                    ) {
                        Text(
                            text = "★ ${item.rating}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                if (!item.year.isNullOrBlank()) {
                    Surface(
                        color = Color(0xCC18181B),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                    ) {
                        Text(
                            text = item.year,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (item.progress > 0f) {
            Spacer(modifier = Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { item.progress.coerceIn(0f, 1f) },
                color = OrangeAccent,
                trackColor = Color(0xFF27272A),
                modifier = Modifier.fillMaxWidth().height(3.dp)
            )
        }
    }
}
