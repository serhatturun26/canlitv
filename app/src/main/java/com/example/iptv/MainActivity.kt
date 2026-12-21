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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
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

private enum class AppScreen {
    WELCOME,
    NEW_LIST,
    SETTINGS,
    PLAYER
}

private data class UiProfile(
    val isTv: Boolean,
    val isCompactPhone: Boolean,
    val isLandscapePhone: Boolean,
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
    val isLandscapePhone = !isTv && w >= 600 && w > h
    val gridColumns = when {
        isTv -> 4
        w < 520 -> 2
        w < 840 -> 3
        else -> 4
    }
    val useSplitPlayer = isTv || w >= 680
    return remember(isTv, isCompactPhone, isLandscapePhone, gridColumns, useSplitPlayer) {
        UiProfile(
            isTv = isTv,
            isCompactPhone = isCompactPhone,
            isLandscapePhone = isLandscapePhone,
            gridColumns = gridColumns,
            useSplitPlayer = useSplitPlayer
        )
    }
}

private const val DEFAULT_USER_AGENT = "IPTVPlayerTV/1.0 (Android TV; ExoPlayer)"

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
    archiveDuration: String
): String {
    if (url.isBlank() || url.startsWith("series://")) return url
    val hours = archiveDurationHours(archiveDuration)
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
                "${url}${sep}utc=${nowSec - hours * 3600}"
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
            .clip(RoundedCornerShape(8.dp))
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
            Text("NO POSTER", color = Color(0xFF64748B), fontSize = 10.sp, fontWeight = FontWeight.Bold)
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
            var loginTab by remember { mutableStateOf(0) } // 0: Xtream, 1: M3U8, 2: QR
            var navSection by remember { mutableStateOf("Kanallar") }
            var showSearchBar by remember { mutableStateOf(false) }
            var showCategoryGrid by remember { mutableStateOf(true) }

            SystemBarsController(hideBars = isFullscreen)

            var mode by remember {
                mutableStateOf(
                    if (prefs.getString("mode", "LITE") == "QUALITY") PlayerQualityMode.QUALITY
                    else PlayerQualityMode.LITE
                )
            }

            // Ortak & M3U liste ayarları
            var playlistName by remember { mutableStateOf(prefs.getString("m3u_name", "").orEmpty()) }
            var m3uInput by remember { mutableStateOf(prefs.getString("m3u_last", "").orEmpty()) }
            var useDefaultUserAgent by remember { mutableStateOf(prefs.getBoolean("default_ua", true)) }
            var openListAfterSave by remember { mutableStateOf(prefs.getBoolean("open_after_save", true)) }
            var updateInterval by remember { mutableStateOf(prefs.getString("update_interval", "Her gün").orEmpty()) }
            var archiveType by remember { mutableStateOf(prefs.getString("archive_type", "Oto").orEmpty()) }
            var archiveDuration by remember { mutableStateOf(prefs.getString("archive_duration", "Oto").orEmpty()) }
            var loadEpgFromPlaylist by remember { mutableStateOf(prefs.getBoolean("load_epg", true)) }
            var useAllEpgs by remember { mutableStateOf(prefs.getBoolean("use_all_epgs", true)) }

            // Xtream Codes özel ayarları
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
            var showEpisodesDialog by remember { mutableStateOf(false) }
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
            var playerBadge by remember { mutableStateOf("HAZIR") }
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

            BackHandler(
                enabled = isFullscreen || showEpisodesDialog || showArchiveTypeDialog || showCreateListDialog ||
                    (currentScreen == AppScreen.PLAYER && !showCategoryGrid) || currentScreen != AppScreen.WELCOME
            ) {
                when {
                    isFullscreen -> isFullscreen = false
                    showEpisodesDialog -> showEpisodesDialog = false
                    showArchiveTypeDialog -> showArchiveTypeDialog = false
                    showCreateListDialog -> showCreateListDialog = false
                    currentScreen == AppScreen.PLAYER && !showCategoryGrid -> showCategoryGrid = true
                    currentScreen == AppScreen.PLAYER -> currentScreen = AppScreen.WELCOME
                    else -> currentScreen = AppScreen.WELCOME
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

            DisposableEffect(exoPlayer) {
                val listener = object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        playerBadge = when (playbackState) {
                            Player.STATE_BUFFERING -> "YÜKLENİYOR"
                            Player.STATE_READY -> "CANLI"
                            Player.STATE_ENDED -> "BİTTİ"
                            else -> "HAZIR"
                        }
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

            fun playUrl(url: String, title: String, poster: String = "", group: String = "", expandOnSame: Boolean = false) {
                val formattedUrl = applyStreamOutputFormat(url, streamFormat)
                val resolvedUrl = buildArchivePlayUrl(formattedUrl, archiveType, archiveDuration)
                val isSameUrl = activePlayUrl == resolvedUrl && resolvedUrl.isNotBlank()
                activePlayUrl = resolvedUrl
                activeItem = StreamItem(
                    id = title,
                    name = title,
                    group = group,
                    url = url,
                    poster = poster
                )
                if (isSameUrl && expandOnSame) {
                    isFullscreen = true
                    if (!exoPlayer.isPlaying) {
                        exoPlayer.playWhenReady = true
                    }
                    return
                }
                playerBadge = "YÜKLENİYOR"
                val updatedRecent = (listOf(url) + recentUrls.filterNot { it == url }).take(40)
                recentUrls = updatedRecent
                prefs.edit().putString("recent_urls", updatedRecent.joinToString("\n")).apply()
                exoPlayer.setMediaItem(MediaItem.fromUri(resolvedUrl))
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }

            fun handleItemSelect(item: StreamItem) {
                val isSameItem = activeItem?.url == item.url && item.url.isNotBlank()
                activeItem = item
                if (item.mediaType == MediaContentType.SERIES && item.url.startsWith("series://")) {
                    selectedSeriesName = item.name
                    status = "Bölümler yükleniyor..."
                    scope.launch {
                        val eps = loader.loadSeriesEpisodes(host, user, pass, item.id)
                        episodes = eps
                        showEpisodesDialog = true
                        status = "${item.name}: ${eps.size} bölüm"
                    }
                } else {
                    playUrl(
                        url = item.url,
                        title = item.name,
                        poster = item.poster,
                        group = item.group,
                        expandOnSame = isSameItem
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
                val liveCount = list.count { it.mediaType == MediaContentType.LIVE }
                val vodCount = list.count { it.mediaType == MediaContentType.MOVIE }
                val serCount = list.count { it.mediaType == MediaContentType.SERIES }
                status = "$label • Canlı:$liveCount Film:$vodCount Dizi:$serCount"
                if (forceOpenPlayer && list.isNotEmpty()) currentScreen = AppScreen.PLAYER
                val firstPlayable = list.firstOrNull { it.mediaType == MediaContentType.LIVE }
                    ?: list.firstOrNull { !it.url.startsWith("series://") }
                firstPlayable?.let { handleItemSelect(it) }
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

            val safeInsetsModifier = if (isFullscreen) {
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
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black)
                                .focusable()
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyUp &&
                                        (ev.key == Key.Back || ev.key == Key.Escape)
                                    ) {
                                        isFullscreen = false
                                        true
                                    } else {
                                        false
                                    }
                                }
                        ) {
                            AndroidView(
                                factory = { ctx -> PlayerView(ctx).apply { player = exoPlayer } },
                                update = { it.player = exoPlayer },
                                modifier = Modifier.fillMaxSize()
                            )
                            var exitFocused by remember { mutableStateOf(false) }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(16.dp)
                                    .onFocusChanged { exitFocused = it.isFocused }
                                    .focusable()
                                    .tvFocusHighlight(isFocused = exitFocused, idleBg = cardDark.copy(alpha = 0.85f))
                                    .clickable { isFullscreen = false }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text("Küçült (Geri)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
                                            Text(
                                                text = "Yeni liste oluştur",
                                                color = Color(0xFF090D16),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.sp
                                            )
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
                                            Text(
                                                text = "Ayarlar",
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.sp
                                            )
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
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(Color(0xFF1B3A7A), Color(0xFF172F66))
                                                )
                                            )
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
                                    Text(
                                        "Yeni Xtream Codes liste",
                                        color = Color.White,
                                        fontSize = if (isCompactPhone) 16.sp else 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { loginTab = 1 }) {
                                        Text("M3U", color = focusCyan, fontSize = 12.sp)
                                    }
                                    TextButton(onClick = { loginTab = 2 }) {
                                        Text("QR", color = focusCyan, fontSize = 12.sp)
                                    }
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

                                TextField(
                                    value = xtreamListName,
                                    onValueChange = { xtreamListName = it },
                                    placeholder = { Text("Liste adı", color = Color(0xFFE2E8F0)) },
                                    singleLine = true,
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                TextField(
                                    value = user,
                                    onValueChange = { user = it },
                                    placeholder = { Text("Kullanıcı adı", color = Color(0xFFE2E8F0)) },
                                    singleLine = true,
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                TextField(
                                    value = pass,
                                    onValueChange = { pass = it },
                                    placeholder = { Text("Parola", color = Color(0xFFE2E8F0)) },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                TextField(
                                    value = host,
                                    onValueChange = { host = it },
                                    placeholder = { Text("Sunucu adresi", color = Color(0xFFE2E8F0)) },
                                    singleLine = true,
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Text(
                                    text = "Bir sunucu adresi sağlayın (\"http://\", \"https://\" ya da \"ftp://\" ile başlamalı).",
                                    color = Color(0xFFE2E8F0),
                                    fontSize = 12.sp
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            useDefaultUserAgent = !useDefaultUserAgent
                                            persistXtreamSettings()
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = useDefaultUserAgent,
                                        onCheckedChange = {
                                            useDefaultUserAgent = it
                                            persistXtreamSettings()
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = Color(0xFFFDE047),
                                            checkmarkColor = Color(0xFF090D16)
                                        )
                                    )
                                    Text("Varsayılan User-Agent'ı kullan", color = Color.White, fontSize = 14.sp)
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .border(1.dp, Color(0xFF3B82F6).copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                                ) {
                                    M3uSwitchRow(
                                        title = "Listeyi aç",
                                        checked = openListAfterSave,
                                        onCheckedChange = {
                                            openListAfterSave = it
                                            persistXtreamSettings()
                                        }
                                    )
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                    M3uSettingRow(
                                        title = "Hangi sıklıkta güncellensin?",
                                        valueText = updateInterval,
                                        onClick = {
                                            val idx = updateIntervals.indexOf(updateInterval)
                                            updateInterval = updateIntervals[(idx + 1) % updateIntervals.size]
                                            persistXtreamSettings()
                                        }
                                    )
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                    M3uSwitchRow(
                                        title = "Kanalları etkinleştir",
                                        checked = enableChannels,
                                        onCheckedChange = {
                                            enableChannels = it
                                            persistXtreamSettings()
                                        }
                                    )
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                    M3uSwitchRow(
                                        title = "Filmleri etkinleştir",
                                        checked = enableMovies,
                                        onCheckedChange = {
                                            enableMovies = it
                                            persistXtreamSettings()
                                        }
                                    )
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                    M3uSwitchRow(
                                        title = "Dizileri etkinleştir",
                                        checked = enableSeries,
                                        onCheckedChange = {
                                            enableSeries = it
                                            persistXtreamSettings()
                                        }
                                    )
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                    M3uSettingRow(
                                        title = "Akış türü",
                                        valueText = streamFormat,
                                        onClick = {
                                            val idx = streamFormats.indexOf(streamFormat)
                                            streamFormat = streamFormats[(idx + 1) % streamFormats.size]
                                            persistXtreamSettings()
                                        }
                                    )
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                    M3uSettingRow(
                                        title = "Arşiv Süresi",
                                        valueText = archiveDuration,
                                        onClick = {
                                            val idx = archiveDurations.indexOf(archiveDuration)
                                            archiveDuration = archiveDurations[(idx + 1) % archiveDurations.size]
                                            persistXtreamSettings()
                                        }
                                    )
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                    M3uSwitchRow(
                                        title = "Çalma listesinden EPG yükle",
                                        checked = loadEpgFromPlaylist,
                                        onCheckedChange = {
                                            loadEpgFromPlaylist = it
                                            persistXtreamSettings()
                                        }
                                    )
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                    M3uSwitchRow(
                                        title = "Tüm EPG'leri kullan",
                                        checked = useAllEpgs,
                                        onCheckedChange = {
                                            useAllEpgs = it
                                            persistXtreamSettings()
                                        }
                                    )
                                }

                                if (status.isNotBlank()) {
                                    Text(status, color = focusCyan, fontSize = 12.sp)
                                }
                            }
                        }
                    }

                    currentScreen == AppScreen.NEW_LIST && loginTab == 1 -> {
                        val scrollState = rememberScrollState()
                        Box(
                            modifier = safeInsetsModifier
                                .background(Brush.verticalGradient(listOf(Color(0xFF0A1438), bgDark)))
                        ) {
                            Column(modifier = Modifier.fillMaxSize()) {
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
                                        Text("Yeni M3U liste", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { loginTab = 0 }) {
                                            Text("Xtream", color = focusCyan, fontSize = 12.sp)
                                        }
                                        TextButton(onClick = { loginTab = 2 }) {
                                            Text("QR", color = focusCyan, fontSize = 12.sp)
                                        }
                                        var saveFocused by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .onFocusChanged { saveFocused = it.isFocused }
                                                .focusable()
                                                .tvFocusHighlight(isFocused = saveFocused, idleBg = Color(0xFF1D4ED8), cornerRadius = 6)
                                                .clickable {
                                                    persistCommonAndM3uSettings()
                                                    if (m3uInput.isNotBlank()) {
                                                        applyPayload(m3uInput, forceOpenPlayer = openListAfterSave)
                                                    } else {
                                                        status = "Kaydedildi"
                                                        currentScreen = AppScreen.WELCOME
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
                                    TextField(
                                        value = playlistName,
                                        onValueChange = { playlistName = it },
                                        placeholder = { Text("Liste adı", color = Color(0xFFCBD5E1)) },
                                        singleLine = true,
                                        colors = TextFieldDefaults.colors(
                                            focusedContainerColor = Color.Transparent,
                                            unfocusedContainerColor = Color.Transparent,
                                            focusedIndicatorColor = focusCyan,
                                            unfocusedIndicatorColor = Color(0xFF94A3B8),
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    TextField(
                                        value = m3uInput,
                                        onValueChange = { m3uInput = it },
                                        placeholder = { Text("Çalma listesi bağlantısı", color = Color(0xFFCBD5E1)) },
                                        singleLine = true,
                                        colors = TextFieldDefaults.colors(
                                            focusedContainerColor = Color.Transparent,
                                            unfocusedContainerColor = Color.Transparent,
                                            focusedIndicatorColor = focusCyan,
                                            unfocusedIndicatorColor = Color(0xFF94A3B8),
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    var fileFocused by remember { mutableStateOf(false) }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .onFocusChanged { fileFocused = it.isFocused }
                                            .focusable()
                                            .clip(CircleShape)
                                            .background(if (fileFocused) accentBlue else Color.Transparent)
                                            .border(
                                                width = if (fileFocused) 2.5.dp else 1.5.dp,
                                                color = if (fileFocused) Color.White else Color(0xFFCBD5E1),
                                                shape = CircleShape
                                            )
                                            .clickable { m3uFilePicker.launch("*/*") },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("Ya da dosya ekleyin", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    }

                                    Text(
                                        text = "Çalma listesi bağlantısını girin (\"http://\", \"https://\" ya da \"ftp://\" ile başlamalı), ya da çalma listesi dosyasını seçin.",
                                        color = Color(0xFFE2E8F0),
                                        fontSize = 12.sp
                                    )

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                useDefaultUserAgent = !useDefaultUserAgent
                                                persistCommonAndM3uSettings()
                                            }
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = useDefaultUserAgent,
                                            onCheckedChange = {
                                                useDefaultUserAgent = it
                                                persistCommonAndM3uSettings()
                                            },
                                            colors = CheckboxDefaults.colors(
                                                checkedColor = Color(0xFF86B067),
                                                checkmarkColor = Color(0xFF090D16)
                                            )
                                        )
                                        Text("Varsayılan User-Agent'ı kullan", color = Color.White, fontSize = 14.sp)
                                    }

                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .border(1.dp, Color(0xFF3B82F6).copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                                    ) {
                                        M3uSwitchRow(
                                            title = "Listeyi aç",
                                            checked = openListAfterSave,
                                            onCheckedChange = {
                                                openListAfterSave = it
                                                persistCommonAndM3uSettings()
                                            }
                                        )
                                        HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                        M3uSettingRow(
                                            title = "Hangi sıklıkta güncellensin?",
                                            valueText = updateInterval,
                                            onClick = {
                                                val idx = updateIntervals.indexOf(updateInterval)
                                                updateInterval = updateIntervals[(idx + 1) % updateIntervals.size]
                                                persistCommonAndM3uSettings()
                                            }
                                        )
                                        HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                        M3uSettingRow(
                                            title = "Arşiv Tipi",
                                            valueText = archiveType,
                                            onClick = { showArchiveTypeDialog = true }
                                        )
                                        HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                        M3uSettingRow(
                                            title = "Arşiv Süresi",
                                            valueText = archiveDuration,
                                            onClick = {
                                                val idx = archiveDurations.indexOf(archiveDuration)
                                                archiveDuration = archiveDurations[(idx + 1) % archiveDurations.size]
                                                persistCommonAndM3uSettings()
                                            }
                                        )
                                        HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                        M3uSwitchRow(
                                            title = "Çalma listesinden EPG yükle",
                                            checked = loadEpgFromPlaylist,
                                            onCheckedChange = {
                                                loadEpgFromPlaylist = it
                                                persistCommonAndM3uSettings()
                                            }
                                        )
                                        HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                                        M3uSwitchRow(
                                            title = "Tüm EPG'leri kullan",
                                            checked = useAllEpgs,
                                            onCheckedChange = {
                                                useAllEpgs = it
                                                persistCommonAndM3uSettings()
                                            }
                                        )
                                    }

                                    if (status.isNotBlank()) {
                                        Text(status, color = focusCyan, fontSize = 12.sp)
                                    }
                                }
                            }

                            if (showArchiveTypeDialog) {
                                Dialog(onDismissRequest = { showArchiveTypeDialog = false }) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color(0xFF13295B))
                                            .border(1.dp, Color(0xFF3B82F6), RoundedCornerShape(6.dp))
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(Color(0xFF0E1F47))
                                                .padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Text("←", color = Color.White, fontSize = 18.sp, modifier = Modifier.clickable { showArchiveTypeDialog = false })
                                            Text("Arşiv Tipi", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        }
                                        archiveTypes.forEachIndexed { i, option ->
                                            var focused by remember { mutableStateOf(false) }
                                            val selected = archiveType == option
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .onFocusChanged { focused = it.isFocused }
                                                    .focusable()
                                                    .tvFocusHighlight(
                                                        isFocused = focused,
                                                        isActive = selected,
                                                        idleBg = Color(0xFF1E3F82),
                                                        cornerRadius = 0
                                                    )
                                                    .clickable {
                                                        archiveType = option
                                                        persistCommonAndM3uSettings()
                                                        showArchiveTypeDialog = false
                                                    }
                                                    .padding(horizontal = 18.dp, vertical = 15.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(option, color = Color.White, fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                                                if (selected) {
                                                    Text("✓", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            if (i < archiveTypes.lastIndex) {
                                                HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    currentScreen == AppScreen.NEW_LIST -> {
                        val firstTabFocus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { runCatching { firstTabFocus.requestFocus() } }

                        Column(
                            modifier = safeInsetsModifier
                                .background(bgDark)
                                .padding(18.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("QR Kod ile Liste Gönder", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(onClick = { loginTab = 1 }) { Text("M3U", color = focusCyan) }
                                    TextButton(onClick = { loginTab = 0 }) { Text("Xtream", color = focusCyan) }
                                    TextButton(onClick = { currentScreen = AppScreen.WELCOME }) { Text("Geri", color = Color.White) }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(cardDark)
                                    .border(1.dp, borderDark, RoundedCornerShape(14.dp))
                                    .padding(20.dp)
                            ) {
                                Text("Aynı ağdaki telefondan okut:", color = textMuted, fontSize = 12.sp)
                                Text(qrUrl, color = focusCyan, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
                                val bmp = remember(qrUrl) { generateQrBitmap(qrUrl) }
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "QR Kod",
                                    modifier = Modifier
                                        .focusRequester(firstTabFocus)
                                        .size(210.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White)
                                        .padding(6.dp)
                                )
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
                                    modifier = Modifier
                                        .weight(1f)
                                        .horizontalScroll(rememberScrollState())
                                ) {
                                    Text(
                                        text = "TELEVIZO",
                                        color = Color.White,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = if (isCompactPhone) 15.sp else 18.sp,
                                        modifier = Modifier.clickable { currentScreen = AppScreen.WELCOME }
                                    )
                                    listOf("Kanallar", "Filmler", "Diziler").forEach { tab ->
                                        val isSel = navSection == tab
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier
                                                .clickable {
                                                    navSection = tab
                                                    selectedCategory = "Tümü"
                                                    showCategoryGrid = true
                                                }
                                                .padding(horizontal = if (isCompactPhone) 6.dp else 12.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = tab,
                                                color = if (isSel) Color.White else Color(0xFFCBD5E1),
                                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                                fontSize = if (isCompactPhone) 13.sp else 15.sp
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Box(
                                                modifier = Modifier
                                                    .width(if (isCompactPhone) 58.dp else 88.dp)
                                                    .height(3.dp)
                                                    .background(if (isSel) Color.White else Color.Transparent)
                                            )
                                        }
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "🔍",
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        modifier = Modifier.clickable { showSearchBar = !showSearchBar }
                                    )
                                    Text(
                                        text = "⊞",
                                        color = if (showCategoryGrid) focusCyan else Color.White,
                                        fontSize = 18.sp,
                                        modifier = Modifier.clickable { showCategoryGrid = !showCategoryGrid }
                                    )
                                    Text(
                                        text = "⚙",
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        modifier = Modifier.clickable { currentScreen = AppScreen.SETTINGS }
                                    )
                                }
                            }

                            if (showSearchBar) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = { Text("Kanal, film veya dizi ara...") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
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
                                            Text(
                                                text = label,
                                                color = Color.White,
                                                fontSize = if (isCompactPhone) 13.sp else 15.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                                            )
                                            Text(
                                                text = count.toString(),
                                                color = Color(0xFFE2E8F0),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            } else if (!useSplitPlayer) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(210.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.5.dp, focusCyan, RoundedCornerShape(10.dp))
                                            .background(Color.Black)
                                            .clickable { isFullscreen = true }
                                    ) {
                                        AndroidView(
                                            factory = { ctx -> PlayerView(ctx).apply { player = exoPlayer } },
                                            update = { it.player = exoPlayer },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        Text(
                                            text = playerBadge,
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(6.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(accentBlue.copy(alpha = 0.85f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                        Text(
                                            text = "TAM EKRAN",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(6.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(cardDark.copy(alpha = 0.85f))
                                                .clickable { isFullscreen = true }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }

                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(cardDark)
                                            .border(1.dp, borderDark, RoundedCornerShape(10.dp))
                                            .padding(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 6.dp, vertical = 4.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "← $selectedCategory (${visibleItems.size})",
                                                color = focusCyan,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.clickable { showCategoryGrid = true }
                                            )
                                            Text(
                                                text = "Kategoriler",
                                                color = Color.White,
                                                fontSize = 10.sp,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(accentBlue)
                                                    .clickable { showCategoryGrid = true }
                                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                                            itemsIndexed(visibleItems) { index, item ->
                                                val isFav = favoriteUrls.contains(item.url)
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable { handleItemSelect(item) }
                                                        .padding(horizontal = 8.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text("${index + 1}", color = focusCyan, fontSize = 11.sp, modifier = Modifier.width(30.dp))
                                                    Text(item.name, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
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
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(0.58f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(cardDark)
                                            .border(1.dp, borderDark, RoundedCornerShape(10.dp))
                                            .padding(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "← $navSection / $selectedCategory (${visibleItems.size})",
                                                color = focusCyan,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.clickable { showCategoryGrid = true }
                                            )
                                            Text(
                                                text = "Kategoriler",
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(accentBlue)
                                                    .clickable { showCategoryGrid = true }
                                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                        LazyColumn(
                                            modifier = Modifier.fillMaxSize(),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            itemsIndexed(visibleItems) { index, item ->
                                                var rowFocused by remember { mutableStateOf(false) }
                                                var starFocused by remember { mutableStateOf(false) }
                                                val selected = item.url == activeItem?.url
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
                                                        .clickable { handleItemSelect(item) }
                                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = "${index + 1}",
                                                        color = if (rowFocused || selected) Color.White else focusCyan,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.width(34.dp)
                                                    )
                                                    Text(
                                                        text = item.name,
                                                        color = Color.White,
                                                        fontSize = 12.sp,
                                                        fontWeight = if (rowFocused || selected) FontWeight.Bold else FontWeight.Normal,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    Text(
                                                        text = if (isFav) "★" else "☆",
                                                        color = if (starFocused) Color(0xFFFDE047) else Color.White,
                                                        fontSize = 14.sp,
                                                        modifier = Modifier
                                                            .padding(start = 6.dp)
                                                            .onFocusChanged { starFocused = it.isFocused }
                                                            .focusable()
                                                            .clickable {
                                                                val next = if (isFav) favoriteUrls - item.url else favoriteUrls + item.url
                                                                saveFavorites(next)
                                                            }
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Column(
                                        modifier = Modifier
                                            .weight(0.42f)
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
                                                .height(185.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .border(1.5.dp, focusCyan, RoundedCornerShape(8.dp))
                                                .background(Color.Black)
                                                .clickable { isFullscreen = true }
                                        ) {
                                            AndroidView(
                                                factory = { ctx -> PlayerView(ctx).apply { player = exoPlayer } },
                                                update = { it.player = exoPlayer },
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Text(
                                                text = playerBadge,
                                                color = Color.White,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .align(Alignment.TopStart)
                                                    .padding(6.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(accentBlue.copy(alpha = 0.85f))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                            var fsFocused by remember { mutableStateOf(false) }
                                            Text(
                                                text = "TAM EKRAN",
                                                color = Color.White,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(6.dp)
                                                    .onFocusChanged { fsFocused = it.isFocused }
                                                    .focusable()
                                                    .tvFocusHighlight(isFocused = fsFocused, idleBg = cardDark.copy(alpha = 0.85f), cornerRadius = 6)
                                                    .clickable { isFullscreen = true }
                                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(bgDark)
                                                .padding(8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            PosterImage(
                                                url = activeItem?.poster.orEmpty(),
                                                httpClient = httpClient,
                                                modifier = Modifier.width(78.dp).fillMaxHeight()
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = activeItem?.name ?: "Yayın seçilmedi",
                                                    color = Color.White,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 13.sp,
                                                    maxLines = 2
                                                )
                                                Text(
                                                    text = activeItem?.group.orEmpty(),
                                                    color = focusCyan,
                                                    fontSize = 11.sp,
                                                    maxLines = 1
                                                )
                                                Spacer(Modifier.height(4.dp))
                                                Text(
                                                    text = activeItem?.plot?.takeIf { it.isNotBlank() } ?: status,
                                                    color = textMuted,
                                                    fontSize = 11.sp,
                                                    maxLines = 4
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (showEpisodesDialog) {
                            AlertDialog(
                                onDismissRequest = { showEpisodesDialog = false },
                                containerColor = cardDark,
                                title = { Text(selectedSeriesName, color = Color.White, fontSize = 15.sp) },
                                text = {
                                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                                        itemsIndexed(episodes) { _, ep ->
                                            ListItem(
                                                headlineContent = { Text(ep.title, color = Color.White, fontSize = 13.sp) },
                                                supportingContent = {
                                                    if (ep.plot.isNotBlank()) Text(ep.plot, color = textMuted, fontSize = 11.sp, maxLines = 2)
                                                },
                                                modifier = Modifier.clickable {
                                                    showEpisodesDialog = false
                                                    playUrl(ep.url, ep.title, activeItem?.poster.orEmpty(), selectedSeriesName)
                                                }
                                            )
                                        }
                                    }
                                },
                                confirmButton = {
                                    TextButton(onClick = { showEpisodesDialog = false }) { Text("Kapat") }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
