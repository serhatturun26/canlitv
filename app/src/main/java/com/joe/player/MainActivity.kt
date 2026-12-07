package com.joe.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val JoeDarkColorScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF06202C),
    primaryContainer = Color(0xFF0F2942),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFFF59E0B),
    onSecondary = Color(0xFF231600),
    background = Color(0xFF090D16),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF111827),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E293B),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155)
)

class MainActivity : ComponentActivity() {

    private var player: ExoPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        player = ExoPlayer.Builder(this).build()

        setContent {
            MaterialTheme(colorScheme = JoeDarkColorScheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    PlayerScreen(exoPlayer = player!!)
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
fun PlayerScreen(exoPlayer: ExoPlayer) {
    val context = LocalContext.current
    val favoritesStore = remember { FavoritesStore(context) }
    val savedConfig = remember { favoritesStore.loadSourceConfig() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val firstChannelFocusRequester = remember { FocusRequester() }
    val loadButtonFocusRequester = remember { FocusRequester() }
    val fullScreenButtonFocusRequester = remember { FocusRequester() }

    // 0 = Kanallar Sekmesi, 1 = Kaynak Ayarları Sekmesi
    var rightTab by remember { mutableIntStateOf(1) }

    var sourceMode by remember { mutableIntStateOf(savedConfig.mode) }
    var streamOrPlaylistUrl by remember { mutableStateOf(savedConfig.m3uUrl) }
    var xtreamHost by remember { mutableStateOf(savedConfig.xtreamHost) }
    var xtreamUser by remember { mutableStateOf(savedConfig.xtreamUser) }
    var xtreamPass by remember { mutableStateOf(savedConfig.xtreamPass) }

    var channels by remember { mutableStateOf<List<ChannelItem>>(emptyList()) }
    var favoriteUrls by remember { mutableStateOf(favoritesStore.getFavoriteUrls()) }
    var showOnlyFavorites by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var activeChannelUrl by remember { mutableStateOf<String?>(null) }
    var activeChannelName by remember { mutableStateOf("Henüz yayın seçilmedi") }
    var isPanelVisible by remember { mutableStateOf(true) }

    var statusText by remember { mutableStateOf("Kaynak bilgilerini girip 'Yükle ve Oynat'a basın.") }
    var isLoading by remember { mutableStateOf(false) }

    val visibleChannels = remember(channels, favoriteUrls, showOnlyFavorites, searchQuery) {
        channels.filter { channel ->
            val matchesFavorite = !showOnlyFavorites || favoriteUrls.contains(channel.url)
            val matchesSearch = searchQuery.isBlank() ||
                channel.name.contains(searchQuery.trim(), ignoreCase = true)
            matchesFavorite && matchesSearch
        }
    }

    fun playUrl(url: String, channelName: String? = null) {
        activeChannelUrl = url
        activeChannelName = channelName ?: "Canlı Yayın"
        exoPlayer.setMediaItem(MediaItem.fromUri(url))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        statusText = "Yayın aktif: ${channelName ?: url}"
    }

    fun switchChannelByOffset(offset: Int) {
        if (visibleChannels.isEmpty()) return
        val currentIndex = visibleChannels.indexOfFirst { it.url == activeChannelUrl }
        val targetIndex = if (currentIndex == -1) {
            0
        } else {
            (currentIndex + offset + visibleChannels.size) % visibleChannels.size
        }
        val target = visibleChannels[targetIndex]
        playUrl(target.url, target.name)
        scope.launch {
            listState.animateScrollToItem(targetIndex)
        }
    }

    // Geri tuşu: Panel açıksa önce tam ekrana geç
    BackHandler(enabled = isPanelVisible && activeChannelUrl != null) {
        isPanelVisible = false
        runCatching { fullScreenButtonFocusRequester.requestFocus() }
    }

    // Açılışta odak Yükle butonuna gelsin
    LaunchedEffect(Unit) {
        runCatching { loadButtonFocusRequester.requestFocus() }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (keyEvent.key) {
                    Key.ChannelUp -> {
                        switchChannelByOffset(-1)
                        true
                    }
                    Key.ChannelDown -> {
                        switchChannelByOffset(1)
                        true
                    }
                    Key.DirectionUp -> {
                        if (!isPanelVisible) {
                            switchChannelByOffset(-1)
                            true
                        } else false
                    }
                    Key.DirectionDown -> {
                        if (!isPanelVisible) {
                            switchChannelByOffset(1)
                            true
                        } else false
                    }
                    Key.MediaPlayPause -> {
                        exoPlayer.playWhenReady = !exoPlayer.playWhenReady
                        true
                    }
                    else -> false
                }
            }
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // SOL ALAN: Video Oynatıcı + Durum Çubuğu
        Column(
            modifier = Modifier
                .weight(if (isPanelVisible) 1.3f else 1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Black),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = true
                                isFocusable = false
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    var isToggleFocused by remember { mutableStateOf(false) }

                    Surface(
                        color = if (isToggleFocused) MaterialTheme.colorScheme.primary else Color(0xCC090D16),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(
                            width = if (isToggleFocused) 2.dp else 1.dp,
                            color = if (isToggleFocused) Color.White else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .focusRequester(fullScreenButtonFocusRequester)
                            .onFocusChanged { isToggleFocused = it.isFocused }
                            .focusable()
                            .clickable { isPanelVisible = !isPanelVisible }
                    ) {
                        Text(
                            text = if (isPanelVisible) "⛶ Tam Ekran" else "☰ Kanallar (OK)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isToggleFocused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            // Alt Durum Kartı
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                if (activeChannelUrl != null) Color(0xFF22C55E)
                                else MaterialTheme.colorScheme.primary
                            )
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "JOE • $activeChannelName",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (!isPanelVisible) {
                                "CH+/CH- veya ▲/▼ ile kanal değiştir • OK ile listeyi aç"
                            } else {
                                statusText
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // SAĞ ALAN: 2 Sekmeli Panel (0 = Tam Boy Kanal Listesi, 1 = Kaynak Girişi)
        if (isPanelVisible) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Üst Ana Sekmeler: Kanallar / Kaynak
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TvChoiceChip(
                            selected = rightTab == 0,
                            label = "📺 Kanallar (${channels.size})",
                            modifier = Modifier.weight(1f),
                            onClick = { rightTab = 0 }
                        )
                        TvChoiceChip(
                            selected = rightTab == 1,
                            label = "⚙ Kaynak",
                            modifier = Modifier.weight(1f),
                            onClick = { rightTab = 1 }
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                    if (rightTab == 0) {
                        // SEKME 0: TAM BOY KANAL LİSTESİ
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TvChoiceChip(
                                selected = !showOnlyFavorites,
                                label = "Tümü (${channels.size})",
                                modifier = Modifier.weight(1f),
                                onClick = { showOnlyFavorites = false }
                            )
                            TvChoiceChip(
                                selected = showOnlyFavorites,
                                label = "★ Favoriler (${favoriteUrls.size})",
                                modifier = Modifier.weight(1f),
                                onClick = { showOnlyFavorites = true }
                            )
                        }

                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = { Text("Kanal ara...") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (visibleChannels.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (channels.isEmpty()) {
                                        "Liste boş. '⚙ Kaynak' sekmesinden bağlantı yükleyin."
                                    } else {
                                        "Aramaya uygun kanal bulunamadı."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                itemsIndexed(
                                    items = visibleChannels,
                                    key = { index, item -> "${index}_${item.url}" }
                                ) { index, channel ->
                                    val isFav = favoriteUrls.contains(channel.url)
                                    val isPlaying = activeChannelUrl == channel.url
                                    var isRowFocused by remember { mutableStateOf(false) }

                                    val rowModifier = if (index == 0) {
                                        Modifier.focusRequester(firstChannelFocusRequester)
                                    } else {
                                        Modifier
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = when {
                                            isRowFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                                            isPlaying -> MaterialTheme.colorScheme.primaryContainer
                                            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                        },
                                        border = BorderStroke(
                                            width = if (isRowFocused) 2.dp else 1.dp,
                                            color = when {
                                                isRowFocused -> Color.White
                                                isPlaying -> MaterialTheme.colorScheme.primary
                                                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                                            }
                                        ),
                                        modifier = rowModifier
                                            .fillMaxWidth()
                                            .onFocusChanged { isRowFocused = it.isFocused }
                                            .focusable()
                                            .clickable { playUrl(channel.url, channel.name) }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${index + 1}.",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.width(34.dp)
                                            )

                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = channel.name,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    fontWeight = if (isPlaying || isRowFocused) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (isPlaying || isRowFocused) {
                                                        MaterialTheme.colorScheme.onPrimaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    }
                                                )
                                                if (isPlaying) {
                                                    Text(
                                                        text = "▶ Oynatılıyor",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }

                                            var isFavBtnFocused by remember { mutableStateOf(false) }

                                            Surface(
                                                shape = CircleShape,
                                                color = if (isFavBtnFocused) MaterialTheme.colorScheme.secondary.copy(alpha = 0.3f) else Color.Transparent,
                                                border = if (isFavBtnFocused) BorderStroke(1.5.dp, Color.White) else null,
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .onFocusChanged { isFavBtnFocused = it.isFocused }
                                                    .focusable()
                                                    .clickable {
                                                        favoriteUrls = favoritesStore.toggleFavorite(channel.url)
                                                    }
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(
                                                        text = if (isFav) "★" else "☆",
                                                        color = if (isFav) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // SEKME 1: KAYNAK GİRİŞ AYARLARI (Kaydırılabilir)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                TvChoiceChip(
                                    selected = sourceMode == 0,
                                    label = "M3U8 / URL",
                                    modifier = Modifier.weight(1f),
                                    onClick = { sourceMode = 0 }
                                )
                                TvChoiceChip(
                                    selected = sourceMode == 1,
                                    label = "Xtream Codes",
                                    modifier = Modifier.weight(1f),
                                    onClick = { sourceMode = 1 }
                                )
                            }

                            if (sourceMode == 0) {
                                OutlinedTextField(
                                    value = streamOrPlaylistUrl,
                                    onValueChange = { streamOrPlaylistUrl = it },
                                    label = { Text(".m3u8 veya .m3u Bağlantısı") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                OutlinedTextField(
                                    value = xtreamHost,
                                    onValueChange = { xtreamHost = it },
                                    label = { Text("Host (örn. http://panel:8080)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = xtreamUser,
                                    onValueChange = { xtreamUser = it },
                                    label = { Text("Kullanıcı Adı") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = xtreamPass,
                                    onValueChange = { xtreamPass = it },
                                    label = { Text("Şifre") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            var isLoadBtnFocused by remember { mutableStateOf(false) }

                            Button(
                                enabled = !isLoading,
                                shape = RoundedCornerShape(12.dp),
                                border = if (isLoadBtnFocused) BorderStroke(2.dp, Color.White) else null,
                                onClick = {
                                    favoritesStore.saveSourceConfig(
                                        SavedSourceConfig(
                                            mode = sourceMode,
                                            m3uUrl = streamOrPlaylistUrl,
                                            xtreamHost = xtreamHost,
                                            xtreamUser = xtreamUser,
                                            xtreamPass = xtreamPass
                                        )
                                    )
                                    val targetUrl = if (sourceMode == 0) {
                                        streamOrPlaylistUrl
                                    } else {
                                        PlaylistParser.buildXtreamM3uUrl(xtreamHost, xtreamUser, xtreamPass)
                                    }

                                    scope.launch {
                                        isLoading = true
                                        statusText = "Kanallar indiriliyor..."
                                        try {
                                            val loaded = PlaylistParser.loadChannelsFromInput(targetUrl)
                                            channels = loaded
                                            if (loaded.isNotEmpty()) {
                                                // Otomatik olarak Kanallar sekmesine geç ve ilk kanala odaklan
                                                rightTab = 0
                                                playUrl(loaded.first().url, loaded.first().name)
                                                delay(150)
                                                runCatching { firstChannelFocusRequester.requestFocus() }
                                            } else {
                                                statusText = "Kanal bulunamadı."
                                            }
                                        } catch (e: Exception) {
                                            statusText = "Hata: ${e.localizedMessage ?: "Bağlantı başarısız"}"
                                        } finally {
                                            isLoading = false
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .focusRequester(loadButtonFocusRequester)
                                    .onFocusChanged { isLoadBtnFocused = it.isFocused }
                            ) {
                                Text(
                                    text = if (isLoading) "Yükleniyor..." else "Yükle ve Oynat",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvChoiceChip(
    selected: Boolean,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = when {
            selected -> MaterialTheme.colorScheme.primaryContainer
            isFocused -> MaterialTheme.colorScheme.surfaceVariant
            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        },
        border = BorderStroke(
            width = if (isFocused) 2.dp else 1.dp,
            color = when {
                isFocused -> Color.White
                selected -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
            }
        ),
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
