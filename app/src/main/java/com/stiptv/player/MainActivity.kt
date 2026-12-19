
package com.stiptv.player

import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class Channel(
    val name: String,
    val url: String,
    val group: String = "Genel"
)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val player = ExoPlayer.Builder(this).build()

        setContent {
            IPTVScreen(player)
        }
    }
}

private val darkBackground = Color(0xFF0B1015)
private val darkCard = Color(0xFF17212B)
private val accent = Color(0xFF55D6A2)

private val httpClient = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(40, TimeUnit.SECONDS)
    .build()

@Composable
fun IPTVScreen(player: ExoPlayer) {

    var tab by remember { mutableStateOf("Xtream Codes") }

    var playlist by remember { mutableStateOf("") }
    var server by remember {
        mutableStateOf("http://hdl27z.dynuddns.com:8080")
    }

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    var channels by remember {
        mutableStateOf<List<Channel>>(emptyList())
    }

    var selected by remember {
        mutableStateOf<Channel?>(null)
    }

    var message by remember {
        mutableStateOf("IPTV hesabınızla giriş yapın.")
    }

    var loading by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    DisposableEffect(player) {
        onDispose {
            player.release()
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = accent,
            background = darkBackground,
            surface = darkCard
        )
    ) {

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(darkBackground)
                .padding(16.dp)
        ) {

            Text(
                "ST İPTV Player",
                color = Color.White,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                "Premium IPTV Experience",
                color = accent,
                fontSize = 12.sp
            )

            Spacer(Modifier.height(20.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("M3U", "Xtream Codes").forEach {
                    FilterChip(
                        selected = tab == it,
                        onClick = { tab = it },
                        label = { Text(it) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            if (tab == "M3U") {

                OutlinedTextField(
                    value = playlist,
                    onValueChange = { playlist = it },
                    label = { Text("M3U / M3U8 URL") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

            } else {

                OutlinedTextField(
                    value = server,
                    onValueChange = { server = it },
                    label = { Text("Sunucu URL") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Kullanıcı adı") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Şifre") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }

            Spacer(Modifier.height(12.dp))

            Button(
                onClick = {

                    loading = true
                    message = "Bağlantı kuruluyor..."

                    scope.launch {

                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                if (tab == "M3U") {
                                    loadM3U(playlist)
                                } else {
                                    loadXtream(
                                        server,
                                        username,
                                        password
                                    )
                                }
                            }
                        }

                        channels = result.getOrElse {
                            emptyList()
                        }

                        selected = null

                        message = result.fold(
                            { "${it.size} kanal yüklendi." },
                            { "Hata: ${it.message}" }
                        )

                        loading = false
                    }
                },
                enabled = !loading,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (loading) "YÜKLENİYOR..."
                    else "BAĞLAN"
                )
            }

            Text(
                message,
                color = accent,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 10.dp)
            )

            selected?.let { channel ->

                Text(
                    "Şimdi oynatılıyor: ${channel.name}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )

                AndroidView(
                    factory = { context ->
                        PlayerView(context).apply {
                            this.player = player
                            useController = true
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                )
            }

            Text(
                "CANLI TV KANALLARI",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 10.dp)
            )

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {

                items(channels) { channel ->

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                darkCard,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable {

                                selected = channel

                                player.setMediaItem(
                                    MediaItem.fromUri(
                                        Uri.parse(channel.url)
                                    )
                                )

                                player.prepare()
                                player.play()
                            }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {

                        Column(
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                channel.name,
                                color = Color.White,
                                fontWeight = FontWeight.Medium
                            )

                            Text(
                                channel.group,
                                color = Color.LightGray,
                                fontSize = 11.sp
                            )
                        }

                        Text(
                            "▶",
                            color = accent
                        )
                    }
                }
            }
        }
    }
}

private fun fetch(url: String): String {

    require(
        url.startsWith("https://", true) ||
        url.startsWith("http://", true)
    ) {
        "Geçerli HTTP veya HTTPS adresi gerekli."
    }

    val request = Request.Builder()
        .url(url)
        .header("User-Agent", "ST-IPTV-Player/1.0")
        .build()

    httpClient.newCall(request).execute().use {

        if (!it.isSuccessful) {
            error("Sunucu HTTP hatası: ${it.code}")
        }

        return it.body?.string()
            ?: error("Sunucudan boş yanıt geldi.")
    }
}

private fun loadM3U(url: String): List<Channel> {

    require(url.isNotBlank()) {
        "M3U adresi girilmedi."
    }

    val content = fetch(url.trim())
    val result = mutableListOf<Channel>()

    var name = "Bilinmeyen kanal"
    var group = "Genel"

    content.lineSequence().forEach { raw ->

        val line = raw.trim()

        when {

            line.startsWith("#EXTINF", true) -> {

                name = line.substringAfterLast(",")
                    .trim()
                    .ifBlank { "Bilinmeyen kanal" }

                group = Regex(
                    """group-title="([^"]*)""""
                ).find(line)?.groupValues?.get(1)
                    ?: "Genel"
            }

            line.startsWith("http://", true) ||
            line.startsWith("https://", true) -> {

                result.add(
                    Channel(name, line, group)
                )
            }
        }
    }

    return result
}

private fun loadXtream(
    server: String,
    username: String,
    password: String
): List<Channel> {

    val base = server.trim().trimEnd('/')

    require(
        base.startsWith("https://", true) ||
        base.startsWith("http://", true)
    ) {
        "HTTP veya HTTPS sunucu adresi gerekli."
    }

    require(username.isNotBlank() && password.isNotBlank()) {
        "Kullanıcı adı ve şifre gerekli."
    }

    val user = URLEncoder.encode(username, "UTF-8")
    val pass = URLEncoder.encode(password, "UTF-8")

    val api =
        "$base/player_api.php?username=$user&password=$pass"

    val auth = JSONObject(fetch(api))

    require(auth.optInt("auth") == 1) {
        "Xtream hesabı doğrulanamadı. Bilgileri kontrol edin."
    }

    val response = fetch(
        "$api&action=get_live_streams"
    )

    val array = JSONArray(response)
    val result = mutableListOf<Channel>()

    for (i in 0 until array.length()) {

        val item = array.getJSONObject(i)

        val id = item.optString("stream_id")

        val name = item.optString(
            "name",
            "Kanal $id"
        )

        val category = item.optString(
            "category_name",
            "Canlı TV"
        )

        if (id.isNotBlank()) {

            result.add(
                Channel(
                    name = name,
                    group = category,
                    url = "$base/live/$user/$pass/$id.ts"
                )
            )
        }
    }

    return result
}
