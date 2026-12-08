package com.example.gunestv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

data class Channel(
    val id: String,
    val name: String,
    val category: String,
    val streamUrl: String,
    val isFavorite: Boolean = false
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                GunesTvApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GunesTvApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Örnek başlangıç kanalları (Açık test yayınları)
    var channels by remember {
        mutableStateOf(
            listOf(
                Channel("1", "TRT Haber (Test)", "Haber", "https://tv-trthaber.medya.trt.com.tr/master.m3u8"),
                Channel("2", "TRT 1 (Test)", "Ulusal", "https://tv-trt1.medya.trt.com.tr/master.m3u8"),
                Channel("3", "Tears of Steel (HLS Test)", "Sinema", "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8")
            )
        )
    }

    var currentChannel by remember { mutableStateOf(channels.first()) }
    var selectedCategory by remember { mutableStateOf("Tümü") }
    var showAddDialog by remember { mutableStateOf(false) }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    LaunchedEffect(currentChannel) {
        exoPlayer.setMediaItem(MediaItem.fromUri(currentChannel.streamUrl))
        exoPlayer.prepare()
    }

    DisposableEffect(Unit) {
        onDispose { exoPlayer.release() }
    }

    val categories = remember(channels) {
        listOf("Tümü", "Favoriler") + channels.map { it.category }.distinct()
    }

    val filteredChannels = remember(channels, selectedCategory) {
        when (selectedCategory) {
            "Tümü" -> channels
            "Favoriler" -> channels.filter { it.isFavorite }
            else -> channels.filter { it.category == selectedCategory }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Güneş TV Player", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { showAddDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "M3U Liste Ekle")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF121212))
        ) {
            // Video Oynatıcı Alanı
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(230.dp)
                    .background(Color.Black)
            ) {
                AndroidView(
                    factory = {
                        PlayerView(it).apply {
                            player = exoPlayer
                            useController = true
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Aktif Kanal Bilgisi
            Surface(color = Color(0xFF1E1E1E), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color(0xFFFF9800))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Şu An İzleniyor: ${currentChannel.name}",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Kategori Sekmeleri
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(categories) { category ->
                    FilterChip(
                        selected = selectedCategory == category,
                        onClick = { selectedCategory = category },
                        label = { Text(category) }
                    )
                }
            }

            // Kanal Listesi
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(filteredChannels) { channel ->
                    ListItem(
                        modifier = Modifier.clickable { currentChannel = channel },
                        headlineContent = {
                            Text(
                                text = channel.name,
                                color = if (channel.id == currentChannel.id) Color(0xFFFF9800) else Color.White,
                                fontWeight = FontWeight.Medium
                            )
                        },
                        supportingContent = { Text(channel.category, color = Color.Gray) },
                        trailingContent = {
                            IconButton(onClick = {
                                channels = channels.map {
                                    if (it.id == channel.id) it.copy(isFavorite = !it.isFavorite) else it
                                }
                            }) {
                                Icon(
                                    imageVector = if (channel.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    contentDescription = "Favori",
                                    tint = if (channel.isFavorite) Color.Red else Color.Gray
                                )
                            }
                        }
                    )
                    HorizontalDivider(color = Color(0xFF2A2A2A))
                }
            }
        }
    }

    if (showAddDialog) {
        AddM3uDialog(
            onDismiss = { showAddDialog = false },
            onAddM3uUrl = { url ->
                scope.launch {
                    val parsed = parseM3uFromUrl(url)
                    if (parsed.isNotEmpty()) {
                        channels = channels + parsed
                    }
                    showAddDialog = false
                }
            },
            onAddSingleChannel = { name, category, url ->
                channels = channels + Channel(
                    id = System.currentTimeMillis().toString(),
                    name = name,
                    category = category.ifBlank { "Genel" },
                    streamUrl = url
                )
                showAddDialog = false
            }
        )
    }
}

@Composable
fun AddM3uDialog(
    onDismiss: () -> Unit,
    onAddM3uUrl: (String) -> Unit,
    onAddSingleChannel: (String, String, String) -> Unit
) {
    var m3uUrl by remember { mutableStateOf("") }
    var channelName by remember { mutableStateOf("") }
    var channelCategory by remember { mutableStateOf("Genel") }
    var streamUrl by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Yayın / M3U Listesi Ekle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Seçenek 1: M3U URL İçe Aktar", fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = m3uUrl,
                    onValueChange = { m3uUrl = it },
                    label = { Text("https://.../liste.m3u") },
                    singleLine = true
                )
                Button(
                    onClick = { if (m3uUrl.isNotBlank()) onAddM3uUrl(m3uUrl.trim()) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("M3U Listesini Yükle")
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Text("Seçenek 2: Tek Kanal Ekle", fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = channelName,
                    onValueChange = { channelName = it },
                    label = { Text("Kanal Adı") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = channelCategory,
                    onValueChange = { channelCategory = it },
                    label = { Text("Kategori (Haber, Spor vb.)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = streamUrl,
                    onValueChange = { streamUrl = it },
                    label = { Text("Yayın Linki (.m3u8)") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (channelName.isNotBlank() && streamUrl.isNotBlank()) {
                    onAddSingleChannel(channelName.trim(), channelCategory.trim(), streamUrl.trim())
                }
            }) {
                Text("Kanalı Ekle")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("İptal") }
        }
    )
}

suspend fun parseM3uFromUrl(m3uUrl: String): List<Channel> = withContext(Dispatchers.IO) {
    try {
        val lines = URL(m3uUrl).readText().lines()
        val result = mutableListOf<Channel>()
        var currentName = "Bilinmeyen Kanal"
        var currentCategory = "M3U Liste"

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#EXTINF:")) {
                currentName = trimmed.substringAfterLast(",").trim().ifBlank { "Kanal" }
                val groupMatch = Regex("""group-title="([^"]*)"""").find(trimmed)
                currentCategory = groupMatch?.groupValues?.get(1)?.ifBlank { "M3U Liste" } ?: "M3U Liste"
            } else if (trimmed.startsWith("http")) {
                result.add(
                    Channel(
                        id = "${System.currentTimeMillis()}_${result.size}",
                        name = currentName,
                        category = currentCategory,
                        streamUrl = trimmed
                    )
                )
            }
        }
        result
    } catch (e: Exception) {
        emptyList()
    }
}
