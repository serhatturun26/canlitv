package com.example.iptv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

            val bgDark = Color(0xFF090D16)
            val cardDark = Color(0xFF131A2D)
            val borderDark = Color(0xFF26324E)
            val accentBlue = Color(0xFF3B82F6)
            val textMuted = Color(0xFF94A3B8)

            val darkColors = darkColorScheme(
                primary = accentBlue,
                background = bgDark,
                surface = cardDark,
                onPrimary = Color.White,
                onBackground = Color(0xFFF1F5F9),
                onSurface = Color(0xFFF1F5F9)
            )

            var mode by remember { mutableStateOf(PlayerQualityMode.LITE) }
            var channels by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
            var activeUrl by remember { mutableStateOf("") }
            var activeName by remember { mutableStateOf("Yayın seçilmedi") }
            var searchQuery by remember { mutableStateOf("") }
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

            fun playChannel(item: StreamItem) {
                activeUrl = item.url
                activeName = item.name
                exoPlayer.setMediaItem(MediaItem.fromUri(item.url))
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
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
                                list.firstOrNull()?.let { playChannel(it) }
                            }.onFailure { status = "Xtream hatası: ${it.message}" }
                        }
                    }
                } else {
                    val list = loader.parseM3u8Content(trimmed)
                    channels = list
                    status = "M3U8 yüklendi: ${list.size} kanal"
                    list.firstOrNull()?.let { playChannel(it) }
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
            val filteredChannels = remember(channels, searchQuery) {
                if (searchQuery.isBlank()) channels
                else channels.filter { it.name.contains(searchQuery, ignoreCase = true) }
            }

            MaterialTheme(colorScheme = darkColors) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(bgDark)
                        .padding(12.dp)
                ) {
                    // Üst Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "IPTV Player",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(activeName, fontSize = 12.sp, color = textMuted)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    mode = if (mode == PlayerQualityMode.LITE) {
                                        PlayerQualityMode.QUALITY
                                    } else {
                                        PlayerQualityMode.LITE
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = cardDark)
                            ) {
                                Text(if (mode == PlayerQualityMode.LITE) "LITE" else "KALİTE")
                            }
                            Button(
                                onClick = { showQrModal = true },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("QR Gönder")
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Video Alanı
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(215.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.dp, borderDark, RoundedCornerShape(16.dp))
                            .background(Color.Black)
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply { player = exoPlayer }
                            },
                            update = { it.player = exoPlayer },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // Xtream Kartı
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(cardDark)
                            .border(1.dp, borderDark, RoundedCornerShape(14.dp))
                            .padding(10.dp)
                    ) {
                        Text(status, fontSize = 12.sp, color = textMuted)
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = host,
                                onValueChange = { host = it },
                                label = { Text("Host") },
                                singleLine = true,
                                modifier = Modifier.weight(1.3f)
                            )
                            OutlinedTextField(
                                value = user,
                                onValueChange = { user = it },
                                label = { Text("User") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = pass,
                                onValueChange = { pass = it },
                                label = { Text("Pass") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { applyPayload("xtream|$host|$user|$pass") },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Xtream Yükle")
                            }
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = { Text("Kanal Ara") },
                                singleLine = true,
                                modifier = Modifier.weight(1.4f)
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Kanal Listesi
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filteredChannels) { item ->
                            val isSelected = item.url == activeUrl
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelected) Color(0xFF1D4ED8) else cardDark)
                                    .border(
                                        1.dp,
                                        if (isSelected) accentBlue else borderDark,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable { playChannel(item) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        item.name,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        fontSize = 14.sp
                                    )
                                    Text(
                                        item.group,
                                        color = if (isSelected) Color(0xFFDBEAFE) else textMuted,
                                        fontSize = 11.sp
                                    )
                                }
                                Text(
                                    if (isSelected) "OYNATILIYOR" else "İZLE",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) Color.White else accentBlue
                                )
                            }
                        }
                    }

                    if (showQrModal) {
                        AlertDialog(
                            onDismissRequest = { showQrModal = false },
                            containerColor = cardDark,
                            confirmButton = {
                                TextButton(onClick = { showQrModal = false }) {
                                    Text("Kapat")
                                }
                            },
                            title = { Text("Aynı Ağdan QR İle Gönder", color = Color.White) },
                            text = {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        qrUrl,
                                        color = accentBlue,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    val bmp = remember(qrUrl) { generateQrBitmap(qrUrl) }
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "QR Kod",
                                        modifier = Modifier
                                            .size(220.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color.White)
                                            .padding(6.dp)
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
