package com.example.iptvplayer.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.iptvplayer.model.CategoryItem
import com.example.iptvplayer.model.ChannelItem
import com.example.iptvplayer.model.PlaylistSource
import com.example.iptvplayer.network.XtreamAndM3uClient
import kotlinx.coroutines.launch

@Composable
fun PlayerScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("iptv_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val client = remember { XtreamAndM3uClient() }

    var modeXtream by remember { mutableStateOf(true) }
    var serverUrl by remember { mutableStateOf(prefs.getString("server", "") ?: "") }
    var username by remember { mutableStateOf(prefs.getString("user", "") ?: "") }
    var password by remember { mutableStateOf(prefs.getString("pass", "") ?: "") }
    var m3uUrl by remember { mutableStateOf(prefs.getString("m3u", "") ?: "") }

    var categories by remember { mutableStateOf<List<CategoryItem>>(emptyList()) }
    var channels by remember { mutableStateOf<List<ChannelItem>>(emptyList()) }
    var selectedCatId by remember { mutableStateOf("all") }
    var currentChannel by remember { mutableStateOf<ChannelItem?>(null) }
    var statusText by remember { mutableStateOf("Liste bilgisi girip Yükle butonuna basın.") }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    DisposableEffect(Unit) {
        onDispose { exoPlayer.release() }
    }

    fun playChannel(channel: ChannelItem) {
        currentChannel = channel
        exoPlayer.setMediaItem(MediaItem.fromUri(channel.streamUrl))
        exoPlayer.prepare()
        exoPlayer.play()
    }

    fun loadPlaylist() {
        scope.launch {
            statusText = "Yükleniyor..."
            try {
                val source = if (modeXtream) {
                    prefs.edit()
                        .putString("server", serverUrl)
                        .putString("user", username)
                        .putString("pass", password)
                        .apply()
                    PlaylistSource.Xtream(serverUrl, username, password)
                } else {
                    prefs.edit().putString("m3u", m3uUrl).apply()
                    PlaylistSource.M3uUrl(m3uUrl)
                }

                val (cats, chs) = client.loadChannels(source)
                categories = cats
                channels = chs
                selectedCatId = cats.firstOrNull()?.id ?: "all"
                statusText = "${chs.size} kanal yüklendi."
            } catch (e: Exception) {
                statusText = "Hata: ${e.localizedMessage ?: "Bağlantı başarısız"}"
            }
        }
    }

    val filteredChannels = remember(channels, selectedCatId) {
        if (selectedCatId == "all" || selectedCatId == "Tümü") channels
        else channels.filter {
            if (modeXtream) it.categoryId == selectedCatId else it.groupTitle == selectedCatId
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply { player = exoPlayer }
            },
            modifier = Modifier.fillMaxWidth().height(220.dp)
        )

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = currentChannel?.let { "Yayında: ${it.name}" } ?: statusText,
            style = MaterialTheme.typography.titleMedium
        )

        Row(modifier = Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = modeXtream,
                onClick = { modeXtream = true },
                label = { Text("Xtream") }
            )
            FilterChip(
                selected = !modeXtream,
                onClick = { modeXtream = false },
                label = { Text("M3U URL") }
            )
        }

        if (modeXtream) {
            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                label = { Text("Sunucu (http://domain:port)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Kullanıcı") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Şifre") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            OutlinedTextField(
                value = m3uUrl,
                onValueChange = { m3uUrl = it },
                label = { Text("M3U / M3U8 Bağlantısı") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        Button(onClick = { loadPlaylist() }, modifier = Modifier.fillMaxWidth()) {
            Text("Listeyi Yükle ve Kaydet")
        }

        if (categories.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(categories) { cat ->
                    FilterChip(
                        selected = selectedCatId == cat.id,
                        onClick = { selectedCatId = cat.id },
                        label = { Text(cat.name) }
                    )
                }
            }
        }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(filteredChannels) { channel ->
                ListItem(
                    headlineContent = { Text(channel.name) },
                    supportingContent = { Text(channel.groupTitle) },
                    modifier = Modifier.clickable { playChannel(channel) }
                )
                HorizontalDivider()
            }
        }
    }
}
