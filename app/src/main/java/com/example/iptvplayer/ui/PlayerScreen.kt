package com.example.iptvplayer.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.iptvplayer.model.*
import com.example.iptvplayer.network.EpgManager
import com.example.iptvplayer.network.XtreamAndM3uClient
import kotlinx.coroutines.launch
import java.net.URLEncoder

@Composable
fun PlayerScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("iptv_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val client = remember { XtreamAndM3uClient() }
    val epgManager = remember { EpgManager() }

    var modeXtream by remember { mutableStateOf(true) }
    var showLoginPanel by remember { mutableStateOf(true) }
    var isFullscreen by remember { mutableStateOf(false) }

    var serverUrl by remember { mutableStateOf(prefs.getString("server", "") ?: "") }
    var username by remember { mutableStateOf(prefs.getString("user", "") ?: "") }
    var password by remember { mutableStateOf(prefs.getString("pass", "") ?: "") }
    var m3uUrl by remember { mutableStateOf(prefs.getString("m3u", "") ?: "") }

    var selectedTab by remember { mutableStateOf(ContentType.LIVE) }
    var categories by remember { mutableStateOf<List<CategoryItem>>(emptyList()) }
    var itemsList by remember { mutableStateOf<List<MediaContentItem>>(emptyList()) }
    var selectedCatId by remember { mutableStateOf("all") }
    var currentTitle by remember { mutableStateOf("Liste bilgisi girip Yükle butonuna basın.") }

    var epgMap by remember { mutableStateOf>(emptyMap()) }
    var epgStatus by remember { mutableStateOf("") }

    var activeSeries by remember { mutableStateOf<MediaContentItem?>(null) }
    var episodes by remember { mutableStateOf<List<EpisodeItem>>(emptyList()) }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply { playWhenReady = true }
    }

    DisposableEffect(Unit) {
        onDispose { exoPlayer.release() }
    }

    // Tam ekrandayken Geri tuşu tam ekrandan çıkarır
    BackHandler(enabled = isFullscreen) {
        isFullscreen = false
    }

    fun playUrl(title: String, url: String) {
        currentTitle = "Oynatılıyor: $title"
        exoPlayer.setMediaItem(MediaItem.fromUri(url))
        exoPlayer.prepare()
        exoPlayer.play()
        isFullscreen = true
    }

    fun getSource(): PlaylistSource = if (modeXtream) {
        PlaylistSource.Xtream(serverUrl, username, password)
    } else {
        PlaylistSource.M3uUrl(m3uUrl)
    }

    fun triggerXtreamEpgIfNeeded(src: PlaylistSource) {
        if (src is PlaylistSource.Xtream && epgMap.isEmpty()) {
            val base = src.serverUrl.trim().removeSuffix("/")
            val user = URLEncoder.encode(src.username.trim(), "UTF-8")
            val pass = URLEncoder.encode(src.password.trim(), "UTF-8")
            val xmltvUrl = "$base/xmltv.php?username=$user&password=$pass"

            scope.launch {
                epgStatus = "EPG yükleniyor..."
                try {
                    epgMap = epgManager.fetchCurrentPrograms(xmltvUrl)
                    epgStatus = "EPG hazır (${epgMap.size} kanal)"
                } catch (_: Exception) {
                    epgStatus = "EPG alınamadı"
                }
            }
        }
    }

    fun loadTabContent(type: ContentType) {
        selectedTab = type
        scope.launch {
            currentTitle = "Yükleniyor..."
            try {
                if (modeXtream) {
                    prefs.edit()
                        .putString("server", serverUrl)
                        .putString("user", username)
                        .putString("pass", password)
                        .apply()
                } else {
                    prefs.edit().putString("m3u", m3uUrl).apply()
                }
                val source = getSource()
                val (cats, list) = client.loadContent(source, type)
                categories = cats
                itemsList = list
                selectedCatId = cats.firstOrNull()?.id ?: "all"
                currentTitle = "${list.size} içerik yüklendi."
                if (list.isNotEmpty()) showLoginPanel = false
                if (type == ContentType.LIVE) {
                    triggerXtreamEpgIfNeeded(source)
                }
            } catch (e: Exception) {
                currentTitle = "Hata: ${e.localizedMessage ?: "Bağlantı hatası"}"
            }
        }
    }

    fun onItemClicked(item: MediaContentItem) {
        if (item.contentType == ContentType.SERIES) {
            val src = getSource()
            if (src is PlaylistSource.Xtream) {
                activeSeries = item
                scope.launch {
                    episodes = client.fetchSeriesEpisodes(src, item.id)
                }
            } else if (item.streamUrl.isNotBlank()) {
                playUrl(item.name, item.streamUrl)
            }
        } else {
            val nowProgram = item.epgChannelId?.let { epgMap[it]?.title }
            val displayTitle = if (nowProgram != null) "${item.name} ($nowProgram)" else item.name
            playUrl(displayTitle, item.streamUrl)
        }
    }

    val filteredItems = remember(itemsList, selectedCatId) {
        if (selectedCatId == "all" || selectedCatId == "Tümü") itemsList
        else itemsList.filter {
            if (modeXtream) it.categoryId == selectedCatId else it.groupTitle == selectedCatId
        }
    }

    // Tam Ekran Oynatıcı Modu
    if (isFullscreen) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusable()
                .onKeyEvent { event ->
                    if (event.type == KeyEventType.KeyUp &&
                        (event.key == Key.Back || event.key == Key.Escape)
                    ) {
                        isFullscreen = false
                        true
                    } else {
                        false
                    }
                }
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            OutlinedButton(
                onClick = { isFullscreen = false },
                modifier = Modifier.padding(16.dp)
            ) {
                Text("Tam Ekrandan Çık")
            }
        }
        return
    }

    if (activeSeries != null) {
        AlertDialog(
            onDismissRequest = { activeSeries = null; episodes = emptyList() },
            title = { Text(activeSeries?.name ?: "Bölümler") },
            text = {
                if (episodes.isEmpty()) {
                    Text("Bölümler yükleniyor...")
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(episodes) { ep ->
                            ListItem(
                                headlineContent = { Text(ep.title) },
                                modifier = Modifier
                                    .focusable()
                                    .clickable {
                                        playUrl("${activeSeries?.name} - ${ep.title}", ep.streamUrl)
                                        activeSeries = null
                                    }
                            )
                            HorizontalDivider()
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activeSeries = null; episodes = emptyList() }) {
                    Text("Kapat")
                }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        AndroidView(
            factory = { ctx -> PlayerView(ctx).apply { player = exoPlayer } },
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .focusable()
                .clickable { isFullscreen = true }
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = currentTitle,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { isFullscreen = true }) {
                Text("Tam Ekran")
            }
            TextButton(onClick = { showLoginPanel = !showLoginPanel }) {
                Text(if (showLoginPanel) "Girişi Gizle" else "Liste Ayarı")
            }
        }

        if (epgStatus.isNotBlank()) {
            Text(
                text = epgStatus,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }

        if (showLoginPanel) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = modeXtream, onClick = { modeXtream = true }, label = { Text("Xtream") })
                FilterChip(selected = !modeXtream, onClick = { modeXtream = false }, label = { Text("M3U URL") })
            }
            if (modeXtream) {
                OutlinedTextField(
                    value = serverUrl, onValueChange = { serverUrl = it },
                    label = { Text("Sunucu (http://domain:port)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = username, onValueChange = { username = it },
                        label = { Text("Kullanıcı") }, singleLine = true, modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = password, onValueChange = { password = it },
                        label = { Text("Şifre") }, singleLine = true, modifier = Modifier.weight(1f)
                    )
                }
            } else {
                OutlinedTextField(
                    value = m3uUrl, onValueChange = { m3uUrl = it },
                    label = { Text("M3U / M3U8 URL") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Button(
                onClick = { loadTabContent(selectedTab) },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
            ) {
                Text("Listeyi Yükle ve Kaydet")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedTab == ContentType.LIVE,
                onClick = { loadTabContent(ContentType.LIVE) },
                label = { Text("Canlı TV") }
            )
            FilterChip(
                selected = selectedTab == ContentType.VOD,
                onClick = { loadTabContent(ContentType.VOD) },
                label = { Text("Filmler") }
            )
            FilterChip(
                selected = selectedTab == ContentType.SERIES,
                onClick = { loadTabContent(ContentType.SERIES) },
                label = { Text("Diziler") }
            )
        }

        if (categories.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(categories) { cat ->
                    FilterChip(
                        selected = selectedCatId == cat.id,
                        onClick = { selectedCatId = cat.id },
                        label = { Text(cat.name) }
                    )
                }
            }
        }

        LazyColumn(modifier = Modifier.fillMaxSize().padding(top = 6.dp)) {
            items(filteredItems) { item ->
                val activeProgram = item.epgChannelId?.let { epgMap[it]?.title }
                val subtitle = when {
                    item.contentType == ContentType.SERIES -> "Dizi - Bölümleri Gör"
                    activeProgram != null -> "Şimdi: $activeProgram"
                    else -> item.groupTitle
                }
                ListItem(
                    headlineContent = { Text(item.name) },
                    supportingContent = { Text(subtitle) },
                    modifier = Modifier
                        .focusable()
                        .clickable { onItemClicked(item) }
                )
                HorizontalDivider()
            }
        }
    }
}
