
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
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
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

private val backgroundColor = Color(0xFF0B1015)
private val cardColor = Color(0xFF17212B)
private val accentColor = Color(0xFF55D6A2)

private val httpClient = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(45, TimeUnit.SECONDS)
    .callTimeout(60, TimeUnit.SECONDS)
    .build()

@Composable
fun IPTVScreen(player: ExoPlayer) {

    var selectedTab by remember {
        mutableStateOf("Xtream Codes")
    }

    var playlistUrl by remember {
        mutableStateOf("")
    }

    // Sunucu adresi uygulamaya sabit yazılmaz.
    var server by remember {
        mutableStateOf("")
    }

    var username by remember {
        mutableStateOf("")
    }

    var password by remember {
        mutableStateOf("")
    }

    var channels by remember {
        mutableStateOf<List<Channel>>(emptyList())
    }

    var selectedChannel by remember {
        mutableStateOf<Channel?>(null)
    }

    var message by remember {
        mutableStateOf("IPTV hesabınızla giriş yapın.")
    }

    var loading by remember {
        mutableStateOf(false)
    }

    var searchText by remember {
        mutableStateOf("")
    }

    val scope = rememberCoroutineScope()

    DisposableEffect(player) {
        onDispose {
            player.release()
        }
    }

    val filteredChannels = channels.filter {
        it.name.contains(searchText, ignoreCase = true) ||
        it.group.contains(searchText, ignoreCase = true)
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = accentColor,
            background = backgroundColor,
            surface = cardColor
        )
    ) {

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(backgroundColor)
                .padding(16.dp)
        ) {

            Text(
                text = "ST IPTV Player",
                color = Color.White,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "Your personal IPTV player",
                color = accentColor,
                fontSize = 12.sp
            )

            Spacer(Modifier.height(20.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {

                listOf("Xtream Codes", "M3U").forEach { tab ->

                    FilterChip(
                        selected = selectedTab == tab,
                        onClick = {
                            selectedTab = tab
                            message = "Bağlantı bilgilerinizi girin."
                        },
                        label = {
                            Text(tab)
                        }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            if (selectedTab == "Xtream Codes") {

                OutlinedTextField(
                    value = server,
                    onValueChange = { server = it },
                    label = {
                        Text("Sunucu adresi")
                    },
                    placeholder = {
                        Text("http://sunucu:8080")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = {
                        Text("Kullanıcı adı")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = {
                        Text("Şifre")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

            } else {

                OutlinedTextField(
                    value = playlistUrl,
                    onValueChange = { playlistUrl = it },
                    label = {
                        Text("M3U / M3U8 bağlantısı")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }

            Spacer(Modifier.height(12.dp))

            Button(
                enabled = !loading,
                onClick = {

                    loading = true
                    message = "Bağlantı kuruluyor..."

                    scope.launch {

                        val result = withContext(Dispatchers.IO) {

                            runCatching {

                                if (selectedTab == "M3U") {
                                    loadM3U(playlistUrl)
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

                        selectedChannel = null

                        message = result.fold(
                            { "${it.size} kanal başarıyla yüklendi." },
                            { "Bağlantı hatası: ${it.message}" }
                        )

                        loading = false
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {

                Text(
                    if (loading) "BAĞLANIYOR..."
                    else "BAĞLAN"
                )
            }

            Text(
                text = message,
                color = accentColor,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 10.dp)
            )

            selectedChannel?.let { channel ->

                Text(
                    text = "Şimdi oynatılıyor: ${channel.name}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )

                Spacer(Modifier.height(6.dp))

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

            if (channels.isNotEmpty()) {

                OutlinedTextField(
                    value = searchText,
                    onValueChange = {
                        searchText = it
                    },
                    label = {
                        Text("Kanal veya kategori ara")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }

            Text(
                text = "CANLI TV KANALLARI",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 10.dp)
            )

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {

                items(filteredChannels) { channel ->

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                cardColor,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable {

                                selectedChannel = channel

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
                                text = channel.name,
                                color = Color.White,
                                fontWeight = FontWeight.Medium
                            )

                            Text(
                                text = channel.group,
                                color = Color.LightGray,
                                fontSize = 11.sp
                            )
                        }

                        Text(
                            text = "▶",
                            color = accentColor
                        )
                    }
                }
            }
        }
    }
}

private fun fetch(url: String): String {

    require(
        url.startsWith("http://", true) ||
        url.startsWith("https://", true)
    ) {
        "HTTP veya HTTPS adresi girilmelidir."
    }

    val request = Request.Builder()
        .url(url)
        .header("User-Agent", "ST-IPTV-Player/1.0")
        .build()

    httpClient.newCall(request).execute().use { response ->

        if (!response.isSuccessful) {
            error("Sunucu HTTP hatası: ${response.code}")
        }

        return response.body?.string()
            ?: error("Sunucu boş yanıt verdi.")
    }
}

private fun loadM3U(url: String): List<Channel> {

    require(url.isNotBlank()) {
        "M3U bağlantısı girilmedi."
    }

    val content = fetch(url.trim())

    val result = mutableListOf<Channel>()

    var channelName = "Bilinmeyen kanal"
    var groupName = "Genel"

    content.lineSequence().forEach { raw ->

        val line = raw.trim()

        when {

            line.startsWith("#EXTINF", true) -> {

                channelName = line.substringAfterLast(",")
                    .trim()
                    .ifBlank {
                        "Bilinmeyen kanal"
                    }

                groupName = Regex(
                    """group-title="([^"]*)""""
                ).find(line)?.groupValues?.get(1)
                    ?: "Genel"
            }

            line.startsWith("http://", true) ||
            line.startsWith("https://", true) -> {

                result.add(
                    Channel(
                        name = channelName,
                        url = line,
                        group = groupName
                    )
                )
            }
        }
    }

    require(result.isNotEmpty()) {
        "M3U listesinde kanal bulunamadı."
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
        base.startsWith("http://", true) ||
        base.startsWith("https://", true)
    ) {
        "Geçerli HTTP veya HTTPS sunucu adresi girin."
    }

    require(username.isNotBlank() && password.isNotBlank()) {
        "Kullanıcı adı ve şifre gereklidir."
    }

    val user = URLEncoder.encode(username, "UTF-8")
    val pass = URLEncoder.encode(password, "UTF-8")

    val apiUrl =
        "$base/player_api.php?username=$user&password=$pass"

    val authResponse = JSONObject(fetch(apiUrl))

    val userInfo = authResponse.optJSONObject("user_info")

    val authValue = if (userInfo != null) {
        userInfo.optInt("auth", 0)
    } else {
        authResponse.optInt("auth", 0)
    }

    val status = userInfo?.optString("status", "")

    require(authValue == 1) {
        "Hesap doğrulanamadı. Sunucu API yanıtı veya hesap bilgileri hatalı."
    }

    require(
        status.isNullOrBlank() ||
        status.equals("Active", true)
    ) {
        "IPTV hesabı aktif değil."
    }

    val streamsResponse = fetch(
        "$apiUrl&action=get_live_streams"
    )

    val array = JSONArray(streamsResponse)

    val result = mutableListOf<Channel>()

    for (i in 0 until array.length()) {

        val item = array.getJSONObject(i)

        val id = item.optString("stream_id")

        if (id.isBlank()) continue

        val name = item.optString(
            "name",
            "Kanal $id"
        )

        val category = item.optString(
            "category_name",
            item.optString("category_id", "Canlı TV")
        )

        val extension = item.optString(
            "container_extension",
            "ts"
        ).ifBlank {
            "ts"
        }

        val streamUrl =
            "$base/live/$user/$pass/$id.$extension"

        result.add(
            Channel(
                name = name,
                url = streamUrl,
                group = category
            )
        )
    }

    require(result.isNotEmpty()) {
        "Hesap doğrulandı fakat canlı kanal bulunamadı."
    }

    return result
}
