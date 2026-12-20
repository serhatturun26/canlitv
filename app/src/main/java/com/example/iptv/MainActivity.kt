package com.example.iptv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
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

@Composable
private fun Modifier.tvFocusHighlight(
    isFocused: Boolean,
    isActive: Boolean = false,
    idleBg: Color = Color.Transparent,
    idleBorder: Color = Color.Transparent,
    cornerRadius: Int = 8
): Modifier {
    val shape = RoundedCornerShape(cornerRadius.dp)
    val bgBrush = when {
        isFocused -> Brush.horizontalGradient(
            listOf(Color(0xFF38BDF8), Color(0xFF0284C7))
        )
        isActive -> Brush.horizontalGradient(
            listOf(Color(0xFF1D4ED8), Color(0xFF2563EB))
        )
        else -> Brush.horizontalGradient(listOf(idleBg, idleBg))
    }
    val borderColor = when {
        isFocused -> Color(0xFFE0F2FE)
        isActive -> Color(0xFF60A5FA)
        else -> idleBorder
    }
    val borderWidth = if (isFocused) 2.5.dp else 1.dp

    return this
        .clip(shape)
        .background(bgBrush)
        .border(borderWidth, borderColor, shape)
}

class MainActivity : ComponentActivity() {
    private var qrServer: LocalQrServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val scope = rememberCoroutineScope()
            val loader = remember { PlaylistLoader() }
            val httpClient = remember { OkHttpClient() }

            // Korunan renk paleti
            val bgDark = Color(0xFF090D16)
            val cardDark = Color(0xFF131A2D)
            val borderDark = Color(0xFF26324E)
            val accentBlue = Color(0xFF3B82F6)
            val focusCyan = Color(0xFF7DD3FC)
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
            var navSection by remember { mutableStateOf("Canlı TV") }
            var showSearchBar by remember { mutableStateOf(false) }

