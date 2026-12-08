package com.tv2000.player.player

import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.tv2000.player.model.TvChannel
import com.tv2000.player.model.XtreamConfig
import com.tv2000.player.parser.PlaylistParser
import com.tv2000.player.storage.TvStorage
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
@Composable
fun TvPlayerScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val savedXtream = remember { TvStorage.getXtreamConfig(context) }
    val savedM3u = remember { TvStorage.getM3uUrl(context) }
    val savedTab = remember { TvStorage.getSelectedTab(context) }
    val initialChannels = remember { TvStorage.loadChannels(context) }
    val initialLastId = remember { TvStorage.getLastChannelId(context) }

    var selectedTab by remember { mutableIntStateOf(savedTab) }
    var m3uUrl by remember { mutableStateOf(savedM3u) }

    var xtreamHost by remember { mutableStateOf(savedXtream.host) }
    var xtreamUser by remember { mutableStateOf(savedXtream.username) }
    var xtreamPass by remember { mutableStateOf(savedXtream.password) }

    var channels by remember { mutableStateOf(initialChannels) }
    var activeChannel by remember {
        mutableStateOf(
            initialChannels.find { it.id == initialLastId } ?: initialChannels.firstOrNull()
        )
    }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("Tümü") }
    var isFormExpanded by remember { mutableStateOf(initialChannels.isEmpty()) }
    var isLoading by remember { mutableStateOf(false) }
    var statusMessage by remember {
        mutableStateOf(
            if (initialChannels.isNotEmpty()) {
                "${initialChannels.size} kayıtlı kanal yüklendi."
            } else {
                "Bir M3U/M3U8 bağlantısı veya Xtream bilgisi girin."
            }
        )
    }

    val categories = remember(channels) {
        listOf("Tümü") + channels.map { it.group }.distinct()
    }

    val filteredChannels = remember(channels, searchQuery, selectedCategory) {
        channels.filter { channel ->
            val matchesCategory = selectedCategory == "Tümü" || channel.group == selectedCategory
            val matchesQuery = searchQuery.isBlank() ||
                channel.name.contains(searchQuery.trim(), ignoreCase = true) ||
                channel.group.contains(searchQuery.trim(), ignoreCase = true)
            matchesCategory && matchesQuery
        }
    }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    fun playChannel(channel: TvChannel, autoPlay: Boolean = true) {
        activeChannel = channel
        TvStorage.saveLastChannelId(context, channel.id)
        statusMessage = if (autoPlay) "Yükleniyor: ${channel.name}" else "Hazır: ${channel.name}"
        exoPlayer.setMediaItem(MediaItem.fromUri(channel.streamUrl))
        exoPlayer.prepare()
        if (autoPlay) {
            exoPlayer.play()
        } else {
            exoPlayer.playWhenReady = false
        }
    }

    fun applyLoadedChannels(newChannels: List<TvChannel>, shouldPlayFirst: Boolean = true) {
        channels = newChannels
        TvStorage.saveChannels(context, newChannels)
        selectedCategory = "Tümü"
        searchQuery = ""
        if (newChannels.isNotEmpty()) {
            isFormExpanded = false
            val target = newChannels.find { it.id == TvStorage.getLastChannelId(context) } ?: newChannels.first()
            playChannel(target, autoPlay = shouldPlayFirst)
        } else {
            statusMessage = "Kanal bulunamadı."
        }
    }

    fun loadM3uSource() {
        scope.launch {
            isLoading = true
            statusMessage = "M3U8 / liste yükleniyor..."
            val currentXtream = XtreamConfig(xtreamHost, xtreamUser, xtreamPass)
            TvStorage.saveSourceSettings(context, 0, m3uUrl, currentXtream)
            try {
                val result = PlaylistParser.loadFromM3uOrStreamUrl(m3uUrl)
                applyLoadedChannels(result, shouldPlayFirst = true)
            } catch (e: Exception) {
                statusMessage = e.message ?: "Hata oluştu"
            } finally {
                isLoading = false
            }
        }
    }

    fun loadXtreamSource() {
        scope.launch {
            isLoading = true
            statusMessage = "Xtream kanalları çekiliyor..."
            val currentXtream = XtreamConfig(xtreamHost, xtreamUser, xtreamPass)
            TvStorage.saveSourceSettings(context, 1, m3uUrl, currentXtream)
            try {
                val result = PlaylistParser.loadFromXtream(currentXtream)
                applyLoadedChannels(result, shouldPlayFirst = true)
            } catch (e: Exception) {
                statusMessage = e.message ?: "Xtream hatası"
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        activeChannel?.let { last ->
            exoPlayer.setMediaItem(MediaItem.fromUri(last.streamUrl))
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
                if (isPlaying && activeChannel != null) {
                    statusMessage = "Yayında: ${activeChannel!!.name}"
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
            .background(Color(0xFF0E1117))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        // Üst Marka Başlığı ve Hızlı İşlemler
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Tv,
                    contentDescription = null,
                    tint = Color(0xFF00E5FF)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "2000TV",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (channels.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            if (selectedTab == 0) loadM3uSource() else loadXtreamSource()
                        },
                        enabled = !isLoading
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Listeyi Yenile",
                            tint = Color(0xFF00E5FF)
                        )
                    }
                }
                TextButton(onClick = { isFormExpanded = !isFormExpanded }) {
                    Text(
                        text = if (isFormExpanded) "Gizle" else "Giriş Bilgileri",
                        color = Color(0xFF90CAF9)
                    )
                    Icon(
                        imageVector = if (isFormExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = Color(0xFF90CAF9)
                    )
                }
            }
        }

        // Video Oynatıcı Alanı
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(195.dp)
                .background(Color.Black)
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

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "$statusMessage (${filteredChannels.size} kanal)",
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFFB0BEC5)
        )

        // Açılır / Kapanır Kaynak Giriş Formu
        if (isFormExpanded) {
            Spacer(modifier = Modifier.height(6.dp))

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color(0xFF161B22),
                contentColor = Color(0xFF00E5FF)
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = {
                        selectedTab = 0
                        TvStorage.saveSourceSettings(
                            context,
                            0,
                            m3uUrl,
                            XtreamConfig(xtreamHost, xtreamUser, xtreamPass)
                        )
                    },
                    text = { Text("M3U / M3U8") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = {
                        selectedTab = 1
                        TvStorage.saveSourceSettings(
                            context,
                            1,
                            m3uUrl,
                            XtreamConfig(xtreamHost, xtreamUser, xtreamPass)
                        )
                    },
                    text = { Text("Xtream Codes") }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (selectedTab == 0) {
                OutlinedTextField(
                    value = m3uUrl,
                    onValueChange = { m3uUrl = it },
                    label = { Text("M3U8 veya M3U Bağlantısı") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = { loadM3uSource() },
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isLoading) "Yükleniyor..." else "Yayın / Listeyi Aç")
                }
            } else {
                OutlinedTextField(
                    value = xtreamHost,
                    onValueChange = { xtreamHost = it },
                    label = { Text("Sunucu (örn: http://panel.ornek.com:8080)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = xtreamUser,
                        onValueChange = { xtreamUser = it },
                        label = { Text("Kullanıcı Adı") },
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
                }
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = { loadXtreamSource() },
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isLoading) "Bağlanılıyor..." else "Xtream Giriş Yap")
                }
            }
        }

        // Arama ve Kategori Filtresi
        if (channels.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Kanal ara...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "Temizle")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(4.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(categories) { category ->
                    FilterChip(
                        selected = selectedCategory == category,
                        onClick = { selectedCategory = category },
                        label = { Text(category, maxLines = 1) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Kanal Listesi (Kalan tüm dikey alanı alır)
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(filteredChannels, key = { it.id }) { channel ->
                val isSelected = activeChannel?.id == channel.id
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) Color(0xFF1F3A4D) else Color(0xFF161B22)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { playChannel(channel, autoPlay = true) }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color(0xFF00E5FF)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = channel.name,
                                color = Color.White,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = channel.group,
                                color = Color(0xFF90A4AE),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }
}
