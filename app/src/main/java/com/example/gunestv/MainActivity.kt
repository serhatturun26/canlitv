package com.example.gunestv

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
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
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL

data class Channel(
    val id: String,
    val name: String,
    val category: String,
    val streamUrl: String,
    val isFavorite: Boolean = false
)

private val defaultChannels = listOf(
    Channel("1", "TRT Haber (Test)", "Haber", "https://tv-trthaber.medya.trt.com.tr/master.m3u8"),
    Channel("2", "TRT 1 (Test)", "Ulusal", "https://tv-trt1.medya.trt.com.tr/master.m3u8"),
    Channel("3", "Tears of Steel (HLS Test)", "Sinema", "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8")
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
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    var channels by remember {
        mutableStateOf(loadChannels(context))
    }

    var currentChannel by remember {
        mutableStateOf(channels.firstOrNull() ?: defaultChannels.first())
    }
    var selectedCategory by remember { mutableStateOf("Tümü") }
    var searchQuery by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    fun updateChannels(newList: List<Channel>) {
        channels = newList
        saveChannels(context, newList)
        if (currentChannel.id !in newList.map { it.id } && newList.isNotEmpty()) {
            currentChannel = newList.first()
        }
    }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    LaunchedEffect(currentChannel.streamUrl) {
        if (currentChannel.streamUrl.isNotBlank()) {
            exoPlayer.setMediaItem(MediaItem.fromUri(currentChannel.streamUrl))
            exoPlayer.prepare()
        }
    }

    LaunchedEffect(isFullscreen) {
        activity?.requestedOrientation = if (isFullscreen) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            exoPlayer.release()
        }
    }

    val categories = remember(channels) {
        listOf("Tümü", "Favoriler") + channels.map { it.category }.distinct()
    }

    val filteredChannels = remember(channels, selectedCategory, searchQuery) {
        channels.filter { channel ->
            val matchesCategory = when (selectedCategory) {
                "Tümü" -> true
                "Favoriler" -> channel.isFavorite
                else -> channel.category == selectedCategory
            }
            val matchesQuery = searchQuery.isBlank() ||
                channel.name.contains(searchQuery, ignoreCase = true) ||
                channel.category.contains(searchQuery, ignoreCase = true)
            matchesCategory && matchesQuery
        }
    }

    Scaffold(
        topBar = {
            if (!isFullscreen) {
                TopAppBar(
                    title = { Text("Güneş TV Player", fontWeight = FontWeight.Bold) },
                    actions = {
                        IconButton(onClick = { showAddDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = "M3U Liste Ekle")
                        }
                    }
                )
            }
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
                    .then(
                        if (isFullscreen) Modifier.weight(1f)
                        else Modifier.height(230.dp)
                    )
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

                IconButton(
                    onClick = { isFullscreen = !isFullscreen },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .background(Color(0x88000000), shape = MaterialTheme.shapes.small)
                ) {
                    Icon(
                        imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        contentDescription = "Tam Ekran",
                        tint = Color.White
                    )
                }
            }

            if (!isFullscreen) {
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

                // Arama Kutusu
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    placeholder = { Text("Kanal veya kategori ara...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Temizle")
                            }
                        }
                    },
                    singleLine = true
                )

                if (statusMessage != null) {
                    Text(
                        text = statusMessage!!,
                        color = Color(0xFFFFB74D),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                }

                // Kategori Sekmeleri
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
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
                    items(filteredChannels, key = { it.id }) { channel ->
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
                                    val updated = channels.map {
                                        if (it.id == channel.id) it.copy(isFavorite = !it.isFavorite) else it
                                    }
                                    updateChannels(updated)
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
    }

    if (showAddDialog) {
        AddM3uDialog(
            onDismiss = { showAddDialog = false },
            onAddM3uUrl = { url ->
                showAddDialog = false
                statusMessage = "M3U listesi indiriliyor..."
                scope.launch {
                    val parsed = parseM3uFromUrl(url)
                    if (parsed.isNotEmpty()) {
                        updateChannels(channels + parsed)
                        statusMessage = "${parsed.size} kanal eklendi."
                    } else {
                        statusMessage = "M3U listesi okunamadı veya boş."
                    }
                }
            },
            onAddSingleChannel = { name, category, url ->
                val newChannel = Channel(
                    id = System.currentTimeMillis().toString(),
                    name = name,
                    category = category.ifBlank { "Genel" },
                    streamUrl = url
                )
                updateChannels(channels + newChannel)
                statusMessage = "\"$name\" eklendi."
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

private fun saveChannels(context: Context, list: List<Channel>) {
    val array = JSONArray()
    list.forEach { ch ->
        array.put(
            JSONObject().apply {
                put("id", ch.id)
                put("name", ch.name)
                put("category", ch.category)
                put("streamUrl", ch.streamUrl)
                put("isFavorite", ch.isFavorite)
            }
        )
    }
    context.getSharedPreferences("gunestv_prefs", Context.MODE_PRIVATE)
        .edit()
        .putString("channels_json", array.toString())
        .apply()
}

private fun loadChannels(context: Context): List<Channel> {
    val raw = context.getSharedPreferences("gunestv_prefs", Context.MODE_PRIVATE)
        .getString("channels_json", null) ?: return defaultChannels
    return try {
        val array = JSONArray(raw)
        if (array.length() == 0) return defaultChannels
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                add(
                    Channel(
                        id = obj.optString("id", i.toString()),
                        name = obj.optString("name", "Kanal"),
                        category = obj.optString("category", "Genel"),
                        streamUrl = obj.optString("streamUrl", ""),
                        isFavorite = obj.optBoolean("isFavorite", false)
                    )
                )
            }
        }.filter { it.streamUrl.isNotBlank() }.ifEmpty { defaultChannels }
    } catch (_: Exception) {
        defaultChannels
    }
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