            var mode by remember { mutableStateOf(PlayerQualityMode.LITE) }
            var channels by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
            var recentUrls by remember { mutableStateOf<List<String>>(emptyList()) }
            var favoriteUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
            var selectedCategory by remember { mutableStateOf("Tümü") }
            var activeUrl by remember { mutableStateOf("") }
            var activeName by remember { mutableStateOf("Yayın seçilmedi") }
            var activeGroup by remember { mutableStateOf("") }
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
                activeGroup = item.group.ifBlank { "Genel" }
                recentUrls = (listOf(item.url) + recentUrls.filterNot { it == item.url }).take(30)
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
                                status = "Xtream: ${list.size} kanal"
                                isLoggedIn = true
                                list.firstOrNull()?.let { playChannel(it) }
                            }.onFailure { status = "Xtream hatası: ${it.message}" }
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
                            status = "M3U8: ${list.size} kanal"
                            isLoggedIn = list.isNotEmpty()
                            list.firstOrNull()?.let { playChannel(it) }
                        }.onFailure { status = "M3U8 URL hatası: ${it.message}" }
                        isLoading = false
                    }
                } else {
                    val list = loader.parseM3u8Content(trimmed)
                    channels = list
                    selectedCategory = "Tümü"
                    status = "M3U8: ${list.size} kanal"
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
                listOf("Favoriler", "Son İzlenenler", "Tümü") + groups
            }

            val visibleChannels = remember(channels, selectedCategory, searchQuery, favoriteUrls, recentUrls, navSection) {
                channels.filter { item ->
                    val sectionMatch = when (navSection) {
                        "Diziler" -> item.group.contains("dizi", true) || item.group.contains("series", true)
                        "Filmler" -> item.group.contains("film", true) || item.group.contains("movie", true) || item.group.contains("vod", true)
                        else -> true
                    }
                    val catMatch = when (selectedCategory) {
                        "Favoriler" -> favoriteUrls.contains(item.url)
                        "Son İzlenenler" -> recentUrls.contains(item.url)
                        "Tümü" -> true
                        else -> item.group.ifBlank { "Genel" } == selectedCategory
                    }
                    val searchMatch = searchQuery.isBlank() || item.name.contains(searchQuery, ignoreCase = true)
                    sectionMatch && catMatch && searchMatch
                }
            }

            MaterialTheme(colorScheme = darkColors) {
                if (!isLoggedIn) {
                    // GİRİŞ EKRANI
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(bgDark)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(accentBlue)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("IPTV PLAYER TV", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("Xtream, M3U8 veya QR Kod ile bağlan", color = textMuted, fontSize = 13.sp)
                        Spacer(Modifier.height(14.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(cardDark)
                                .border(1.dp, borderDark, RoundedCornerShape(10.dp))
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("Xtream", "M3U8", "QR Kod").forEachIndexed { idx, label ->
                                var focused by remember { mutableStateOf(false) }
                                val selected = loginTab == idx
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .onFocusChanged { focused = it.isFocused }
                                        .focusable()
                                        .tvFocusHighlight(isFocused = focused, isActive = selected)
                                        .clickable { loginTab = idx }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(cardDark)
                                .border(1.dp, borderDark, RoundedCornerShape(14.dp))
                                .padding(16.dp)
                        ) {
                            when (loginTab) {
                                0 -> {
                                    OutlinedTextField(host, { host = it }, label = { Text("Host / URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedTextField(user, { user = it }, label = { Text("Kullanıcı Adı") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedTextField(pass, { pass = it }, label = { Text("Şifre") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                                    Spacer(Modifier.height(12.dp))
                                    Button(
                                        onClick = { applyPayload("xtream|$host|$user|$pass") },
                                        enabled = !isLoading,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth().height(48.dp)
                                    ) {
                                        Text(if (isLoading) "Yükleniyor..." else "Xtream ile Giriş")
                                    }
                                }

                                1 -> {
                                    OutlinedTextField(m3uInput, { m3uInput = it }, label = { Text("M3U8 URL veya İçeriği") }, minLines = 5, maxLines = 8, modifier = Modifier.fillMaxWidth())
                                    Spacer(Modifier.height(12.dp))
                                    Button(
                                        onClick = { applyPayload(m3uInput) },
                                        enabled = !isLoading,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth().height(48.dp)
                                    ) {
                                        Text(if (isLoading) "Yükleniyor..." else "M3U8 ile Giriş")
                                    }
                                }

                                2 -> {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                                        Text("Aynı ağdaki telefondan okut:", color = textMuted, fontSize = 12.sp)
                                        Text(qrUrl, color = focusCyan, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
                                        val bmp = remember(qrUrl) { generateQrBitmap(qrUrl) }
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "QR Kod",
                                            modifier = Modifier
                                                .size(210.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color.White)
                                                .padding(6.dp)
                                        )
                                    }
                                }
                            }
                            if (status.isNotBlank()) {
                                Text(status, color = textMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                            }
                        }
                    }
                } else {
                    // 4 BÖLMELİ EKRAN
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(bgDark)
                            .padding(6.dp)
                    ) {
                        if (showSearchBar) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = { Text("Kanal Ara") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // 1) EN SOL MENÜ
                            Column(
                                modifier = Modifier
                                    .width(96.dp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(cardDark)
                                    .border(1.dp, borderDark, RoundedCornerShape(10.dp))
                                    .padding(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(accentBlue)
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("TV", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                                }

                                listOf("Arama", "Canlı TV", "Diziler", "Filmler").forEach { item ->
                                    var focused by remember { mutableStateOf(false) }
                                    val selected = if (item == "Arama") showSearchBar else navSection == item
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onFocusChanged { focused = it.isFocused }
                                            .focusable()
                                            .tvFocusHighlight(isFocused = focused, isActive = selected)
                                            .clickable {
                                                if (item == "Arama") showSearchBar = !showSearchBar
                                                else navSection = item
                                            }
                                            .padding(horizontal = 6.dp, vertical = 10.dp)
                                    ) {
                                        Text(item, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    }
                                }

                                Spacer(Modifier.weight(1f))

                                var modeFocused by remember { mutableStateOf(false) }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { modeFocused = it.isFocused }
                                        .focusable()
                                        .tvFocusHighlight(isFocused = modeFocused, idleBg = bgDark)
                                        .clickable {
                                            mode = if (mode == PlayerQualityMode.LITE) PlayerQualityMode.QUALITY else PlayerQualityMode.LITE
                                        }
                                        .padding(horizontal = 6.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        if (mode == PlayerQualityMode.LITE) "Mod: LITE" else "Mod: KALİTE",
                                        color = if (modeFocused) Color.White else focusCyan,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                var loginFocused by remember { mutableStateOf(false) }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { loginFocused = it.isFocused }
                                        .focusable()
                                        .tvFocusHighlight(isFocused = loginFocused, idleBg = bgDark)
                                        .clickable { isLoggedIn = false }
                                        .padding(horizontal = 6.dp, vertical = 8.dp)
                                ) {
                                    Text("Giriş / QR", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            // 2) KATEGORİLER
                            LazyColumn(
                                modifier = Modifier
                                    .weight(0.26f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(cardDark)
                                    .border(1.dp, borderDark, RoundedCornerShape(10.dp))
                                    .padding(4.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                itemsIndexed(categories) { _, cat ->
                                    var focused by remember { mutableStateOf(false) }
                                    val selected = cat == selectedCategory
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onFocusChanged { focused = it.isFocused }
                                            .focusable()
                                            .tvFocusHighlight(isFocused = focused, isActive = selected, cornerRadius = 7)
                                            .clickable { selectedCategory = cat }
                                            .padding(horizontal = 8.dp, vertical = 9.dp)
                                    ) {
                                        Text(
                                            text = cat,
                                            color = if (focused || selected) Color.White else textMuted,
                                            fontSize = 11.sp,
                                            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }

                            // 3) NUMARALI KANALLAR
                            LazyColumn(
                                modifier = Modifier
                                    .weight(0.34f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(cardDark)
                                    .border(1.dp, borderDark, RoundedCornerShape(10.dp))
                                    .padding(4.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                itemsIndexed(visibleChannels) { index, item ->
                                    var rowFocused by remember { mutableStateOf(false) }
                                    var starFocused by remember { mutableStateOf(false) }
                                    val selected = item.url == activeUrl
                                    val isFav = favoriteUrls.contains(item.url)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onFocusChanged { rowFocused = it.isFocused }
                                            .focusable()
                                            .tvFocusHighlight(
                                                isFocused = rowFocused,
                                                isActive = selected,
                                                idleBg = bgDark,
                                                cornerRadius = 7
                                            )
                                            .clickable { playChannel(item) }
                                            .padding(horizontal = 8.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${index + 1}",
                                            color = if (rowFocused || selected) Color.White else focusCyan,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.width(28.dp)
                                        )
                                        Text(
                                            text = item.name,
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = if (rowFocused || selected) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = if (isFav) "★" else "☆",
                                            color = if (starFocused) Color(0xFFFDE047) else Color.White,
                                            fontSize = 13.sp,
                                            modifier = Modifier
                                                .padding(start = 4.dp)
                                                .onFocusChanged { starFocused = it.isFocused }
                                                .focusable()
                                                .clickable {
                                                    favoriteUrls = if (isFav) favoriteUrls - item.url else favoriteUrls + item.url
                                                }
                                        )
                                    }
                                }
                            }

                            // 4) SAĞ ÖNİZLEME & BİLGİ PANELİ
                            Column(
                                modifier = Modifier
                                    .weight(0.40f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(cardDark)
                                    .border(1.dp, borderDark, RoundedCornerShape(10.dp))
                                    .padding(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(175.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(1.5.dp, focusCyan, RoundedCornerShape(8.dp))
                                        .background(Color.Black)
                                ) {
                                    AndroidView(
                                        factory = { ctx -> PlayerView(ctx).apply { player = exoPlayer } },
                                        update = { it.player = exoPlayer },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(bgDark)
                                        .padding(8.dp)
                                ) {
                                    Text(activeName, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                                    Text(activeGroup, color = focusCyan, fontSize = 11.sp, maxLines = 1)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = if (mode == PlayerQualityMode.LITE) "LITE (720p max)" else "KALİTE (ABR)",
                                        color = textMuted,
                                        fontSize = 10.sp
                                    )
                                    Text(status, color = textMuted, fontSize = 10.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
