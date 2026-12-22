package com.example.tvxtream.ui

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.tvxtream.data.LiveStreamItem
import com.example.tvxtream.network.XtreamApi
import kotlinx.coroutines.launch

@Composable
fun TvPlayerScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var host by remember { mutableStateOf("http://example.com:8080") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Bilgileri girip bağlanın") }
    var channels by remember { mutableStateOf<List<LiveStreamItem>>(emptyList()) }
    var currentUrl by remember { mutableStateOf<String?>(null) }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    DisposableEffect(Unit) {
        onDispose { exoPlayer.release() }
    }

    LaunchedEffect(currentUrl) {
        val url = currentUrl ?: return@LaunchedEffect
        exoPlayer.setMediaItem(MediaItem.fromUri(url))
        exoPlayer.prepare()
        exoPlayer.play()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E1117))
            .padding(12.dp)
    ) {
        val isCompactPhone = maxWidth < 600.dp

        @Composable
        fun ControlsAndList(modifier: Modifier) {
            Column(
                modifier = modifier,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Xtream TV Giriş",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Host URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Kullanıcı") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Şifre") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        scope.launch {
                            runCatching {
                                status = "Yükleniyor..."
                                val api = XtreamApi.create(host.trim())
                                channels = api.getLiveStreams(username.trim(), password.trim())
                                status = "Kanal sayısı: ${channels.size}"
                            }.onFailure { e ->
                                status = "Hata: ${e.localizedMessage ?: "Bağlantı başarısız"}"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Bağlan ve Listele")
                }

                Text(status, color = Color(0xFFB8C2CC), style = MaterialTheme.typography.bodySmall)

                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(channels, key = { it.streamId }) { ch ->
                        val cleanHost = host.trim().removeSuffix("/")
                        val streamUrl = "$cleanHost/live/${username.trim()}/${password.trim()}/${ch.streamId}.m3u8"
                        Text(
                            text = ch.name,
                            color = Color.White,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { currentUrl = streamUrl }
                                .padding(vertical = 10.dp, horizontal = 8.dp)
                        )
                    }
                }
            }
        }

        @Composable
        fun PlayerPane(modifier: Modifier) {
            AndroidView(
                modifier = modifier,
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                }
            )
        }

        if (isCompactPhone) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PlayerPane(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                )
                ControlsAndList(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                ControlsAndList(
                    modifier = Modifier
                        .width(340.dp)
                        .fillMaxHeight()
                )
                PlayerPane(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }
    }
}
