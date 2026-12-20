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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

class MainActivity : ComponentActivity() {
    private var qrServer: LocalQrServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val scope = rememberCoroutineScope()
            val loader = remember { PlaylistLoader() }
            val httpClient = remember { OkHttpClient() }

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

            var isLoggedIn by remember { mutableStateOf(false) }
            var loginTab by remember { mutableStateOf(0) } // 0: Xtream, 1: M3U8, 2: QR

            var mode by remember { mutableStateOf(PlayerQualityMode.LITE) }
            var channels by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
            var selectedCategory by remember { mutableStateOf("Tümü") }
            var activeUrl by remember { mutableStateOf("") }
            var activeName by remember { mutableStateOf("Yayın seçilmedi") }
            var searchQuery by remember { mutableStateOf("") }
            var status by remember { mutableStateOf("Hazır") }
            var isLoading by remember { mutableStateOf(false) }

            var host by remember { mutableStateOf("http://192.168.1.109:8080") }
            var user by remember { mutableStateOf("") }
            var pass by remember { mutableStateOf("") }
            var m3uInput by remember { mutableStateOf("") }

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
                if (trimmed.isEmpty()) return
                isLoading = true

                if (trimmed.startsWith("xtream|", ignoreCase = true)) {
                    val parts = trimmed.split("|")
                    if (parts.size >= 4) {
                        host = parts[1].trim()
                        user = parts[2].trim()
                        pass = parts[3].trim()
                        scope.launch {
                            runCatching {
                                val list = loader.loadXtream(host, user, pass)
                                channels = list
                                selectedCategory = "Tümü"
                                status = "Xtream yüklendi: ${list.size} kanal"
                                isLoggedIn = true
                                list.firstOrNull()?.let { playChannel(it) }
                            }.onFailure {
                                status = "Xtream hatası: ${it.message}"
                            }
                            isLoading = false
                        }
                    } else {
                        status = "Geçersiz Xtream bilgisi"
                        isLoading = false
                    }
                } else if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                    scope.launch {
                        runCatching {
                            val content = withContext(Dispatchers.IO) {
                                httpClient.newCall(Request.Builder().url(trimmed).build())
                                    .execute().use { it.body?.string().orEmpty() }
                            }
                            val list = loader.parseM3u8Content(content)
                            channels = list
                            selectedCategory = "Tümü"
                            status = "M3U8 yüklendi: ${list.size} kanal"
                            isLoggedIn = list.isNotEmpty()
                            list.firstOrNull()?.let { playChannel(it) }
                        }.onFailure {
                            status = "M3U8 URL hatası: ${it.message}"
                        }
                        isLoading = false
                    }
                } else {
                    val list = loader.parseM3u8Content(trimmed)
                    channels = list
                    selectedCategory = "Tümü"
                    status = "M3U8 yüklendi: ${list.size} kanal"
                    isLoggedIn = list.isNotEmpty()
                    list.firstOrNull()?.let { playChannel(it) }
                    isLoading = false
                }
            }

            DisposableEffect(Unit) {
                val server = LocalQrServer(8080, "192.168.1.109") { incoming ->
                    runOnUiThread { applyPayload(incoming) }
                }.also { it.start() }
                qrServer = server
                onDispose { server.stop() }
            }

            val qrUrl = remember { qrServer?.getQrUrl() ?: "http://192.168.1.109:8080" }

            val categories = remember(channels) {
                val groups = channels.map { it.group.ifBlank { "Genel" } }.distinct()
                listOf("Tümü") + groups
            }

            val visibleChannels = remember(channels, selectedCategory, searchQuery) {
                channels.filter { item ->
                    val groupMatch = selectedCategory == "Tümü" ||
                        item.group.ifBlank { "Genel" } == selectedCategory
                    val searchMatch = searchQuery.isBlank() ||
                        item.name.contains(searchQuery, ignoreCase = true)
                    groupMatch && searchMatch
                }
            }

            MaterialTheme(colorScheme = darkColors) {
                if (!isLoggedIn) {
                    // GİRİŞ EKRANI (Xtream / M3U8 / QR)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(bgDark)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            "IPTV Player",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            "Başlamak için Xtream, M3U8 veya aynı ağdan QR kod kullan",
                            fontSize = 13.sp,
                            color = textMuted,
                            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(cardDark)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("Xtream", "M3U8", "QR Kod").forEachIndexed { idx, label ->
                                val selected = loginTab == idx
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (selected) accentBlue else Color.Transparent)
                                        .clickable { loginTab = idx }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        label,
                                        color = if (selected) Color.White else textMuted,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(cardDark)
                                .border(1.dp, borderDark, RoundedCornerShape(16.dp))
                                .padding(16.dp)
                        ) {
                            when (loginTab) {
                                0 -> {
                                    OutlinedTextField(
                                        value = host,
                                        onValueChange = { host = it },
                                        label = { Text("Host / URL") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedTextField(
                                        value = user,
                                        onValueChange = { user = it },
                                        label = { Text("Kullanıcı Adı") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedTextField(
                                        value = pass,
                                        onValueChange = { pass = it },
                                        label = { Text("Şifre") },
                                        singleLine = true,
                                        visualTransformation = PasswordVisualTransformation(),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Button(
                                        onClick = { applyPayload("xtream|$host|$user|$pass") },
                                        enabled = !isLoading,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth().height(48.dp)
                                    ) {
                                        Text(if (isLoading) "Yükleniyor..." else "Xtream ile Giriş")
                                    }
                                }

                                1 -> {
                                    OutlinedTextField(
                                        value = m3uInput,
                                        onValueChange = { m3uInput = it },
                                        label = { Text("M3U8 URL veya İçeriği") },
                                        minLines = 5,
                                        maxLines = 8,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Button(
                                        onClick = { applyPayload(m3uInput) },
                                        enabled = !isLoading,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth().height(48.dp)
                                    ) {
                                        Text(if (isLoading) "Yükleniyor..." else "M3U8 ile Giriş")
                                    }
                                }

                                2 -> {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            "Telefonu aynı Wi-Fi'ye bağla ve okut:",
                                            fontSize = 12.sp,
                                            color = textMuted
                                        )
                                        Text(
                                            qrUrl,
                                            color = accentBlue,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                                        )
                                        val bmp = remember(qrUrl) { generateQrBitmap(qrUrl) }
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "QR Kod",
                                            modifier = Modifier
                                                .size(220.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(Color.White)
                                                .padding(8.dp)
                                        )
                                        Text(
                                            "Gönderim yapıldığında otomatik açılır",
                                            fontSize = 12.sp,
                                            color = textMuted,
                                            modifier = Modifier.padding(top = 10.dp)
                                        )
                                    }
                                }
                            }

                            if (status.isNotBlank()) {
                                Text(
                                    status,
                                    fontSize = 12.sp,
                                    color = textMuted,
                                    modifier = Modifier.padding(top = 12.dp)
                                )
                            }
                        }
                    }
                } else {
                    // ANA OYNATICI EKRANI (Sol: Kategoriler, Sağ: Kanallar)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(bgDark)
                            .padding(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    activeName,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1
                                )
                                Text(status, fontSize = 11.sp, color = textMuted, maxLines = 1)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = {
                                        mode = if (mode == PlayerQualityMode.LITE) {
                                            PlayerQualityMode.QUALITY
                                        } else {
                                            PlayerQualityMode.LITE
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = cardDark),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(if (mode == PlayerQualityMode.LITE) "LITE" else "KALİTE", fontSize = 12.sp)
                                }
                                Button(
                                    onClick = { isLoggedIn = false },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text("Giriş", fontSize = 12.sp)
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(205.dp)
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

                        Spacer(Modifier.height(8.dp))

                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = { Text("Kanal Ara") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // SOL: KATEGORİLER
                            LazyColumn(
                                modifier = Modifier
                                    .weight(0.36f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(cardDark)
                                    .border(1.dp, borderDark, RoundedCornerShape(14.dp))
                                    .padding(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(categories) { cat ->
                                    val isSelected = cat == selectedCategory
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (isSelected) accentBlue else Color.Transparent)
                                            .clickable { selectedCategory = cat }
                                            .padding(horizontal = 10.dp, vertical = 10.dp)
                                    ) {
                                        Text(
                                            text = cat,
                                            fontSize = 12.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) Color.White else textMuted,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }

                            // SAĞ: KANALLAR
                            LazyColumn(
                                modifier = Modifier
                                    .weight(0.64f)
                                    .fillMaxHeight(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(visibleChannels) { item ->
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
                                            .padding(horizontal = 12.dp, vertical = 11.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                item.name,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color.White,
                                                fontSize = 13.sp,
                                                maxLines = 1
                                            )
                                            Text(
                                                item.group.ifBlank { "Genel" },
                                                color = if (isSelected) Color(0xFFDBEAFE) else textMuted,
                                                fontSize = 10.sp,
                                                maxLines = 1
                                            )
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            if (isSelected) "CANLI" else "İZLE",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) Color.White else accentBlue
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
