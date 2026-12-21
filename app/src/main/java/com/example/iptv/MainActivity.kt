package com.example.iptv

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.iptv.model.EpisodeItem
import com.example.iptv.model.MediaContentType
import com.example.iptv.model.PlayerQualityMode
import com.example.iptv.model.StreamItem
import com.example.iptv.network.LocalQrServer
import com.example.iptv.network.PlaylistLoader
import com.example.iptv.ui.generateQrBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class AppScreen {
    WELCOME,
    NEW_LIST,
    SETTINGS,
    PLAYER
}

private data class EpgSlot(
    val title: String,
    val timeRange: String,
    val durationText: String,
    val progress: Float,
    val isLiveNow: Boolean,
    val offsetMinutes: Int
)

private data class UiProfile(
    val isTv: Boolean,
    val isCompactPhone: Boolean,
    val gridColumns: Int,
    val useSplitPlayer: Boolean
)

@Composable
private fun rememberUiProfile(): UiProfile {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val isTv = remember(context) {
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }
    val w = config.screenWidthDp
    val h = config.screenHeightDp
    val isCompactPhone = !isTv && w < 600
    val gridColumns = when {
        isTv -> 4
        w < 520 -> 2
        w < 840 -> 3
        else -> 4
    }
    val useSplitPlayer = isTv || (w >= 640 && w > h)
    return remember(isTv, isCompactPhone, gridColumns, useSplitPlayer) {
        UiProfile(
            isTv = isTv,
            isCompactPhone = isCompactPhone,
            gridColumns = gridColumns,
            useSplitPlayer = useSplitPlayer
        )
    }
}

private const val DEFAULT_USER_AGENT = "IPTVPlayerTV/1.0 (Android TV; ExoPlayer)"

private fun formatHms(ms: Long): String {
    if (ms <= 0L) return "00:00:00"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return String.format(Locale.getDefault(), "%02d:%02d:%02d", h, m, s)
}

@Composable
private fun SystemBarsController(hideBars: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, hideBars) {
        val activity = view.context as? Activity
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (hideBars) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (window != null && hideBars) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}

private fun archiveDurationHours(duration: String): Int = when (duration) {
    "1 gün" -> 24
    "3 gün" -> 72
    "7 gün" -> 168
    else -> 48
}

private fun buildArchivePlayUrl(
    url: String,
    archiveType: String,
    archiveDuration: String,
    archiveOffsetMinutes: Int = 0
): String {
    if (url.isBlank() || url.startsWith("series://")) return url
    val hours = if (archiveOffsetMinutes != 0) {
        (kotlin.math.abs(archiveOffsetMinutes) / 60).coerceAtLeast(1)
    } else {
        archiveDurationHours(archiveDuration)
    }
    val effectiveType = if (archiveType == "Oto") {
        when {
            url.contains("timeshift", ignoreCase = true) -> "Xtream Codes"
            url.contains("archive", ignoreCase = true) -> "Flussonic"
            url.contains("utc=", ignoreCase = true) -> "Append"
            else -> "Default"
        }
    } else {
        archiveType
    }

    return when (effectiveType) {
        "Xtream Codes" -> {
            if (url.contains("timeshift", ignoreCase = true)) url
            else {
                val sep = if (url.contains("?")) "&" else "?"
                "${url}${sep}timeshift=${hours}"
            }
        }
        "Flussonic" -> {
            if (url.contains("/archive-", ignoreCase = true)) url
            else {
                val sep = if (url.contains("?")) "&" else "?"
                "${url}${sep}archive_duration=${hours * 3600}"
            }
        }
        "Append" -> {
            if (url.contains("utc=", ignoreCase = true)) url
            else {
                val sep = if (url.contains("?")) "&" else "?"
                val nowSec = System.currentTimeMillis() / 1000L
                val deltaSec = if (archiveOffsetMinutes != 0) archiveOffsetMinutes * 60L else -hours * 3600L
                "${url}${sep}utc=${nowSec + deltaSec}"
            }
        }
        else -> url
    }
}

private fun applyStreamOutputFormat(url: String, streamFormat: String): String {
    if (url.isBlank() || url.startsWith("series://")) return url
    return when (streamFormat) {
        "HLS (.m3u8)" -> {
            if (url.endsWith(".ts", ignoreCase = true)) url.dropLast(3) + ".m3u8" else url
        }
        else -> {
            if (url.endsWith(".m3u8", ignoreCase = true)) url.dropLast(5) + ".ts" else url
        }
    }
}

private fun buildSampleEpgForChannel(channelName: String, nowMs: Long): List<EpgSlot> {
    val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    val isNews = channelName.contains("haber", true) || channelName.contains("cnn", true)
    val isSport = channelName.contains("spor", true) || channelName.contains("lig", true) || channelName.contains("bein", true)

    val titles = when {
        isNews -> listOf(
            "Günlük" to 46,
            "Günün Ekonomisi" to 7,
            "Hava Durumu" to 7,
            "Günlük" to 52,
            "Günün Ekonomisi" to 4,
            "Hava Durumu" to 4,
            "Ana Haber" to 38,
            "Hava Kalitesi" to 7
        )
        isSport -> listOf(
            "Maç Önü" to 35,
            "Canlı Yayın" to 90,
            "Devre Arası Analiz" to 15,
            "Özetler" to 30,
            "Spor Gündemi" to 45,
            "Süper Lig Özel" to 60
        )
        else -> listOf(
            "Gündüz Kuşağı" to 45,
            "Özel Program" to 30,
            "Kısa Haber" to 10,
            "Akşam Kuşağı" to 55,
            "Ana Yayın" to 45,
            "Gece Özel" to 60
        )
    }

    var cursor = nowMs - 20 * 60_000L
    return titles.map { (title, mins) ->
        val start = cursor
        val end = start + mins * 60_000L
        cursor = end
        val isNow = nowMs in start..end
        val prefix = if (isNow) "Şimdi" else "Bugün"
        val progress = when {
            nowMs > end -> 1f
            nowMs < start -> 0f
            else -> ((nowMs - start).toFloat() / (end - start).coerceAtLeast(1L)).coerceIn(0f, 1f)
        }
        EpgSlot(
            title = title,
            timeRange = "$prefix / ${fmt.format(Date(start))} - ${fmt.format(Date(end))}",
            durationText = "$mins dakika",
            progress = progress,
            isLiveNow = isNow,
            offsetMinutes = ((start - nowMs) / 60_000L).toInt()
        )
    }
}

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

@Composable
private fun TvWelcomeLogo(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(width = 160.dp, height = 112.dp)) {
        val frameW = size.width * 0.86f
        val frameH = size.height * 0.72f
        val frameX = (size.width - frameW) / 2f
        val frameY = 4f

        drawRoundRect(
            color = Color(0xFFCBD5E1),
            topLeft = Offset(frameX, frameY),
            size = Size(frameW, frameH),
            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
            style = Stroke(width = 5.dp.toPx())
        )

        val standW = frameW * 0.44f
        drawLine(
            color = Color(0xFFCBD5E1),
            start = Offset((size.width - standW) / 2f, frameY + frameH + 10.dp.toPx()),
            end = Offset((size.width + standW) / 2f, frameY + frameH + 10.dp.toPx()),
            strokeWidth = 5.dp.toPx()
        )

        val cx = frameX + frameW / 2f
        val cy = frameY + frameH / 2f
        val r = frameH * 0.34f
        drawCircle(color = Color(0xFFE2E8F0), radius = r, center = Offset(cx, cy))

        val tri = Path().apply {
            moveTo(cx - r * 0.25f, cy - r * 0.45f)
            lineTo(cx + r * 0.58f, cy)
            lineTo(cx - r * 0.25f, cy + r * 0.45f)
            close()
        }
        drawPath(tri, color = Color(0xFF090D16))
    }
}

@Composable
private fun PosterImage(
    url: String,
    httpClient: OkHttpClient,
    modifier: Modifier = Modifier
) {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(url) {
        if (url.isBlank()) {
            bitmap = null
            return@LaunchedEffect
        }
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                httpClient.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }.getOrNull()
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF0F172A)),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = "Poster",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text("TV", color = Color(0xFF93C5FD), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun M3uSettingRow(
    title: String,
    valueText: String,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .tvFocusHighlight(
                isFocused = focused,
                idleBg = Color(0xFF1A3A7A),
                cornerRadius = 0
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(valueText, color = Color(0xFFE2E8F0), fontSize = 14.sp)
            Text("›", color = Color(0xFFCBD5E1), fontSize = 20.sp)
        }
    }
}

