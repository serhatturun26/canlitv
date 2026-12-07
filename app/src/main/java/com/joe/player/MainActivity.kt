package com.joe.player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var player: ExoPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        player = ExoPlayer.Builder(this).build()

        setContent {
            MaterialTheme {
                PlayerScreen(exoPlayer = player!!)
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
    val scope = rememberCoroutineScope()

    var mode by remember { mutableIntStateOf(0) } // 0 = M3U8/Playlist URL, 1 = Xtream
    var streamOrPlaylistUrl by remember { mutableStateOf("") }
    var xtreamHost by remember { mutableStateOf("") }
    var xtreamUser by remember { mutableStateOf("") }
    var xtreamPass by remember { mutableStateOf("") }

    var channels by remember { mutableStateOf<List<ChannelItem>>(emptyList()) }
    var favoriteUrls by remember { mutableStateOf(favoritesStore.getFavoriteUrls()) }
    var showOnlyFavorites by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var activeChannelUrl by remember { mutableStateOf<String?>(null) }

    var statusText by remember { mutableStateOf("Bir M3U8 veya Xtream bilgisi girin.") }
    var isLoading by remember { mutableStateOf(false) }

    fun playUrl(url: String, channelName: String? = null) {
        activeChannelUrl = url
        exoPlayer.setMediaItem(MediaItem.fromUri(url))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        statusText = if (channelName != null) {
            "Oynatılıyor: $channelName"
        } else {
            "Oynatılıyor: $url"
        }
    }

    val visibleChannels = remember(channels, favoriteUrls, showOnlyFavorites, searchQuery) {
        channels.filter { channel ->
            val matchesFavorite = !showOnlyFavorites || favoriteUrls.contains(channel.url)
            val matchesSearch = searchQuery.isBlank() ||
                channel.name.contains(searchQuery.trim(), ignoreCase = true)
            matchesFavorite && matchesSearch
        }
    }

    Row(modifier = Modifier.fillMaxSize().padding(8.dp)) {
        Column(modifier = Modifier.weight(1.3f).fillMaxHeight()) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                    }
                },
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = statusText, style = MaterialTheme.typography.bodySmall)
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == 0,
                    onClick = { mode = 0 },
                    label = { Text("M3U8 / URL") }
                )
                FilterChip(
                    selected = mode == 1,
                    onClick = { mode = 1 },
                    label = { Text("Xtream") }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (mode == 0) {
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
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = xtreamUser,
                    onValueChange = { xtreamUser = it },
                    label = { Text("Kullanıcı Adı") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedTextField(
                    value = xtreamPass,
                    onValueChange = { xtreamPass = it },
                    label = { Text("Şifre") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                enabled = !isLoading,
                onClick = {
                    val targetUrl = if (mode == 0) {
                        streamOrPlaylistUrl
                    } else {
                        PlaylistParser.buildXtreamM3uUrl(xtreamHost, xtreamUser, xtreamPass)
                    }

                    scope.launch {
                        isLoading = true
                        statusText = "Yükleniyor..."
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
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isLoading) "Yükleniyor..." else "Yükle ve Oynat")
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = !showOnlyFavorites,
                    onClick = { showOnlyFavorites = false },
                    label = { Text("Tümü (${channels.size})") }
                )
                FilterChip(
                    selected = showOnlyFavorites,
                    onClick = { showOnlyFavorites = true },
                    label = { Text("Favoriler (${favoriteUrls.size})") }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Kanal ara...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(6.dp))

            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(visibleChannels, key = { it.url }) { channel ->
                    val isFav = favoriteUrls.contains(channel.url)
                    val isPlaying = activeChannelUrl == channel.url

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { playUrl(channel.url, channel.name) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = channel.name,
                                maxLines = 1,
                                style = if (isPlaying) {
                                    MaterialTheme.typography.titleSmall
                                } else {
                                    MaterialTheme.typography.bodyMedium
                                }
                            )
                            if (isPlaying) {
                                Text(
                                    text = "Şu an oynatılıyor",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                favoriteUrls = favoritesStore.toggleFavorite(channel.url)
                            }
                        ) {
                            Text(if (isFav) "★" else "☆")
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
