package com.example.tvxtream.ui

import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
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

private fun normalizeHostInput(raw: String): String {
    val trimmed = raw.trim()
    val lastHttpIndex = maxOf(trimmed.lastIndexOf("http://"), trimmed.lastIndexOf("https://"))
    val candidate = if (lastHttpIndex > 0) trimmed.substring(lastHttpIndex) else trimmed
    return if (candidate.startsWith("http://") || candidate.startsWith("https://")) {
        candidate.removeSuffix("/")
    } else {
        "http://${candidate.removeSuffix("/")}"
    }
}

@Composable
fun TvPlayerScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("xtream_prefs", Context.MODE_PRIVATE) }

    var host by remember { mutableStateOf(prefs.getString("host", "") ?: "") }
    var username by remember { mutableStateOf(prefs.getString("username", "") ?: "") }
    var password by remember { mutableStateOf(prefs.getString("password", "") ?: "") }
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

    val darkScheme = darkColorScheme(
        primary = Color(0xFF8AB4F8),
        onPrimary = Color(0xFF0B1320),
        background = Color(0xFF0E1117),
        onBackground = Color.White,
        surface = Color(0xFF161B22),
        onSurface = Color.White
    )

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedLabelColor = Color(0xFF8AB4F8),
        unfocusedLabelColor = Color(0xFFB8C2CC),
        focusedBorderColor = Color(0xFF8AB4F8),
        unfocusedBorderColor = Color(0xFF4B5563),
        cursorColor = Color.White
    )

    MaterialTheme(colorScheme = darkScheme) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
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
                        placeholder = { Text("http://sunucu:8080", color = Color(0xFF7D8590)) },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Kullanıcı") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Şifre") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            scope.launch {
                                runCatching {
                                    val cleanHost = normalizeHostInput(host)
                                    val cleanUser = username.trim()
                                    val cleanPass = password.trim()
                                    host = cleanHost
                                    prefs.edit()
                                        .putString("host", cleanHost)
                                        .putString("username", cleanUser)
                                        .putString("password", cleanPass)
                                        .apply()

                                    status = "Yükleniyor..."
                                    val api = XtreamApi.create(cleanHost)
                                    channels = api.getLiveStreams(cleanUser, cleanPass)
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

                    Text(status, color = Color(0xFFD0D7DE), style = MaterialTheme.typography.bodySmall)

                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(channels, key = { it.streamId }) { ch ->
                            val cleanHost = normalizeHostInput(host)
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
}