@Composable
private fun M3uSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .tvFocusHighlight(
                isFocused = focused,
                idleBg = Color(0xFF1A3A7A),
                cornerRadius = 0
            )
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFFFDE047),
                checkedTrackColor = Color(0xFF475569),
                uncheckedThumbColor = Color(0xFFCBD5E1),
                uncheckedTrackColor = Color(0xFF1E293B)
            )
        )
    }
}

class MainActivity : ComponentActivity() {
    private var qrServer: LocalQrServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val prefs = getSharedPreferences("iptv_prefs", Context.MODE_PRIVATE)

        setContent {
            val scope = rememberCoroutineScope()
            val loader = remember { PlaylistLoader() }
            val uiProfile = rememberUiProfile()
            val isCompactPhone = uiProfile.isCompactPhone
            val gridColumns = uiProfile.gridColumns
            val useSplitPlayer = uiProfile.useSplitPlayer

            val bgDark = Color(0xFF090D16)
            val cardDark = Color(0xFF131A2D)
            val borderDark = Color(0xFF26324E)
            val accentBlue = Color(0xFF3B82F6)
            val focusCyan = Color(0xFF7DD3FC)
            val textMuted = Color(0xFF94A3B8)
            val televizoBlue = Color(0xFF4C68AE)
            val televizoBlueDark = Color(0xFF2E437D)
            val seriesBg = Color(0xFF1B1C20)
            val seriesSurface = Color(0xFF25272C)
            val seriesYellow = Color(0xFFFACC15)

            val darkColors = darkColorScheme(
                primary = accentBlue,
                background = bgDark,
                surface = cardDark,
                onPrimary = Color.White,
                onBackground = Color(0xFFF1F5F9),
                onSurface = Color(0xFFF1F5F9)
            )

            var currentScreen by remember { mutableStateOf(AppScreen.WELCOME) }
            var showCreateListDialog by remember { mutableStateOf(false) }
            var showArchiveTypeDialog by remember { mutableStateOf(false) }
            var isFullscreen by remember { mutableStateOf(false) }
            var loginTab by remember { mutableStateOf(0) }
            var navSection by remember { mutableStateOf("Kanallar") }
            var showSearchBar by remember { mutableStateOf(false) }
            var showCategoryGrid by remember { mutableStateOf(true) }
            var showChannelDetailEpg by remember { mutableStateOf(false) }
            var showSeriesScreen by remember { mutableStateOf(false) }
            var showSeriesEpisodesDrawer by remember { mutableStateOf(true) }
            var showSeriesInfoDialog by remember { mutableStateOf(false) }
            var subtitlesEnabled by remember { mutableStateOf(true) }
            var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
            var epgTab by remember { mutableStateOf(0) }
            var isPlaying by remember { mutableStateOf(true) }
            var isMuted by remember { mutableStateOf(false) }
            var archiveNote by remember { mutableStateOf("") }

            SystemBarsController(hideBars = isFullscreen)

            var clockText by remember {
                mutableStateOf(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()))
            }
            LaunchedEffect(Unit) {
                while (true) {
                    clockText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                    delay(15_000L)
                }
            }

            var mode by remember {
                mutableStateOf(
                    if (prefs.getString("mode", "LITE") == "QUALITY") PlayerQualityMode.QUALITY
                    else PlayerQualityMode.LITE
                )
            }

            var playlistName by remember { mutableStateOf(prefs.getString("m3u_name", "").orEmpty()) }
            var m3uInput by remember { mutableStateOf(prefs.getString("m3u_last", "").orEmpty()) }
            var useDefaultUserAgent by remember { mutableStateOf(prefs.getBoolean("default_ua", true)) }
            var openListAfterSave by remember { mutableStateOf(prefs.getBoolean("open_after_save", true)) }
            var updateInterval by remember { mutableStateOf(prefs.getString("update_interval", "Her gün").orEmpty()) }
            var archiveType by remember { mutableStateOf(prefs.getString("archive_type", "Oto").orEmpty()) }
            var archiveDuration by remember { mutableStateOf(prefs.getString("archive_duration", "Oto").orEmpty()) }
            var loadEpgFromPlaylist by remember { mutableStateOf(prefs.getBoolean("load_epg", true)) }
            var useAllEpgs by remember { mutableStateOf(prefs.getBoolean("use_all_epgs", true)) }

            var xtreamListName by remember { mutableStateOf(prefs.getString("xtream_name", "").orEmpty()) }
            var host by remember { mutableStateOf(prefs.getString("host", "http://192.168.1.109:8080").orEmpty()) }
            var user by remember { mutableStateOf(prefs.getString("user", "").orEmpty()) }
            var pass by remember { mutableStateOf(prefs.getString("pass", "").orEmpty()) }
            var enableChannels by remember { mutableStateOf(prefs.getBoolean("xtream_channels", true)) }
            var enableMovies by remember { mutableStateOf(prefs.getBoolean("xtream_movies", true)) }
            var enableSeries by remember { mutableStateOf(prefs.getBoolean("xtream_series", true)) }
            var streamFormat by remember { mutableStateOf(prefs.getString("xtream_format", "MPEG-TS (.ts)").orEmpty()) }

            val updateIntervals = listOf("Asla", "Her saat", "Her gün", "Her hafta")
            val archiveTypes = listOf("Oto", "Xtream Codes", "Flussonic", "Append", "Default")
            val archiveDurations = listOf("Oto", "1 gün", "3 gün", "7 gün")
            val streamFormats = listOf("MPEG-TS (.ts)", "HLS (.m3u8)")

