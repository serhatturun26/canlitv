package com.example.iptv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import com.example.iptv.model.PlayerQualityMode
import com.example.iptv.model.StreamItem
import com.example.iptv.network.LocalQrServer
import com.example.iptv.network.PlaylistLoader
import com.example.iptv.ui.generateQrBitmap
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var qrServer: LocalQrServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val scope = rememberCoroutineScope()
            val loader = remember { PlaylistLoader() }

            var mode by remember { mutableStateOf(PlayerQualityMode.LITE) }
            var channels by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
            var activeUrl by remember { mutableStateOf("") }
            var status by remember { mutableStateOf("Hazır — QR veya Xtream ile liste yükle") }
            var showQrModal by remember { mutableStateOf(false) }

            var host by remember { mutableStateOf("http://192.168.1.109:8080") }
            var user by remember { mutableStateOf("") }
            var pass by remember { mutableStateOf("") }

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

            val exoPlayer = remember(trackSelector) {
                ExoPlayer.Builder(this)
                    .setTrackSelector(trackSelector)
                    .build()
            }

            DisposableEffect(exoPlayer) {
                onDispose { exoPlayer.release() }
            }

            fun applyPayload(payload: String) {
                val trimmed = payload.trim()
                if (trimmed.startsWith("xtream|", ignoreCase = true)) {
                    val parts = trimmed.split("|")
                    if (parts.size >= 4) {
                        host = parts[1]
                        user = parts[2]
                        pass = parts[3]
                        scope.launch {
                            runCatching {
                                val list = loader.loadXtream(host, user, pass)
                                channels = list
                                status = "Xtream yüklendi: ${list.size} kanal"
                                list.firstOrNull()?.let {
                                    activeUrl = it.url
                                    exoPlayer.setMediaItem(MediaItem.fromUri(it.url))
                                    exoPlayer.prepare()
                                    exoPlayer.playWhenReady = true
                                }
                            }.onFailure { status = "Xtream hatası: ${it.message}" }
                        }
                    }
                } else {
                    val list = loader.parseM3u8Content(trimmed)
                    channels = list
                    status = "M3U8 yüklendi: ${list.size} kanal"
                    list.firstOrNull()?.let {
                        activeUrl = it.url
                        exoPlayer.setMediaItem(MediaItem.fromUri(it.url))
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = true
                    }
                }
            }

            DisposableEffect(Unit) {
                val server = LocalQrServer(8080, "192.168.1.109") { incoming ->
                    runOnUiThread {
                        applyPayload(incoming)
                        showQrModal = false
                    }
                }.also { it.start() }
                qrServer = server
                onDispose { server.stop() }
            }

            val qrUrl = remember { qrServer?.getQrUrl() ?: "http://192.168.1.109:8080" }

            MaterialTheme {
                Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(onClick = {
                            mode = if (mode == PlayerQualityMode.LITE) {
                                PlayerQualityMode.QUALITY
                            } else {
                                PlayerQualityMode.LITE
                            }
                        }) {
                            Text(if (mode == PlayerQualityMode.LITE) "Mod: LITE" else "Mod: KALİTE")
                        }
                        Button(onClick = { showQrModal = true }) {
                            Text("QR Gönder")
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply { player = exoPlayer }
                        },
                        update = { it.player = exoPlayer },
                        modifier = Modifier.fillMaxWidth().height(220.dp)
                    )

                    Spacer(Modifier.height(8.dp))
                    Text(status, style = MaterialTheme.typography.bodyMedium)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(host, { host = it }, label = { Text("Host") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(user, { user = it }, label = { Text("User") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(pass, { pass = it }, label = { Text("Pass") }, modifier = Modifier.weight(1f))
                    }
                    Button(
                        onClick = { applyPayload("xtream|$host|$user|$pass") },
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        Text("Xtream Yükle")
                    }

                    Spacer(Modifier.height(8.dp))
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(channels) { item ->
                            ListItem(
                                headlineContent = { Text(item.name) },
                                supportingContent = { Text(item.group) },
                                modifier = Modifier.clickable {
                                    activeUrl = item.url
                                    exoPlayer.setMediaItem(MediaItem.fromUri(item.url))
                                    exoPlayer.prepare()
                                    exoPlayer.playWhenReady = true
                                }
                            )
                        }
                    }

                    if (showQrModal) {
                        AlertDialog(
                            onDismissRequest = { showQrModal = false },
                            confirmButton = {
                                TextButton(onClick = { showQrModal = false }) { Text("Kapat") }
                            },
                            title = { Text("Aynı Ağdan QR İle Gönder") },
                            text = {
                                Column {
                                    Text(qrUrl)
                                    Spacer(Modifier.height(8.dp))
                                    val bmp = remember(qrUrl) { generateQrBitmap(qrUrl) }
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "QR Kod",
                                        modifier = Modifier.size(220.dp)
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
