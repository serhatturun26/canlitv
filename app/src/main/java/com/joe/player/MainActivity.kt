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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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

    val loadButtonFocusRequester = remember { FocusRequester() }
    val fullScreenButtonFocusRequester = remember { FocusRequester() }

    var mode by remember { mutableIntStateOf(savedConfig.mode) }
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

    var statusText by remember { mutableStateOf("Kumanda OK tuşuyla kaynağı yükleyin veya kanal seçin.") }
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

    // Kumanda Geri tuşu: Panel açıksa önce tam ekrana geç, tam ekrandaysa normal geri davranışı
    BackHandler(enabled = isPanelVisible && activeChannelUrl != null) {
        isPanelVisible = false
        fullScreenButtonFocusRequester.requestFocus()
    }

    // Açılışta odak doğrudan "Yükle ve Oynat" butonuna gelsin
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
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Sol Alan: Sinema Kartı Oynatıcı
        Column(
            modifier = Modifier
                .weight(if (isPanelVisible) 1.35f else 1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Card(
                shape = RoundedCornerShape(18.dp),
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
                            text = if (isPanelVisible) "⛶ Tam Ekran" else "☰ Kanal Listesi (OK)",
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
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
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

        // Sağ Alan: Kaynak Giriş ve Kanal Listesi
        if (isPanelVisible) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Yayın Kaynağı",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TvChoiceChip(
                                selected = mode == 0,
                                label = "M3U8",
                                onClick = { mode = 0 }
                            )
                            TvChoiceChip(
                                selected = mode == 1,
                                label = "Xtream",
                                onClick = { mode = 1 }
                            )
                        }
                    }

                    if (mode == 0) {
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = xtreamUser,
                                onValueChange = { xtreamUser = it },
                                label = { Text("Kullanıcı") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = xtreamPass,
                                onValueChange = { xtreamPass = it },
                                label = { Text("Şifre") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    var isLoadBtnFocused by remember { mutableStateOf(false) }

                    Button(
                        enabled = !isLoading,
                        shape = RoundedCornerShape(12.dp),
                        border = if (isLoadBtnFocused) BorderStroke(2.dp, Color.White) else null,
                        onClick = {
                            favoritesStore.saveSourceConfig(
                                SavedSourceConfig(
                                    mode = mode,
                                    m3uUrl = streamOrPlaylistUrl,
                                    xtreamHost = xtreamHost,
                                    xtreamUser = xtreamUser,
                                    xtreamPass = xtreamPass
                                )
                            )
                            val targetUrl = if (mode == 0) {
                                streamOrPlaylistUrl
                            } else {
                                PlaylistParser.buildXtreamM3uUrl(xtreamHost, xtreamUser, xtreamPass)
                            }

                            scope.launch {
                                isLoading = true
                                statusText = "Liste yükleniyor..."
                                try {
                                    val loaded = PlaylistParser.loadChannelsFromInput(targetUrl)
                                    channels = loaded
                                    if (loaded.isNotEmpty()) {
                                        playUrl(loaded.first().url, loaded.first().name)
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
                            .height(46.dp)
                            .focusRequester(loadButtonFocusRequester)
                            .onFocusChanged { isLoadBtnFocused = it.isFocused }
                    ) {
                        Text(
                            text = if (isLoading) "Yükleniyor..." else "Yükle ve Oynat",
                            fontWeight = FontWeight.Bold
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TvChoiceChip(
                            selected = !showOnlyFavorites,
                            label = "Tümü (${channels.size})",
                            onClick = { showOnlyFavorites = false }
                        )
                        TvChoiceChip(
                            selected = showOnlyFavorites,
                            label = "★ Favoriler (${favoriteUrls.size})",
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

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(visibleChannels, key = { it.url }) { channel ->
                            val isFav = favoriteUrls.contains(channel.url)
                            val isPlaying = activeChannelUrl == channel.url
                            var isRowFocused by remember { mutableStateOf(false) }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = when {
                                    isRowFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { isRowFocused = it.isFocused }
                                    .focusable()
                                    .clickable { playUrl(channel.url, channel.name) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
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
            }
        }
    }
}

@Composable
private fun TvChoiceChip(
    selected: Boolean,
    label: String,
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
        modifier = Modifier
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}