            val httpClient = remember(useDefaultUserAgent) {
                OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        val ua = if (useDefaultUserAgent) DEFAULT_USER_AGENT else "VLC/3.0.20 LibVLC/3.0.20"
                        val req = chain.request().newBuilder()
                            .header("User-Agent", ua)
                            .build()
                        chain.proceed(req)
                    }
                    .build()
            }

            var itemsAll by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
            var episodes by remember { mutableStateOf<List<EpisodeItem>>(emptyList()) }
            var activeEpisodeTitle by remember { mutableStateOf("") }
            var activeEpisodeSeason by remember { mutableStateOf("Sezon 1") }
            var selectedSeriesName by remember { mutableStateOf("") }

            var recentUrls by remember {
                mutableStateOf(
                    prefs.getString("recent_urls", "").orEmpty()
                        .split("\n").filter { it.isNotBlank() }
                )
            }
            var favoriteUrls by remember {
                mutableStateOf(
                    prefs.getStringSet("favorite_urls", emptySet()).orEmpty().toSet()
                )
            }
            var selectedCategory by remember { mutableStateOf("Tümü") }
            var activeItem by remember { mutableStateOf<StreamItem?>(null) }
            var activePlayUrl by remember { mutableStateOf("") }
            var playerBadge by remember { mutableStateOf("CANLI") }
            var retryTrigger by remember { mutableIntStateOf(0) }
            var searchQuery by remember { mutableStateOf("") }
            var status by remember { mutableStateOf("Hazır") }
            var isLoading by remember { mutableStateOf(false) }

            val hasSavedProfile = user.isNotBlank() || m3uInput.isNotBlank()

            fun persistCommonAndM3uSettings() {
                prefs.edit()
                    .putString("m3u_name", playlistName.trim())
                    .putString("m3u_last", m3uInput.trim())
                    .putBoolean("default_ua", useDefaultUserAgent)
                    .putBoolean("open_after_save", openListAfterSave)
                    .putString("update_interval", updateInterval)
                    .putString("archive_type", archiveType)
                    .putString("archive_duration", archiveDuration)
                    .putBoolean("load_epg", loadEpgFromPlaylist)
                    .putBoolean("use_all_epgs", useAllEpgs)
                    .apply()
            }

            fun persistXtreamSettings() {
                prefs.edit()
                    .putString("xtream_name", xtreamListName.trim())
                    .putString("host", host.trim())
                    .putString("user", user.trim())
                    .putString("pass", pass.trim())
                    .putBoolean("default_ua", useDefaultUserAgent)
                    .putBoolean("open_after_save", openListAfterSave)
                    .putString("update_interval", updateInterval)
                    .putBoolean("xtream_channels", enableChannels)
                    .putBoolean("xtream_movies", enableMovies)
                    .putBoolean("xtream_series", enableSeries)
                    .putString("xtream_format", streamFormat)
                    .putString("archive_duration", archiveDuration)
                    .putBoolean("load_epg", loadEpgFromPlaylist)
                    .putBoolean("use_all_epgs", useAllEpgs)
                    .apply()
            }

            val m3uFilePicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.GetContent()
            ) { uri ->
                if (uri != null) {
                    scope.launch {
                        val content = withContext(Dispatchers.IO) {
                            runCatching {
                                contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                            }.getOrDefault("")
                        }
                        if (content.isNotBlank()) {
                            m3uInput = content
                            if (playlistName.isBlank()) {
                                playlistName = uri.lastPathSegment?.substringAfterLast('/') ?: "Yerel M3U"
                            }
                            persistCommonAndM3uSettings()
                            status = "M3U dosyası seçildi"
                        } else {
                            status = "Dosya okunamadı"
                        }
                    }
                }
            }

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

            val loadControl = remember(mode) {
                val minBuf = if (mode == PlayerQualityMode.LITE) 5000 else 2500
                val maxBuf = if (mode == PlayerQualityMode.LITE) 18000 else 30000
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(minBuf, maxBuf, 1500, 3000)
                    .build()
            }

            val exoPlayer = remember(trackSelector, loadControl, useDefaultUserAgent) {
                val ua = if (useDefaultUserAgent) DEFAULT_USER_AGENT else "VLC/3.0.20 LibVLC/3.0.20"
                val dataSourceFactory = DefaultHttpDataSource.Factory()
                    .setUserAgent(ua)
                    .setAllowCrossProtocolRedirects(true)
                ExoPlayer.Builder(this)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
                    .setTrackSelector(trackSelector)
                    .setLoadControl(loadControl)
                    .build()
            }

            fun stopPlayback() {
                exoPlayer.playWhenReady = false
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
                isPlaying = false
                playerBadge = "DURDURULDU"
            }

            BackHandler(
                enabled = isFullscreen || showSeriesScreen || showChannelDetailEpg ||
                    showArchiveTypeDialog || showCreateListDialog ||
                    (currentScreen == AppScreen.PLAYER && !showCategoryGrid) || currentScreen != AppScreen.WELCOME
            ) {
                when {
                    isFullscreen -> isFullscreen = false
                    showSeriesScreen -> {
                        stopPlayback()
                        showSeriesScreen = false
                    }
                    showChannelDetailEpg -> {
                        stopPlayback()
                        showChannelDetailEpg = false
                    }
                    showArchiveTypeDialog -> showArchiveTypeDialog = false
                    showCreateListDialog -> showCreateListDialog = false
                    currentScreen == AppScreen.PLAYER && !showCategoryGrid -> {
                        stopPlayback()
                        showCategoryGrid = true
                    }
                    currentScreen == AppScreen.PLAYER -> {
                        stopPlayback()
                        currentScreen = AppScreen.WELCOME
                    }
                    else -> currentScreen = AppScreen.WELCOME
                }
            }

            DisposableEffect(exoPlayer) {
                val listener = object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        playerBadge = when (playbackState) {
                            Player.STATE_BUFFERING -> "YÜKLENİYOR"
                            Player.STATE_READY -> "CANLI"
                            Player.STATE_ENDED -> "BİTTİ"
                            else -> "HAZIR"
                        }
                        isPlaying = exoPlayer.playWhenReady && playbackState != Player.STATE_ENDED
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        playerBadge = "YENİLENİYOR"
                        status = "Akış koptu, tekrar deneniyor..."
                        retryTrigger++
                    }
                }
                exoPlayer.addListener(listener)
                onDispose {
                    exoPlayer.removeListener(listener)
                    exoPlayer.release()
                }
            }

            LaunchedEffect(retryTrigger) {
                if (retryTrigger == 0 || activePlayUrl.isBlank() || activePlayUrl.startsWith("series://")) return@LaunchedEffect
                delay(1800)
                exoPlayer.setMediaItem(MediaItem.fromUri(activePlayUrl))
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }

            fun saveFavorites(set: Set<String>) {
                favoriteUrls = set
                prefs.edit().putStringSet("favorite_urls", set).apply()
            }

            fun playUrl(
                url: String,
                title: String,
                poster: String = "",
                group: String = "",
                offsetMinutes: Int = 0,
                openEpgScreen: Boolean = true
            ) {
                val formattedUrl = applyStreamOutputFormat(url, streamFormat)
                val resolvedUrl = buildArchivePlayUrl(formattedUrl, archiveType, archiveDuration, offsetMinutes)
                archiveNote = if (offsetMinutes != 0) "Arşiv modunda oynatılıyor" else ""
                activePlayUrl = resolvedUrl
                activeItem = StreamItem(
                    id = title,
                    name = title,
                    group = group,
                    url = url,
                    poster = poster
                )
                if (openEpgScreen) {
                    showChannelDetailEpg = true
                    epgTab = 0
                }
                playerBadge = if (offsetMinutes != 0) "ARŞİV" else "YÜKLENİYOR"
                isPlaying = true
                val updatedRecent = (listOf(url) + recentUrls.filterNot { it == url }).take(40)
                recentUrls = updatedRecent
                prefs.edit().putString("recent_urls", updatedRecent.joinToString("\n")).apply()
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
                exoPlayer.setMediaItem(MediaItem.fromUri(resolvedUrl))
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }

            fun handleItemSelect(item: StreamItem) {
                activeItem = item
                if (item.mediaType == MediaContentType.SERIES && item.url.startsWith("series://")) {
                    selectedSeriesName = item.name
                    activeEpisodeTitle = "Bölüm 1 (${item.name})"
                    activeEpisodeSeason = "Sezon 1"
                    showSeriesEpisodesDrawer = true
                    showChannelDetailEpg = false
                    showSeriesScreen = true
                    status = "Bölümler yükleniyor..."
                    scope.launch {
                        val eps = loader.loadSeriesEpisodes(host, user, pass, item.id)
                        episodes = eps
                        status = "${item.name}: ${eps.size} bölüm"
                        val firstEp = eps.firstOrNull()
                        if (firstEp != null && firstEp.url.isNotBlank()) {
                            activeEpisodeTitle = firstEp.title
                            activeEpisodeSeason = "Sezon ${firstEp.season.coerceAtLeast(1)}"
                            playUrl(
                                url = firstEp.url,
                                title = firstEp.title,
                                poster = item.poster,
                                group = item.name,
                                openEpgScreen = false
                            )
                        }
                    }
                } else {
                    playUrl(
                        url = item.url,
                        title = item.name,
                        poster = item.poster,
                        group = item.group,
                        openEpgScreen = true
                    )
                }
            }

            fun activateLoadedList(list: List<StreamItem>, label: String, forceOpenPlayer: Boolean) {
                itemsAll = list
                navSection = when {
                    list.any { it.mediaType == MediaContentType.LIVE } -> "Kanallar"
                    list.any { it.mediaType == MediaContentType.MOVIE } -> "Filmler"
                    list.any { it.mediaType == MediaContentType.SERIES } -> "Diziler"
                    else -> "Kanallar"
                }
                selectedCategory = "Tümü"
                showCategoryGrid = true
                showChannelDetailEpg = false
                showSeriesScreen = false
                val liveCount = list.count { it.mediaType == MediaContentType.LIVE }
                val vodCount = list.count { it.mediaType == MediaContentType.MOVIE }
                val serCount = list.count { it.mediaType == MediaContentType.SERIES }
                status = "$label • Canlı:$liveCount Film:$vodCount Dizi:$serCount"
                if (forceOpenPlayer && list.isNotEmpty()) currentScreen = AppScreen.PLAYER
            }

            fun applyPayload(payload: String, forceOpenPlayer: Boolean = openListAfterSave) {
                val trimmed = payload.trim()
                if (trimmed.isEmpty()) return
                isLoading = true

                if (trimmed.startsWith("xtream|", ignoreCase = true)) {
                    val parts = trimmed.split("|")
                    if (parts.size >= 4) {
                        host = parts[1].trim()
                        user = parts[2].trim()
                        pass = parts[3].trim()
                        persistXtreamSettings()
                        scope.launch {
                            runCatching {
                                val rawList = loader.loadXtreamAll(host, user, pass)
                                val list = rawList.filter { item ->
                                    when (item.mediaType) {
                                        MediaContentType.LIVE -> enableChannels
                                        MediaContentType.MOVIE -> enableMovies
                                        MediaContentType.SERIES -> enableSeries
                                    }
                                }
                                val label = xtreamListName.ifBlank { "Xtream" }
                                activateLoadedList(list, label, forceOpenPlayer)
                            }.onFailure { status = "Xtream hatası: ${it.message}" }
                            isLoading = false
                        }
                    } else {
                        status = "Geçersiz Xtream bilgisi"
                        isLoading = false
                    }
                } else if (
                    trimmed.startsWith("http://", true) ||
                    trimmed.startsWith("https://", true) ||
                    trimmed.startsWith("ftp://", true)
                ) {
                    m3uInput = trimmed
                    persistCommonAndM3uSettings()
                    scope.launch {
                        runCatching {
                            val content = withContext(Dispatchers.IO) {
                                httpClient.newCall(Request.Builder().url(trimmed).build())
                                    .execute().use { it.body?.string().orEmpty() }
                            }
                            val list = loader.parseM3u8Content(content)
                            val label = playlistName.ifBlank { "M3U8" }
                            activateLoadedList(list, label, forceOpenPlayer)
                        }.onFailure { status = "M3U8 URL hatası: ${it.message}" }
                        isLoading = false
                    }
                } else {
                    m3uInput = trimmed
                    persistCommonAndM3uSettings()
                    val list = loader.parseM3u8Content(trimmed)
                    val label = playlistName.ifBlank { "M3U8" }
                    activateLoadedList(list, label, forceOpenPlayer)
                    isLoading = false
                }
            }

            DisposableEffect(Unit) {
                val server = LocalQrServer(8080, "192.168.1.109") { incoming ->
                    runOnUiThread { applyPayload(incoming, forceOpenPlayer = true) }
                }.also { it.start() }
                qrServer = server
                onDispose { server.stop() }
            }

            val qrUrl = remember { qrServer?.getQrUrl() ?: "http://192.168.1.109:8080" }

            val sectionItems = remember(itemsAll, navSection) {
                val targetType = when (navSection) {
                    "Diziler" -> MediaContentType.SERIES
                    "Filmler" -> MediaContentType.MOVIE
                    else -> MediaContentType.LIVE
                }
                itemsAll.filter { it.mediaType == targetType }
            }

            val gridCards = remember(sectionItems, favoriteUrls, recentUrls, navSection) {
                val allLabel = when (navSection) {
                    "Filmler" -> "Tüm filmler"
                    "Diziler" -> "Tüm diziler"
                    else -> "Tüm kanallar"
                }
                val favCount = sectionItems.count { favoriteUrls.contains(it.url) }
                val recentCount = sectionItems.count { recentUrls.contains(it.url) }

                val specialCards = listOf(
                    Triple(allLabel, "Tümü", sectionItems.size),
                    Triple("Son izlenen", "Son İzlenenler", recentCount),
                    Triple("Favoriler", "Favoriler", favCount)
                )

                val groupCards = sectionItems
                    .groupBy { it.group.trim().ifBlank { "Genel" } }
                    .toSortedMap(String.CASE_INSENSITIVE_ORDER)
                    .map { (group, list) -> Triple(group, group, list.size) }

                specialCards + groupCards
            }

            val visibleItems = remember(sectionItems, selectedCategory, searchQuery, favoriteUrls, recentUrls) {
                sectionItems.filter { item ->
                    val catMatch = when (selectedCategory) {
                        "Favoriler" -> favoriteUrls.contains(item.url)
                        "Son İzlenenler" -> recentUrls.contains(item.url)
                        "Tümü" -> true
                        else -> item.group.trim().ifBlank { "Genel" } == selectedCategory
                    }
                    val searchMatch = searchQuery.isBlank() || item.name.contains(searchQuery, ignoreCase = true)
                    catMatch && searchMatch
                }
            }

            val epgSlots = remember(activeItem?.name, clockText) {
                buildSampleEpgForChannel(activeItem?.name.orEmpty(), System.currentTimeMillis())
            }
            val currentSlot = epgSlots.firstOrNull { it.isLiveNow } ?: epgSlots.firstOrNull()
            val nextSlot = epgSlots.firstOrNull { it.offsetMinutes > 0 } ?: epgSlots.getOrNull(1)

            val safeInsetsModifier = if (isFullscreen || showChannelDetailEpg || showSeriesScreen) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            }

            MaterialTheme(colorScheme = darkColors) {
                when {
                    isFullscreen -> {
                        var showOverlay by remember { mutableStateOf(true) }
                        var showBottomChannels by remember { mutableStateOf(true) }
                        var overlayTick by remember { mutableIntStateOf(0) }
                        val quickChannels = remember(visibleItems, sectionItems) {
                            if (visibleItems.isNotEmpty()) visibleItems else sectionItems
                        }
                        val listState = rememberLazyListState()

                        LaunchedEffect(showOverlay, overlayTick) {
                            if (showOverlay) {
                                delay(6000)
                                showOverlay = false
                            }
                        }

                        LaunchedEffect(activeItem?.url, showBottomChannels) {
                            val idx = quickChannels.indexOfFirst { it.url == activeItem?.url }
                            if (idx >= 0 && showBottomChannels) {
                                runCatching { listState.animateScrollToItem(idx) }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black)
                                .focusable()
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyUp) {
                                        when (ev.key) {
                                            Key.Back, Key.Escape -> {
                                                isFullscreen = false
                                                true
                                            }
                                            Key.DirectionUp, Key.DirectionDown, Key.DirectionCenter, Key.Enter -> {
                                                showOverlay = true
                                                showBottomChannels = true
                                                overlayTick++
                                                false
                                            }
                                            else -> false
                                        }
                                    } else {
                                        false
                                    }
                                }
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        player = exoPlayer
                                        useController = true
                                        this.resizeMode = resizeMode
                                    }
                                },
                                update = {
                                    it.player = exoPlayer
                                    it.resizeMode = resizeMode
                                },
                                modifier = Modifier.fillMaxSize()
                            )

                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .fillMaxWidth()
                                    .fillMaxHeight(0.45f)
                                    .clickable {
                                        showOverlay = !showOverlay
                                        if (showOverlay) overlayTick++
                                    }
                            )

                            if (showOverlay) {
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .fillMaxWidth()
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)
                                            )
                                        )
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xFFDC2626))
                                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                        ) {
                                            Text(playerBadge, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                        Text(
                                            text = activeItem?.name ?: "Canlı Yayın",
                                            color = Color.White,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        var listBtnFocused by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .onFocusChanged { listBtnFocused = it.isFocused }
                                                .focusable()
                                                .tvFocusHighlight(
                                                    isFocused = listBtnFocused,
                                                    isActive = showBottomChannels,
                                                    idleBg = cardDark.copy(alpha = 0.9f)
                                                )
                                                .clickable {
                                                    showBottomChannels = !showBottomChannels
                                                    overlayTick++
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Text("Kanallar", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, softWrap = false)
                                        }

                                        var exitFocused by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .onFocusChanged { exitFocused = it.isFocused }
                                                .focusable()
                                                .tvFocusHighlight(isFocused = exitFocused, idleBg = cardDark.copy(alpha = 0.9f))
                                                .clickable { isFullscreen = false }
                                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Text("Küçült (Geri)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, softWrap = false)
                                        }
                                    }
                                }

                                if (showBottomChannels && quickChannels.isNotEmpty()) {
                                    Column(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .padding(bottom = 64.dp)
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(Color.Black.copy(alpha = 0.35f), Color.Black.copy(alpha = 0.94f))
                                                )
                                            )
                                            .padding(top = 8.dp, bottom = 6.dp)
                                    ) {
                                        Text(
                                            text = "$selectedCategory • ${quickChannels.size} kanal (tıkla değiştir)",
                                            color = focusCyan,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                                        )
                                        LazyRow(
                                            state = listState,
                                            contentPadding = PaddingValues(horizontal = 12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            itemsIndexed(quickChannels, key = { idx, ch -> "${idx}_${ch.url}" }) { index, ch ->
                                                var chFocused by remember { mutableStateOf(false) }
                                                val isCurrent = ch.url == activeItem?.url && ch.name == activeItem?.name
                                                Row(
                                                    modifier = Modifier
                                                        .widthIn(min = 145.dp, max = 230.dp)
                                                        .onFocusChanged { chFocused = it.isFocused }
                                                        .focusable()
                                                        .tvFocusHighlight(
                                                            isFocused = chFocused,
                                                            isActive = isCurrent,
                                                            idleBg = Color(0xFF172554).copy(alpha = 0.96f),
                                                            idleBorder = Color.White.copy(alpha = 0.25f),
                                                            cornerRadius = 8
                                                        )
                                                        .clickable {
                                                            overlayTick++
                                                            playUrl(
                                                                url = ch.url,
                                                                title = ch.name,
                                                                poster = ch.poster,
                                                                group = ch.group,
                                                                openEpgScreen = false
                                                            )
                                                        }
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text(
                                                        text = "${index + 1}",
                                                        color = if (isCurrent || chFocused) Color.White else focusCyan,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.ExtraBold
                                                    )
                                                    Text(
                                                        text = ch.name,
                                                        color = Color.White,
                                                        fontSize = 12.sp,
                                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    showSeriesScreen -> {
                        var posMs by remember { mutableLongStateOf(0L) }
                        var durMs by remember { mutableLongStateOf(0L) }

                        LaunchedEffect(exoPlayer) {
                            while (true) {
                                posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                                durMs = exoPlayer.duration.coerceAtLeast(0L)
                                delay(500L)
                            }
                        }

                        val seriesUrl = activeItem?.url.orEmpty()
                        val isFav = seriesUrl.isNotBlank() && favoriteUrls.contains(seriesUrl)
                        val progress = if (durMs > 0L) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f
                        val remainingMs = (durMs - posMs).coerceAtLeast(0L)

                        val episodeRows = remember(episodes, selectedSeriesName) {
                            if (episodes.isNotEmpty()) {
                                episodes.map { ep ->
                                    Triple(
                                        ep.title,
                                        "Sezon ${ep.season.coerceAtLeast(1)}",
                                        ep.url
                                    )
                                }
                            } else {
                                (1..5).map { idx ->
                                    Triple(
                                        "Bölüm $idx (${selectedSeriesName.ifBlank { "Dizi" }})",
                                        "Sezon 1",
                                        ""
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = safeInsetsModifier
                                .background(seriesBg)
                        ) {
                            // Üst bar: saat + geri + dizi adı + cast/liste ikonları
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF141519))
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(clockText, color = Color(0xFFE2E8F0), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = "←",
                                        color = Color.White,
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clickable {
                                                stopPlayback()
                                                showSeriesScreen = false
                                            }
                                            .padding(end = 4.dp)
                                    )
                                    Text(
                                        text = selectedSeriesName.ifBlank { "Dizi" },
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "⛶",
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        modifier = Modifier.clickable { isFullscreen = true }
                                    )
                                    Text(
                                        text = "☰",
                                        color = if (showSeriesEpisodesDrawer) seriesYellow else Color.White,
                                        fontSize = 20.sp,
                                        modifier = Modifier.clickable {
                                            showSeriesEpisodesDrawer = !showSeriesEpisodesDrawer
                                        }
                                    )
                                }
                            }

                            // 16:9 oynatıcı alanı
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .background(Color.Black)
                                    .clickable { isFullscreen = true }
                            ) {
                                AndroidView(
                                    factory = { ctx ->
                                        PlayerView(ctx).apply {
                                            player = exoPlayer
                                            useController = false
                                            this.resizeMode = resizeMode
                                        }
                                    },
                                    update = {
                                        it.player = exoPlayer
                                        it.resizeMode = resizeMode
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            // Bölüm başlığı, süre, sarı ilerleme çubuğu ve ikon şeridi
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(seriesSurface)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = activeEpisodeTitle.ifBlank { selectedSeriesName },
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    Text(
                                        text = formatHms(remainingMs),
                                        color = Color(0xFFCBD5E1),
                                        fontSize = 13.sp,
                                        softWrap = false
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(formatHms(posMs), color = seriesYellow, fontSize = 12.sp, softWrap = false)
                                    Slider(
                                        value = progress,
                                        onValueChange = { frac ->
                                            if (durMs > 0L) {
                                                val target = (durMs * frac).toLong()
                                                exoPlayer.seekTo(target)
                                                posMs = target
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        colors = SliderDefaults.colors(
                                            thumbColor = seriesYellow,
                                            activeTrackColor = seriesYellow,
                                            inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                        )
                                    )
                                    Text(formatHms(durMs), color = seriesYellow, fontSize = 12.sp, softWrap = false)
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isPlaying) "⏸" else "▶",
                                        color = Color.White,
                                        fontSize = 20.sp,
                                        modifier = Modifier.clickable {
                                            if (exoPlayer.isPlaying) {
                                                exoPlayer.pause()
                                                isPlaying = false
                                            } else {
                                                exoPlayer.playWhenReady = true
                                                exoPlayer.play()
                                                isPlaying = true
                                            }
                                        }
                                    )

                                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text("ⓘ", color = Color.White, fontSize = 18.sp, modifier = Modifier.clickable { showSeriesInfoDialog = true })
                                        Text(
                                            text = if (isFav) "♥" else "♡",
                                            color = if (isFav) Color(0xFFF87171) else Color.White,
                                            fontSize = 18.sp,
                                            modifier = Modifier.clickable {
                                                if (seriesUrl.isNotBlank()) {
                                                    val next = if (isFav) favoriteUrls - seriesUrl else favoriteUrls + seriesUrl
                                                    saveFavorites(next)
                                                }
                                            }
                                        )
                                        Text(
                                            text = "▭",
                                            color = if (subtitlesEnabled) seriesYellow else Color.White,
                                            fontSize = 18.sp,
                                            modifier = Modifier.clickable {
                                                subtitlesEnabled = !subtitlesEnabled
                                                trackSelector.setParameters(
                                                    trackSelector.buildUponParameters()
                                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesEnabled)
                                                )
                                            }
                                        )
                                        Text(
                                            text = "♪",
                                            color = if (!isMuted) Color.White else Color(0xFF94A3B8),
                                            fontSize = 18.sp,
                                            modifier = Modifier.clickable {
                                                isMuted = !isMuted
                                                exoPlayer.volume = if (isMuted) 0f else 1f
                                            }
                                        )
                                        Text(
                                            text = "✂",
                                            color = Color.White,
                                            fontSize = 18.sp,
                                            modifier = Modifier.clickable {
                                                resizeMode = if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FIT) {
                                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                                } else {
                                                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                                                }
                                            }
                                        )
                                        Text(
                                            text = "⛶",
                                            color = Color.White,
                                            fontSize = 18.sp,
                                            modifier = Modifier.clickable { isFullscreen = true }
                                        )
                                    }
                                }
                            }

                            // Alt bölüm listesi
                            if (showSeriesEpisodesDrawer) {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(seriesBg)
                                ) {
                                    itemsIndexed(episodeRows) { idx, (epTitle, seasonText, epUrl) ->
                                        val isCurrent = epTitle == activeEpisodeTitle || (activeEpisodeTitle.isBlank() && idx == 0)
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(if (isCurrent) Color(0xFF23252B) else seriesBg)
                                                .clickable {
                                                    activeEpisodeTitle = epTitle
                                                    activeEpisodeSeason = seasonText
                                                    if (epUrl.isNotBlank()) {
                                                        playUrl(
                                                            url = epUrl,
                                                            title = epTitle,
                                                            poster = activeItem?.poster.orEmpty(),
                                                            group = selectedSeriesName,
                                                            openEpgScreen = false
                                                        )
                                                    }
                                                }
                                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                        ) {
                                            Text(
                                                text = epTitle,
                                                color = Color.White,
                                                fontSize = 15.sp,
                                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(Modifier.height(3.dp))
                                            Text(
                                                text = if (isCurrent) "Şimdi oynatılıyor / $seasonText" else seasonText,
                                                color = if (isCurrent) seriesYellow else Color(0xFF9CA3AF),
                                                fontSize = 13.sp
                                            )
                                        }
                                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                                    }
                                }
                            }
                        }

                        if (showSeriesInfoDialog) {
                            AlertDialog(
                                onDismissRequest = { showSeriesInfoDialog = false },
                                containerColor = seriesSurface,
                                title = { Text(selectedSeriesName.ifBlank { "Dizi Bilgisi" }, color = Color.White, fontSize = 16.sp) },
                                text = {
                                    Text(
                                        text = "${activeEpisodeTitle.ifBlank { "Bölüm 1" }}\n$activeEpisodeSeason • ${episodeRows.size} bölüm",
                                        color = Color(0xFFE2E8F0),
                                        fontSize = 13.sp
                                    )
                                },
                                confirmButton = {
                                    TextButton(onClick = { showSeriesInfoDialog = false }) {
                                        Text("Tamam", color = seriesYellow)
                                    }
                                }
                            )
                        }
                    }

                    showChannelDetailEpg -> {
                        val activeUrl = activeItem?.url.orEmpty()
                        val isFav = activeUrl.isNotBlank() && favoriteUrls.contains(activeUrl)

                        @Composable
                        fun PlayerAndBarSection(modifier: Modifier = Modifier) {
                            Column(modifier = modifier.background(Color(0xFF0A0D16))) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                        .background(Color.Black)
                                        .clickable { isFullscreen = true }
                                ) {
                                    AndroidView(
                                        factory = { ctx -> PlayerView(ctx).apply { player = exoPlayer; useController = false } },
                                        update = { it.player = exoPlayer },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(12.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color.Black.copy(alpha = 0.72f))
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(clockText, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(12.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xFF1E3A8A).copy(alpha = 0.85f))
                                            .clickable {
                                                stopPlayback()
                                                showChannelDetailEpg = false
                                            }
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Liste", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Brush.verticalGradient(listOf(Color(0xFF17275C), Color(0xFF0E183A))))
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        PosterImage(
                                            url = activeItem?.poster.orEmpty(),
                                            httpClient = httpClient,
                                            modifier = Modifier.size(width = 64.dp, height = 46.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = activeItem?.name ?: "Kanal",
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 16.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = currentSlot?.title ?: "Canlı Yayın",
                                                color = Color(0xFFE2E8F0),
                                                fontSize = 13.sp,
                                                maxLines = 1
                                            )
                                            Text(
                                                text = nextSlot?.title ?: "",
                                                color = Color(0xFF94A3B8),
                                                fontSize = 12.sp,
                                                maxLines = 1
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = if (archiveNote.isNotBlank()) "ARŞİV" else "00:06:30",
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = if (archiveNote.isNotBlank()) archiveNote else "İleri",
                                                color = focusCyan,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text("16:00", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                                        LinearProgressIndicator(
                                            progress = { currentSlot?.progress ?: 0.55f },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(2.dp)),
                                            color = Color(0xFF60A5FA),
                                            trackColor = Color.White.copy(alpha = 0.25f)
                                        )
                                        Text("16:46", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val controls = listOf(
                                            (if (isPlaying) "⏸" else "▶") to {
                                                if (exoPlayer.isPlaying) {
                                                    exoPlayer.pause()
                                                    isPlaying = false
                                                } else {
                                                    exoPlayer.playWhenReady = true
                                                    exoPlayer.play()
                                                    isPlaying = true
                                                }
                                            },
                                            "☰" to {
                                                stopPlayback()
                                                showChannelDetailEpg = false
                                            },
                                            "↺" to {
                                                archiveNote = ""
                                                playUrl(activeUrl, activeItem?.name.orEmpty(), activeItem?.poster.orEmpty(), activeItem?.group.orEmpty(), offsetMinutes = 0, openEpgScreen = true)
                                            },
                                            (if (isFav) "♥" else "♡") to {
                                                if (activeUrl.isNotBlank()) {
                                                    val next = if (isFav) favoriteUrls - activeUrl else favoriteUrls + activeUrl
                                                    saveFavorites(next)
                                                }
                                            },
                                            (if (isMuted) "🔇" else "🔊") to {
                                                isMuted = !isMuted
                                                exoPlayer.volume = if (isMuted) 0f else 1f
                                            },
                                            "⛶" to { isFullscreen = true }
                                        )
                                        controls.forEach { (icon, action) ->
                                            var f by remember { mutableStateOf(false) }
                                            Box(
                                                modifier = Modifier
                                                    .padding(horizontal = 4.dp)
                                                    .size(40.dp)
                                                    .onFocusChanged { f = it.isFocused }
                                                    .focusable()
                                                    .tvFocusHighlight(isFocused = f, idleBg = Color.White.copy(alpha = 0.08f), cornerRadius = 20)
                                                    .clickable(onClick = action),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(icon, color = Color.White, fontSize = 16.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        @Composable
                        fun EpgPanelSection(modifier: Modifier = Modifier) {
                            Column(
                                modifier = modifier
                                    .background(Brush.verticalGradient(listOf(televizoBlue, televizoBlueDark)))
                            ) {
                                Row(modifier = Modifier.fillMaxWidth().background(Color(0xFF283C75))) {
                                    listOf(0 to "Canlı", 1 to "Arşiv").forEach { (idx, title) ->
                                        val selected = epgTab == idx
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { epgTab = idx }
                                                .padding(top = 12.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(
                                                text = title,
                                                color = Color.White,
                                                fontSize = 15.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                            )
                                            Spacer(Modifier.height(10.dp))
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(3.dp)
                                                    .background(if (selected) Color.White else Color.Transparent)
                                            )
                                        }
                                    }
                                }

                                LazyColumn(modifier = Modifier.fillMaxSize()) {
                                    itemsIndexed(epgSlots) { i, slot ->
                                        var rowFocused by remember { mutableStateOf(false) }
                                        val isCurrent = epgTab == 0 && slot.isLiveNow
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .onFocusChanged { rowFocused = it.isFocused }
                                                .focusable()
                                                .tvFocusHighlight(
                                                    isFocused = rowFocused,
                                                    isActive = isCurrent,
                                                    idleBg = if (i % 2 == 0) Color(0xFF536FB3).copy(alpha = 0.72f) else Color(0xFF4762A4).copy(alpha = 0.72f),
                                                    cornerRadius = 0
                                                )
                                                .clickable {
                                                    val offset = if (epgTab == 1) slot.offsetMinutes.coerceAtMost(-10) else 0
                                                    playUrl(
                                                        url = activeUrl,
                                                        title = activeItem?.name.orEmpty(),
                                                        poster = activeItem?.poster.orEmpty(),
                                                        group = activeItem?.group.orEmpty(),
                                                        offsetMinutes = offset,
                                                        openEpgScreen = true
                                                    )
                                                }
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                Text(slot.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                                Text(slot.timeRange, color = Color(0xFFE2E8F0), fontSize = 12.sp)
                                            }
                                            Text(
                                                text = if (epgTab == 1) "↺ ${slot.durationText}" else slot.durationText,
                                                color = Color(0xFFE2E8F0),
                                                fontSize = 12.sp
                                            )
                                        }
                                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                                    }
                                }
                            }
                        }

                        if (useSplitPlayer) {
                            Row(modifier = safeInsetsModifier) {
                                PlayerAndBarSection(modifier = Modifier.weight(0.54f).fillMaxHeight())
                                EpgPanelSection(modifier = Modifier.weight(0.46f).fillMaxHeight())
                            }
                        } else {
                            Column(modifier = safeInsetsModifier) {
                                PlayerAndBarSection(modifier = Modifier.fillMaxWidth().weight(0.48f))
                                EpgPanelSection(modifier = Modifier.fillMaxWidth().weight(0.52f))
                            }
                        }
                    }

                    currentScreen == AppScreen.WELCOME -> {
                        val createFocus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { runCatching { createFocus.requestFocus() } }

                        Box(modifier = safeInsetsModifier) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Brush.verticalGradient(listOf(Color(0xFF0A1438), bgDark)))
                                    .padding(horizontal = if (isCompactPhone) 18.dp else 28.dp, vertical = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Spacer(Modifier.height(12.dp))

                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.widthIn(max = 680.dp)
                                ) {
                                    TvWelcomeLogo()
                                    Spacer(Modifier.height(18.dp))
                                    Text(
                                        text = "IPTV Player yalnızca bir video oynatıcısıdır.\nUygulama herhangi bir içerik sağlamaz. Kanalları veya filmleri izlemek için kendi oynatma listenizi eklemelisiniz.",
                                        color = Color(0xFFE2E8F0),
                                        fontSize = if (isCompactPhone) 13.sp else 15.sp,
                                        lineHeight = 22.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    if (hasSavedProfile) {
                                        Spacer(Modifier.height(12.dp))
                                        var savedFocused by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .onFocusChanged { savedFocused = it.isFocused }
                                                .focusable()
                                                .clip(CircleShape)
                                                .background(if (savedFocused) accentBlue else cardDark)
                                                .border(2.dp, if (savedFocused) Color.White else borderDark, CircleShape)
                                                .clickable {
                                                    if (user.isNotBlank() && pass.isNotBlank()) {
                                                        applyPayload("xtream|$host|$user|$pass", forceOpenPlayer = true)
                                                    } else if (m3uInput.isNotBlank()) {
                                                        applyPayload(m3uInput, forceOpenPlayer = true)
                                                    } else {
                                                        showCreateListDialog = true
                                                    }
                                                }
                                                .padding(horizontal = 20.dp, vertical = 8.dp)
                                        ) {
                                            Text(
                                                text = if (isLoading) "Yükleniyor..." else "Kaydedilen listeyi aç",
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }

                                if (isCompactPhone) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        var createFocused by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(50.dp)
                                                .focusRequester(createFocus)
                                                .onFocusChanged { createFocused = it.isFocused }
                                                .focusable()
                                                .clip(CircleShape)
                                                .background(if (createFocused) Color(0xFF4ADE80) else Color(0xFF86B067))
                                                .clickable { showCreateListDialog = true },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("Yeni liste oluştur", color = Color(0xFF090D16), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        }
                                        var settingsFocused by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(50.dp)
                                                .onFocusChanged { settingsFocused = it.isFocused }
                                                .focusable()
                                                .clip(CircleShape)
                                                .background(if (settingsFocused) accentBlue else Color(0xFF1A2238))
                                                .border(1.dp, Color(0xFF64748B), CircleShape)
                                                .clickable { currentScreen = AppScreen.SETTINGS },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("Ayarlar", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .widthIn(max = 820.dp)
                                            .padding(bottom = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                                    ) {
                                        var createFocused by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(54.dp)
                                                .focusRequester(createFocus)
                                                .onFocusChanged { createFocused = it.isFocused }
                                                .focusable()
                                                .clip(CircleShape)
                                                .background(if (createFocused) Color(0xFF4ADE80) else Color(0xFF86B067))
                                                .border(
                                                    width = if (createFocused) 3.dp else 1.dp,
                                                    color = if (createFocused) Color.White else Color(0xFFBBF7D0),
                                                    shape = CircleShape
                                                )
                                                .clickable { showCreateListDialog = true },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("Yeni liste oluştur", color = Color(0xFF090D16), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        }

                                        var settingsFocused by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(54.dp)
                                                .onFocusChanged { settingsFocused = it.isFocused }
                                                .focusable()
                                                .clip(CircleShape)
                                                .background(if (settingsFocused) accentBlue else Color(0xFF1A2238))
                                                .border(
                                                    width = if (settingsFocused) 3.dp else 1.5.dp,
                                                    color = if (settingsFocused) Color.White else Color(0xFF64748B),
                                                    shape = CircleShape
                                                )
                                                .clickable { currentScreen = AppScreen.SETTINGS },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("Ayarlar", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        }
                                    }
                                }
                            }

                            if (showCreateListDialog) {
                                val m3uFocus = remember { FocusRequester() }
                                LaunchedEffect(Unit) { runCatching { m3uFocus.requestFocus() } }

                                Dialog(onDismissRequest = { showCreateListDialog = false }) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .widthIn(max = 520.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Brush.verticalGradient(listOf(Color(0xFF1B3A7A), Color(0xFF172F66))))
                                            .border(1.dp, Color(0xFF3B82F6).copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                                            .padding(horizontal = 24.dp, vertical = 10.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        var m3uFocused by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .focusRequester(m3uFocus)
                                                .onFocusChanged { m3uFocused = it.isFocused }
                                                .focusable()
                                                .tvFocusHighlight(isFocused = m3uFocused, cornerRadius = 6)
                                                .clickable {
                                                    showCreateListDialog = false
                                                    loginTab = 1
                                                    currentScreen = AppScreen.NEW_LIST
                                                }
                                                .padding(vertical = 16.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("Yeni M3U liste", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        }
                                        HorizontalDivider(color = Color.White.copy(alpha = 0.55f), thickness = 1.dp)
                                        var xtreamFocused by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .onFocusChanged { xtreamFocused = it.isFocused }
                                                .focusable()
                                                .tvFocusHighlight(isFocused = xtreamFocused, cornerRadius = 6)
                                                .clickable {
                                                    showCreateListDialog = false
                                                    loginTab = 0
                                                    currentScreen = AppScreen.NEW_LIST
                                                }
                                                .padding(vertical = 16.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("Yeni Xtream Codes liste", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        }
                                        HorizontalDivider(color = Color.White.copy(alpha = 0.35f), thickness = 1.dp)
                                        var qrFocused by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .onFocusChanged { qrFocused = it.isFocused }
                                                .focusable()
                                                .tvFocusHighlight(isFocused = qrFocused, cornerRadius = 6)
                                                .clickable {
                                                    showCreateListDialog = false
                                                    loginTab = 2
                                                    currentScreen = AppScreen.NEW_LIST
                                                }
                                                .padding(vertical = 14.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("QR Kod ile gönder", color = Color(0xFFE0F2FE), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    currentScreen == AppScreen.SETTINGS -> {
                        Column(
                            modifier = safeInsetsModifier
                                .background(bgDark)
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Ayarlar", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(cardDark)
                                    .border(1.dp, borderDark, RoundedCornerShape(14.dp))
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("Oynatıcı Kalite Modu", color = focusCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    listOf(PlayerQualityMode.LITE to "LITE (720p)", PlayerQualityMode.QUALITY to "KALİTE (ABR)").forEach { (m, label) ->
                                        var f by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .onFocusChanged { f = it.isFocused }
                                                .focusable()
                                                .tvFocusHighlight(isFocused = f, isActive = mode == m, idleBg = bgDark)
                                                .clickable {
                                                    mode = m
                                                    prefs.edit().putString("mode", if (m == PlayerQualityMode.QUALITY) "QUALITY" else "LITE").apply()
                                                }
                                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                        ) {
                                            Text(label, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                        }
                                    }
                                }
                                Text("Yerel QR Adresi: $qrUrl", color = textMuted, fontSize = 12.sp)
                                Text("Kayıtlı Favori Sayısı: ${favoriteUrls.size}", color = textMuted, fontSize = 12.sp)
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button(
                                    onClick = {
                                        prefs.edit().clear().apply()
                                        user = ""
                                        pass = ""
                                        m3uInput = ""
                                        playlistName = ""
                                        xtreamListName = ""
                                        favoriteUrls = emptySet()
                                        recentUrls = emptyList()
                                        itemsAll = emptyList()
                                        status = "Kayıtlı veriler temizlendi"
                                    }
                                ) {
                                    Text("Kayıtları Temizle")
                                }
                                OutlinedButton(onClick = { currentScreen = AppScreen.WELCOME }) {
                                    Text("Geri Dön", color = Color.White)
                                }
                            }
                        }
                    }

                    currentScreen == AppScreen.NEW_LIST && loginTab == 0 -> {
                        val scrollState = rememberScrollState()
                        Column(
                            modifier = safeInsetsModifier
                                .background(Brush.verticalGradient(listOf(Color(0xFF0A1438), bgDark)))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF13295B))
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    var backFocused by remember { mutableStateOf(false) }
                                    Box(
                                        modifier = Modifier
                                            .onFocusChanged { backFocused = it.isFocused }
                                            .focusable()
                                            .tvFocusHighlight(isFocused = backFocused, cornerRadius = 6)
                                            .clickable { currentScreen = AppScreen.WELCOME }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text("←", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Text("Yeni Xtream Codes liste", color = Color.White, fontSize = if (isCompactPhone) 16.sp else 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { loginTab = 1 }) { Text("M3U", color = focusCyan, fontSize = 12.sp) }
                                    TextButton(onClick = { loginTab = 2 }) { Text("QR", color = focusCyan, fontSize = 12.sp) }
                                    var saveFocused by remember { mutableStateOf(false) }
                                    Box(
                                        modifier = Modifier
                                            .onFocusChanged { saveFocused = it.isFocused }
                                            .focusable()
                                            .tvFocusHighlight(isFocused = saveFocused, idleBg = Color(0xFF1D4ED8), cornerRadius = 6)
                                            .clickable {
                                                persistXtreamSettings()
                                                if (user.isNotBlank() && pass.isNotBlank() && host.isNotBlank()) {
                                                    applyPayload("xtream|$host|$user|$pass", forceOpenPlayer = openListAfterSave)
                                                } else {
                                                    status = "Sunucu, kullanıcı adı ve parola girin"
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(if (isLoading) "..." else "✓", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(scrollState)
                                    .padding(horizontal = if (isCompactPhone) 16.dp else 24.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val fieldColors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color(0xFFFDE047),
                                    unfocusedIndicatorColor = Color(0xFFEAB308),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                                TextField(value = xtreamListName, onValueChange = { xtreamListName = it }, placeholder = { Text("Liste adı", color = Color(0xFFE2E8F0)) }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                                TextField(value = user, onValueChange = { user = it }, placeholder = { Text("Kullanıcı adı", color = Color(0xFFE2E8F0)) }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                                TextField(value = pass, onValueChange = { pass = it }, placeholder = { Text("Parola", color = Color(0xFFE2E8F0)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), colors = fieldColors, modifier = Modifier.fillMaxWidth())
                                TextField(value = host, onValueChange = { host = it }, placeholder = { Text("Sunucu adresi", color = Color(0xFFE2E8F0)) }, singleLine = true, colors = fieldColors, modifier = Modifier.fillMaxWidth())
                                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).border(1.dp, Color(0xFF3B82F6).copy(alpha = 0.4f), RoundedCornerShape(6.dp))) {
                                    M3uSwitchRow("Listeyi aç", openListAfterSave) { openListAfterSave = it; persistXtreamSettings() }
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                    M3uSettingRow("Hangi sıklıkta güncellensin?", updateInterval) {
                                        updateInterval = updateIntervals[(updateIntervals.indexOf(updateInterval) + 1) % updateIntervals.size]
                                        persistXtreamSettings()
                                    }
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                    M3uSwitchRow("Kanalları etkinleştir", enableChannels) { enableChannels = it; persistXtreamSettings() }
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                    M3uSwitchRow("Filmleri etkinleştir", enableMovies) { enableMovies = it; persistXtreamSettings() }
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                    M3uSwitchRow("Dizileri etkinleştir", enableSeries) { enableSeries = it; persistXtreamSettings() }
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                    M3uSettingRow("Akış türü", streamFormat) {
                                        streamFormat = streamFormats[(streamFormats.indexOf(streamFormat) + 1) % streamFormats.size]
                                        persistXtreamSettings()
                                    }
                                }
                                if (status.isNotBlank()) Text(status, color = focusCyan, fontSize = 12.sp)
                            }
                        }
                    }

                    currentScreen == AppScreen.NEW_LIST && loginTab == 1 -> {
                        val scrollState = rememberScrollState()
                        Box(modifier = safeInsetsModifier.background(Brush.verticalGradient(listOf(Color(0xFF0A1438), bgDark)))) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().background(Color(0xFF13295B)).padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                                        Text("←", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { currentScreen = AppScreen.WELCOME }.padding(horizontal = 8.dp))
                                        Text("Yeni M3U liste", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { loginTab = 0 }) { Text("Xtream", color = focusCyan, fontSize = 12.sp) }
                                        TextButton(onClick = { loginTab = 2 }) { Text("QR", color = focusCyan, fontSize = 12.sp) }
                                        Text("✓", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.clickable {
                                            persistCommonAndM3uSettings()
                                            if (m3uInput.isNotBlank()) applyPayload(m3uInput, forceOpenPlayer = openListAfterSave)
                                            else currentScreen = AppScreen.WELCOME
                                        }.padding(horizontal = 12.dp, vertical = 6.dp))
                                    }
                                }
                                Column(modifier = Modifier.fillMaxSize().verticalScroll(scrollState).padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    TextField(value = playlistName, onValueChange = { playlistName = it }, placeholder = { Text("Liste adı", color = Color(0xFFCBD5E1)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    TextField(value = m3uInput, onValueChange = { m3uInput = it }, placeholder = { Text("Çalma listesi bağlantısı", color = Color(0xFFCBD5E1)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    OutlinedButton(onClick = { m3uFilePicker.launch("*/*") }, modifier = Modifier.fillMaxWidth()) { Text("Ya da dosya ekleyin", color = Color.White) }
                                    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).border(1.dp, Color(0xFF3B82F6).copy(alpha = 0.4f), RoundedCornerShape(6.dp))) {
                                        M3uSwitchRow("Listeyi aç", openListAfterSave) { openListAfterSave = it; persistCommonAndM3uSettings() }
                                        HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                        M3uSettingRow("Arşiv Tipi", archiveType) { showArchiveTypeDialog = true }
                                        HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                        M3uSettingRow("Arşiv Süresi", archiveDuration) {
                                            archiveDuration = archiveDurations[(archiveDurations.indexOf(archiveDuration) + 1) % archiveDurations.size]
                                            persistCommonAndM3uSettings()
                                        }
                                    }
                                }
                            }
                            if (showArchiveTypeDialog) {
                                Dialog(onDismissRequest = { showArchiveTypeDialog = false }) {
                                    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Color(0xFF13295B))) {
                                        archiveTypes.forEach { option ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth().clickable {
                                                    archiveType = option
                                                    persistCommonAndM3uSettings()
                                                    showArchiveTypeDialog = false
                                                }.padding(16.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(option, color = Color.White)
                                                if (archiveType == option) Text("✓", color = Color.White)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    currentScreen == AppScreen.NEW_LIST -> {
                        Column(modifier = safeInsetsModifier.background(bgDark).padding(18.dp), verticalArrangement = Arrangement.Center) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("QR Kod ile Liste Gönder", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                                TextButton(onClick = { currentScreen = AppScreen.WELCOME }) { Text("Geri", color = Color.White) }
                            }
                            Spacer(Modifier.height(14.dp))
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cardDark).padding(20.dp)) {
                                Text(qrUrl, color = focusCyan, fontWeight = FontWeight.Bold)
                                val bmp = remember(qrUrl) { generateQrBitmap(qrUrl) }
                                Image(bitmap = bmp.asImageBitmap(), contentDescription = "QR Kod", modifier = Modifier.size(210.dp).background(Color.White).padding(6.dp))
                            }
                        }
                    }

                    else -> {
                        Column(
                            modifier = safeInsetsModifier
                                .background(Brush.verticalGradient(listOf(Color(0xFF1A2963), Color(0xFF101B44))))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF13204F))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(if (isCompactPhone) 10.dp else 20.dp),
                                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState())
                                ) {
                                    Text(
                                        text = "TELEVIZO",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = if (isCompactPhone) 15.sp else 18.sp,
                                        softWrap = false,
                                        modifier = Modifier.clickable {
                                            stopPlayback()
                                            currentScreen = AppScreen.WELCOME
                                        }
                                    )
                                    listOf("Kanallar", "Filmler", "Diziler").forEach { tab ->
                                        val isSel = navSection == tab
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier.clickable {
                                                navSection = tab
                                                selectedCategory = "Tümü"
                                                showCategoryGrid = true
                                                showChannelDetailEpg = false
                                                showSeriesScreen = false
                                            }.padding(horizontal = if (isCompactPhone) 6.dp else 12.dp, vertical = 4.dp)
                                        ) {
                                            Text(text = tab, color = if (isSel) Color.White else Color(0xFFCBD5E1), fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium, fontSize = if (isCompactPhone) 13.sp else 15.sp, softWrap = false)
                                            Spacer(Modifier.height(4.dp))
                                            Box(modifier = Modifier.width(if (isCompactPhone) 58.dp else 88.dp).height(3.dp).background(if (isSel) Color.White else Color.Transparent))
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("🔍", color = Color.White, fontSize = 16.sp, modifier = Modifier.clickable { showSearchBar = !showSearchBar })
                                    Text("⊞", color = if (showCategoryGrid) focusCyan else Color.White, fontSize = 18.sp, modifier = Modifier.clickable { showCategoryGrid = !showCategoryGrid })
                                    Text("⚙", color = Color.White, fontSize = 18.sp, modifier = Modifier.clickable { currentScreen = AppScreen.SETTINGS })
                                }
                            }

                            if (showSearchBar) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = { Text("Kanal, film veya dizi ara...") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }

                            if (showCategoryGrid) {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(gridColumns),
                                    contentPadding = PaddingValues(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    itemsIndexed(gridCards) { _, (label, catKey, count) ->
                                        var focused by remember { mutableStateOf(false) }
                                        val isSelected = selectedCategory == catKey
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(if (isCompactPhone) 64.dp else 74.dp)
                                                .onFocusChanged { focused = it.isFocused }
                                                .focusable()
                                                .tvFocusHighlight(
                                                    isFocused = focused,
                                                    isActive = isSelected,
                                                    idleBg = Color(0xFF4763A6).copy(alpha = 0.85f),
                                                    idleBorder = Color.White.copy(alpha = 0.16f),
                                                    cornerRadius = 4
                                                )
                                                .clickable {
                                                    selectedCategory = catKey
                                                    showCategoryGrid = false
                                                }
                                                .padding(horizontal = 12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(text = label, color = Color.White, fontSize = if (isCompactPhone) 13.sp else 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 6.dp))
                                            Text(text = count.toString(), color = Color(0xFFE2E8F0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            } else {
                                Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "← $navSection / $selectedCategory (${visibleItems.size})",
                                            color = focusCyan,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 8.dp)
                                                .clickable {
                                                    stopPlayback()
                                                    showCategoryGrid = true
                                                }
                                        )
                                        if (navSection == "Kanallar" && activeItem != null) {
                                            Text(
                                                text = "EPG",
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                softWrap = false,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(accentBlue)
                                                    .clickable { showChannelDetailEpg = true }
                                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        itemsIndexed(visibleItems) { index, item ->
                                            var rowFocused by remember { mutableStateOf(false) }
                                            val selected = item.url == activeItem?.url
                                            val isFav = favoriteUrls.contains(item.url)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .onFocusChanged { rowFocused = it.isFocused }
                                                    .focusable()
                                                    .tvFocusHighlight(isFocused = rowFocused, isActive = selected, idleBg = cardDark, cornerRadius = 7)
                                                    .clickable { handleItemSelect(item) }
                                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("${index + 1}", color = focusCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(36.dp))
                                                Text(item.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                Text(
                                                    text = if (isFav) "★" else "☆",
                                                    color = if (isFav) Color(0xFFFDE047) else Color.White,
                                                    modifier = Modifier.clickable {
                                                        val next = if (isFav) favoriteUrls - item.url else favoriteUrls + item.url
                                                        saveFavorites(next)
                                                    }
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
    }
}
