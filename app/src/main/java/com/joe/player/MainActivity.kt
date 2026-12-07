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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val JoeTvColorScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF06202C),
    primaryContainer = Color(0xFF0E2A47),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFFFBBF24),
    onSecondary = Color(0xFF231600),
    background = Color(0xFF05080F),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xE60B1120),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xCC162033),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155)
)

private const val ALL_GROUP = "__ALL__"
private const val FAV_GROUP = "__FAV__"

class MainActivity : ComponentActivity() {

    private var player: ExoPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        player = ExoPlayer.Builder(this).build()

        setContent {
            MaterialTheme(colorScheme = JoeTvColorScheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    TvOverlayPlayerScreen(exoPlayer = player!!)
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
fun TvOverlayPlayerScreen(exoPlayer: ExoPlayer) {
    val context = LocalContext.current
    val favoritesStore = remember { FavoritesStore(context) }
    val savedConfig = remember { favoritesStore.loadSourceConfig() }
    val scope = rememberCoroutineScope()
    val channelListState = rememberLazyListState()

    val firstChannelFocusRequester = remember { FocusRequester() }
    val menuButtonFocusRequester = remember { FocusRequester() }

    var isMenuOpen by remember { mutableStateOf(true) }
    var showSourceDialog by remember { mutableStateOf(false) }

    var sourceMode by remember { mutableIntStateOf(savedConfig.mode) }
    var streamOrPlaylistUrl by remember { mutableStateOf(savedConfig.m3uUrl) }
    var xtreamHost by remember { mutableStateOf(savedConfig.xtreamHost) }
    var xtreamUser by remember { mutableStateOf(savedConfig.xtreamUser) }
    var xtreamPass by remember { mutableStateOf(savedConfig.xtreamPass) }

    var channels by remember { mutableStateOf<List<ChannelItem>>(emptyList()) }
    var favoriteUrls by remember { mutableStateOf(favoritesStore.getFavoriteUrls()) }
    var selectedGroup by remember { mutableStateOf(ALL_GROUP) }
    var searchQuery by remember { mutableStateOf("") }

    var activeChannel by remember { mutableStateOf<ChannelItem?>(null) }
    var showZapBanner by remember { mutableStateOf(false) }
    var zapTrigger by remember { mutableIntStateOf(0) }
    var statusText by remember { mutableStateOf("Menüden kaynak yükleyin veya kanal seçin.") }
    var isLoading by remember { mutableStateOf(false) }

    val groups = remember(channels) {
        channels.map { it.group }.distinct()
    }

    val filteredChannels = remember(channels, favoriteUrls, selectedGroup, searchQuery) {
        channels.filter { channel ->
            val matchesGroup = when (selectedGroup) {
                ALL_GROUP -> true
                FAV_GROUP -> favoriteUrls.contains(channel.url)
                else -> channel.group == selectedGroup
            }
            val matchesSearch = searchQuery.isBlank() ||
                channel.name.contains(searchQuery.trim(), ignoreCase = true)
            matchesGroup && matchesSearch
        }
    }

    fun playChannel(channel: ChannelItem, openBanner: Boolean = true) {
        activeChannel = channel
        exoPlayer.setMediaItem(MediaItem.fromUri(channel.url))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        statusText = "Yayın: ${channel.name}"
        if (openBanner) {
            showZapBanner = true
            zapTrigger += 1
        }
    }

    fun switchChannelByOffset(offset: Int) {
        val pool = if (filteredChannels.isNotEmpty()) filteredChannels else channels
        if (pool.isEmpty()) return
        val currentIdx = pool.indexOfFirst { it.url == activeChannel?.url && it.name == activeChannel?.name }
        val targetIdx = if (currentIdx == -1) 0 else (currentIdx + offset + pool.size) % pool.size
        val target = pool[targetIdx]
        playChannel(target, openBanner = true)
        scope.launch {
            channelListState.animateScrollToItem(targetIdx)
        }
    }

    // Alt Zap bilgi barı 4 saniye sonra otomatik gizlensin
    LaunchedEffect(zapTrigger, showZapBanner) {
        if (showZapBanner) {
            delay(4000)
            showZapBanner = false
        }
    }

    // Geri tuşu: Menü açıksa kapat, kapalıysa menüyü aç
    BackHandler(enabled = !showSourceDialog) {
        if (isMenuOpen) {
            isMenuOpen = false
            runCatching { menuButtonFocusRequester.requestFocus() }
        } else {
            isMenuOpen = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown || showSourceDialog) {
                    return@onPreviewKeyEvent false
                }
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
                        if (!isMenuOpen) {
                            switchChannelByOffset(-1)
                            true
                        } else false
                    }
                    Key.DirectionDown -> {
                        if (!isMenuOpen) {
                            switchChannelByOffset(1)
                            true
                        } else false
                    }
                    Key.DirectionCenter, Key.Enter -> {
                        if (!isMenuOpen) {
                            isMenuOpen = true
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
    ) {
        // 1. TAM EKRAN YAYIN KATMANI
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = !isMenuOpen
                    isFocusable = false
                }
            },
            update = { playerView ->
                playerView.useController = !isMenuOpen
            },
            modifier = Modifier.fillMaxSize()
        )

        // 2. MENÜ KAPALIYKEN SAĞ ÜST HIZLI MENÜ BUTONU
        if (!isMenuOpen) {
            var isBtnFocused by remember { mutableStateOf(false) }

            Surface(
                color = if (isBtnFocused) MaterialTheme.colorScheme.primary else Color(0xB3090D16),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    width = if (isBtnFocused) 2.dp else 1.dp,
                    color = if (isBtnFocused) Color.White else MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                ),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(14.dp)
                    .focusRequester(menuButtonFocusRequester)
                    .onFocusChanged { isBtnFocused = it.isFocused }
                    .focusable()
                    .clickable { isMenuOpen = true }
            ) {
                Text(
                    text = "☰ Kanallar & Menü",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (isBtnFocused) MaterialTheme.colorScheme.onPrimary else Color.White,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                )
            }
        }

        // 3. YARI SAYDAM SOL KATEGORİ + KANAL MENÜSÜ (Güneş TV tarzı overlay)
        if (isMenuOpen) {
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.76f)
                    .background(Color(0xE6080E1A))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // SOL SÜTUN: KATEGORİLER + KAYNAK BUTONU
                Column(
                    modifier = Modifier
                        .width(175.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xB3111B2E))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "JOE TV",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                    )

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        item(key = ALL_GROUP) {
                            GroupNavItem(
                                title = "Tüm Kanallar (${channels.size})",
                                selected = selectedGroup == ALL_GROUP,
                                onClick = { selectedGroup = ALL_GROUP }
                            )
                        }
                        item(key = FAV_GROUP) {
                            GroupNavItem(
                                title = "★ Favoriler (${favoriteUrls.size})",
                                selected = selectedGroup == FAV_GROUP,
                                onClick = { selectedGroup = FAV_GROUP }
                            )
                        }
                        itemsIndexed(groups, key = { idx, g -> "${idx}_$g" }) { _, groupName ->
                            GroupNavItem(
                                title = groupName,
                                selected = selectedGroup == groupName,
                                onClick = { selectedGroup = groupName }
                            )
                        }
                    }

                    var isSourceBtnFocused by remember { mutableStateOf(false) }
                    Button(
                        onClick = { showSourceDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        border = if (isSourceBtnFocused) BorderStroke(2.dp, Color.White) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .onFocusChanged { isSourceBtnFocused = it.isFocused }
                    ) {
                        Text(
                            text = if (channels.isEmpty()) "+ Kaynak Yükle" else "⚙ Kaynak / Hesap",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // ORTA/SAĞ SÜTUN: ARAMA + KANAL LİSTESİ
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xB3111B2E))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = { Text("Kanal ara...") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )

                        var isCloseFocused by remember { mutableStateOf(false) }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isCloseFocused) MaterialTheme.colorScheme.primary else Color(0x881E293B),
                            border = BorderStroke(
                                width = if (isCloseFocused) 2.dp else 1.dp,
                                color = if (isCloseFocused) Color.White else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .height(54.dp)
                                .onFocusChanged { isCloseFocused = it.isFocused }
                                .focusable()
                                .clickable { isMenuOpen = false }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            ) {
                                Text(
                                    text = "Tam Ekran",
                                    fontWeight = FontWeight.Bold,
                                    color = if (isCloseFocused) MaterialTheme.colorScheme.onPrimary else Color.White
                                )
                            }
                        }
                    }

                    Text(
                        text = if (isLoading) "Liste yükleniyor..." else "$statusText • ${filteredChannels.size} kanal",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (filteredChannels.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (channels.isEmpty()) {
                                    "Henüz kanal yok. Sol alttan 'Kaynak Yükle' ile Xtream veya M3U8 ekleyin."
                                } else {
                                    "Bu filtrede kanal bulunamadı."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            state = channelListState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            itemsIndexed(
                                items = filteredChannels,
                                key = { index, item -> "${index}_${item.url}" }
                            ) { index, channel ->
                                val isFav = favoriteUrls.contains(channel.url)
                                val isPlaying = activeChannel?.url == channel.url && activeChannel?.name == channel.name
                                var isRowFocused by remember { mutableStateOf(false) }

                                val focusMod = if (index == 0) {
                                    Modifier.focusRequester(firstChannelFocusRequester)
                                } else {
                                    Modifier
                                }

                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = when {
                                        isRowFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                                        isPlaying -> MaterialTheme.colorScheme.primaryContainer
                                        else -> Color(0x88182438)
                                    },
                                    border = BorderStroke(
                                        width = if (isRowFocused) 2.dp else 1.dp,
                                        color = when {
                                            isRowFocused -> Color.White
                                            isPlaying -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                        }
                                    ),
                                    modifier = focusMod
                                        .fillMaxWidth()
                                        .onFocusChanged { isRowFocused = it.isFocused }
                                        .focusable()
                                        .clickable {
                                            playChannel(channel, openBanner = true)
                                            isMenuOpen = false
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 12.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "%03d".format(index + 1),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.width(42.dp)
                                        )

                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = channel.name,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                fontWeight = if (isPlaying || isRowFocused) FontWeight.Bold else FontWeight.Medium,
                                                color = Color.White
                                            )
                                            Text(
                                                text = if (isPlaying) "▶ CANLI YAYINDA" else channel.group,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = if (isPlaying) Color(0xFF4ADE80) else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        var isFavFocused by remember { mutableStateOf(false) }
                                        Surface(
                                            shape = CircleShape,
                                            color = if (isFavFocused) MaterialTheme.colorScheme.secondary.copy(alpha = 0.3f) else Color.Transparent,
                                            border = if (isFavFocused) BorderStroke(1.5.dp, Color.White) else null,
                                            modifier = Modifier
                                                .size(34.dp)
                                                .onFocusChanged { isFavFocused = it.isFocused }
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

        // 4. ALT ZAP BİLGİ BARI (Kanal değiştiğinde 4 sn görünür)
        if (!isMenuOpen && showZapBanner && activeChannel != null) {
            val ch = activeChannel!!
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xE609101D),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 14.dp)
                    .fillMaxWidth(0.88f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF22C55E))
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = ch.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Kategori: ${ch.group}  •  ▲/▼ ile kanal değiştir  •  OK ile menüyü aç",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 5. KAYNAK / HESAP YÜKLEME PENCERESİ
        if (showSourceDialog) {
            AlertDialog(
                onDismissRequest = { if (!isLoading) showSourceDialog = false },
                containerColor = Color(0xFF0F172A),
                title = {
                    Text(
                        text = "Yayın Kaynağı (Xtream / M3U8)",
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = sourceMode == 0,
                                onClick = { sourceMode = 0 },
                                label = { Text("M3U8 / URL") }
                            )
                            FilterChip(
                                selected = sourceMode == 1,
                                onClick = { sourceMode = 1 },
                                label = { Text("Xtream Codes") }
                            )
                        }

                        if (sourceMode == 0) {
                            OutlinedTextField(
                                value = streamOrPlaylistUrl,
                                onValueChange = { streamOrPlaylistUrl = it },
                                label = { Text(".m3u8 veya .m3u Linki") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            OutlinedTextField(
                                value = xtreamHost,
                                onValueChange = { xtreamHost = it },
                                label = { Text("Host (örn. http://panel:8080)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        if (statusText.startsWith("Hata")) {
                            Text(
                                text = statusText,
                                color = Color(0xFFF87171),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        enabled = !isLoading,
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
                                    selectedGroup = ALL_GROUP
                                    if (loaded.isNotEmpty()) {
                                        showSourceDialog = false
                                        playChannel(loaded.first(), openBanner = false)
                                        delay(150)
                                        runCatching { firstChannelFocusRequester.requestFocus() }
                                    } else {
                                        statusText = "Hata: Kanal bulunamadı."
                                    }
                                } catch (e: Exception) {
                                    statusText = "Hata: ${e.localizedMessage ?: "Bağlantı başarısız"}"
                                } finally {
                                    isLoading = false
                                }
                            }
                        }
                    ) {
                        Text(if (isLoading) "Yükleniyor..." else "Yükle ve Oynat")
                    }
                },
                dismissButton = {
                    TextButton(
                        enabled = !isLoading,
                        onClick = { showSourceDialog = false }
                    ) {
                        Text("Kapat")
                    }
                }
            )
        }
    }
}

@Composable
private fun GroupNavItem(
    title: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = when {
            isFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            selected -> MaterialTheme.colorScheme.primaryContainer
            else -> Color.Transparent
        },
        border = BorderStroke(
            width = if (isFocused) 2.dp else 1.dp,
            color = when {
                isFocused -> Color.White
                selected -> MaterialTheme.colorScheme.primary
                else -> Color.Transparent
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable { onClick() }
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Normal,
            color = if (selected || isFocused) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
        )
    }
}
