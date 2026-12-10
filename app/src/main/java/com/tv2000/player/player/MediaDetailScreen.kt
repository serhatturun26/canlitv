package com.tv2000.player.player

import android.app.Activity
import android.content.Context
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.tv2000.player.model.MediaType
import com.tv2000.player.model.SeriesEpisode
import com.tv2000.player.model.TvChannel
import com.tv2000.player.model.XtreamConfig
import com.tv2000.player.parser.PlaylistParser

@OptIn(UnstableApi::class)
private fun buildDetailPlayer(context: Context, skipMtkHevc: Boolean): ExoPlayer {
    val codecSelector = MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
        val defaultList = MediaCodecSelector.DEFAULT.getDecoderInfos(
            mimeType,
            requiresSecureDecoder,
            requiresTunnelingDecoder
        )
        if (!skipMtkHevc || mimeType != "video/hevc") {
            defaultList
        } else {
            val filtered = defaultList.filterNot { info: MediaCodecInfo ->
                info.name.contains("mtk.hevc", ignoreCase = true) ||
                    info.name.contains("c2.mtk", ignoreCase = true)
            }
            filtered.ifEmpty { defaultList }
        }
    }

    val renderersFactory = DefaultRenderersFactory(context)
        .setEnableDecoderFallback(true)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
        .setMediaCodecSelector(codecSelector)

    return ExoPlayer.Builder(context, renderersFactory).build().apply {
        playWhenReady = true
    }
}

@OptIn(UnstableApi::class)
@Composable
fun MediaDetailScreen(
    item: TvChannel,
    xtreamConfig: XtreamConfig,
    onBack: () -> Unit,
    onPlaybackStarted: (id: String, title: String, streamUrl: String) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity

    var releaseYear by remember(item.id) { mutableStateOf(item.releaseYear) }
    var rating by remember(item.id) { mutableStateOf(item.rating) }
    var plot by remember(item.id) { mutableStateOf(item.plot) }

    var episodes by remember { mutableStateOf<List<SeriesEpisode>>(emptyList()) }
    var selectedSeason by remember { mutableStateOf<Int?>(null) }
    var isLoadingMeta by remember { mutableStateOf(true) }
    var detailError by remember { mutableStateOf<String?>(null) }

    var playingUrl by remember {
        mutableStateOf(if (item.mediaType == MediaType.MOVIE) item.streamUrl else "")
    }
    var playingTitle by remember { mutableStateOf(item.name) }
    var playingEpisodeId by remember { mutableStateOf<String?>(null) }
    var isPlayerExpanded by remember { mutableStateOf(false) }
    var skipMtkHevc by remember { mutableStateOf(false) }
    var playerGeneration by remember { mutableIntStateOf(0) }
    var playerStatus by remember {
        mutableStateOf(
            if (item.mediaType == MediaType.MOVIE) "Oynatmak için başlatın veya seçin."
            else "Bölüm seçin ve oynatın."
        )
    }

    var isBackFocused by remember { mutableStateOf(false) }
    var isExpandFocused by remember { mutableStateOf(false) }
    var isPlayBtnFocused by remember { mutableStateOf(false) }

    val seasons = remember(episodes) {
        episodes.map { it.season }.distinct().sorted()
    }

    val visibleEpisodes = remember(episodes, selectedSeason) {
        val activeSeason = selectedSeason
        if (activeSeason == null) episodes
        else episodes.filter { it.season == activeSeason }
    }

    val detailPlayer = remember(playerGeneration) {
        buildDetailPlayer(context, skipMtkHevc = skipMtkHevc)
    }

    fun startStream(id: String, title: String, url: String) {
        if (url.isBlank()) return
        playingEpisodeId = id
        playingTitle = title
        playingUrl = url
        playerStatus = "Yükleniyor: $title"
        onPlaybackStarted(id, title, url)
        detailPlayer.setMediaItem(MediaItem.fromUri(url))
        detailPlayer.prepare()
        detailPlayer.play()
    }

    LaunchedEffect(playerGeneration, playingUrl) {
        if (playerGeneration > 0 && playingUrl.isNotBlank()) {
            detailPlayer.setMediaItem(MediaItem.fromUri(playingUrl))
            detailPlayer.prepare()
            detailPlayer.play()
        }
    }

    LaunchedEffect(item.id) {
        isLoadingMeta = true
        detailError = null
        selectedSeason = null
        isPlayerExpanded = false
        skipMtkHevc = false
        try {
            when (item.mediaType) {
                MediaType.SERIES -> {
                    val seriesId = item.seriesId
                    if (seriesId != null) {
                        val detail = PlaylistParser.loadSeriesDetail(xtreamConfig, seriesId)
                        releaseYear = detail.meta.releaseYear ?: releaseYear
                        rating = detail.meta.rating ?: rating
                        plot = detail.meta.plot ?: plot
                        episodes = detail.episodes
                        selectedSeason = detail.episodes.map { it.season }.distinct().sorted().firstOrNull()
                        if (detail.episodes.isEmpty()) {
                            detailError = "Bu dizi için bölüm bilgisi bulunamadı."
                        }
                    }
                }
                MediaType.MOVIE -> {
                    val vodId = item.id.removePrefix("xt_vod_").toIntOrNull()
                    if (vodId != null && (releaseYear == null || rating == null || plot == null)) {
                        val meta = PlaylistParser.loadMovieMeta(xtreamConfig, vodId)
                        releaseYear = releaseYear ?: meta.releaseYear
                        rating = rating ?: meta.rating
                        plot = plot ?: meta.plot
                    }
                }
                MediaType.LIVE -> Unit
            }
        } catch (_: Exception) {
            if (item.mediaType == MediaType.SERIES) {
                detailError = "Dizi detayları yüklenirken hata oluştu."
            }
        } finally {
            isLoadingMeta = false
        }
    }

    DisposableEffect(detailPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val reason = error.cause?.message ?: error.message ?: ""
                val isMtkHevcFail = reason.contains("c2.mtk.hevc.decoder", ignoreCase = true) ||
                    reason.contains("mtk.hevc", ignoreCase = true)

                if (isMtkHevcFail && !skipMtkHevc && playingUrl.isNotBlank()) {
                    skipMtkHevc = true
                    playerStatus = "MediaTek HEVC çözücü atlanıyor, alternatif çözücü deneniyor..."
                    playerGeneration++
                    return
                }

                playerStatus = if (reason.isNotBlank()) {
                    "Yayın hatası: ${error.errorCodeName} ($reason)"
                } else {
                    "Yayın hatası: ${error.errorCodeName}"
                }
                activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    playerStatus = "Oynatılıyor: $playingTitle"
                } else {
                    activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
        detailPlayer.addListener(listener)

        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            detailPlayer.removeListener(listener)
            detailPlayer.release()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0B0F17), Color(0xFF090C12))
                )
            )
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isBackFocused) Color(0xFF1C2434) else Color(0xFF141923))
                        .border(
                            width = if (isBackFocused) 2.dp else 1.dp,
                            color = if (isBackFocused) Color(0xFFF59E0B) else Color(0xFF263042),
                            shape = RoundedCornerShape(10.dp)
                        )
                        .onFocusChanged { isBackFocused = it.isFocused }
                        .focusable()
                        .clickable(onClick = onBack)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Geri",
                            tint = Color(0xFFF59E0B)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Listeye Dön",
                            color = Color(0xFFF8FAFC),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (item.mediaType == MediaType.MOVIE) "Film Detayı" else "Dizi Detayı",
                    color = Color(0xFF94A3B8),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (playingUrl.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isExpandFocused) Color(0xFF1C2434) else Color(0xFF141923))
                        .border(
                            width = if (isExpandFocused) 2.dp else 1.dp,
                            color = if (isExpandFocused) Color(0xFFF59E0B) else Color(0xFF38BDF8),
                            shape = RoundedCornerShape(10.dp)
                        )
                        .onFocusChanged { isExpandFocused = it.isFocused }
                        .focusable()
                        .clickable { isPlayerExpanded = !isPlayerExpanded }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isPlayerExpanded) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            contentDescription = null,
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isPlayerExpanded) "Küçült" else "Büyüt",
                            color = Color(0xFFF8FAFC),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        if (playingUrl.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isPlayerExpanded) Modifier.weight(1f) else Modifier.height(205.dp)
                    )
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black)
                    .border(1.5.dp, Color(0xFF38BDF8), RoundedCornerShape(14.dp))
            ) {
                AndroidView(
                    factory = { ctx: Context ->
                        PlayerView(ctx).apply {
                            player = detailPlayer
                            useController = true
                            keepScreenOn = true
                            setFullscreenButtonClickListener { isFull ->
                                isPlayerExpanded = isFull
                            }
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    update = { playerView ->
                        playerView.player = detailPlayer
                        playerView.keepScreenOn = true
                        playerView.setFullscreenButtonClickListener { isFull ->
                            isPlayerExpanded = isFull
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = playerStatus,
                color = Color(0xFF38BDF8),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

        if (!isPlayerExpanded) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF141923),
                border = BorderStroke(1.dp, Color(0xFF263042)),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (item.mediaType == MediaType.MOVIE) {
                            Modifier.weight(1f)
                        } else {
                            Modifier
                        }
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .width(96.dp)
                                .height(138.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF1C2434))
                        ) {
                            if (!item.logoUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = item.logoUrl,
                                    contentDescription = item.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = if (item.mediaType == MediaType.MOVIE) Icons.Default.Movie else Icons.Default.VideoLibrary,
                                    contentDescription = null,
                                    tint = Color(0xFFF59E0B),
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.name,
                                color = Color(0xFFF8FAFC),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Kategori: ${item.group}",
                                color = Color(0xFF38BDF8),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val yearVal = releaseYear
                                if (!yearVal.isNullOrBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color(0xFF1C2434)
                                    ) {
                                        Text(
                                            text = "Yıl: $yearVal",
                                            color = Color(0xFFF8FAFC),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                val ratingVal = rating
                                if (!ratingVal.isNullOrBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color(0xFFF59E0B).copy(alpha = 0.18f)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Star,
                                                contentDescription = null,
                                                tint = Color(0xFFF59E0B),
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Puan: $ratingVal",
                                                color = Color(0xFFF59E0B),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            if (item.mediaType == MediaType.MOVIE) {
                                val formatInfo = item.containerExtension?.uppercase() ?: "YAYIN"
                                Text(
                                    text = "Format: $formatInfo",
                                    color = Color(0xFF94A3B8),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Button(
                                    onClick = { startStream(item.id, item.name, item.streamUrl) },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFF59E0B),
                                        contentColor = Color(0xFF090C12)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .onFocusChanged { isPlayBtnFocused = it.isFocused }
                                        .then(
                                            if (isPlayBtnFocused) {
                                                Modifier.border(2.dp, Color(0xFF38BDF8), RoundedCornerShape(10.dp))
                                            } else {
                                                Modifier
                                            }
                                        )
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Filmi Oynat", fontWeight = FontWeight.Bold)
                                }
                            } else {
                                Text(
                                    text = if (isLoadingMeta && episodes.isEmpty()) {
                                        "Sezon ve bölümler yükleniyor..."
                                    } else {
                                        "Sezon: ${seasons.size}  •  Bölüm: ${episodes.size}"
                                    },
                                    color = Color(0xFF94A3B8),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Özet",
                        color = Color(0xFFF59E0B),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))

                    val plotText: String = when {
                        !plot.isNullOrBlank() -> plot.orEmpty()
                        isLoadingMeta -> "Özet bilgisi yükleniyor..."
                        else -> "Bu içerik için özet bilgisi bulunmuyor."
                    }
                    Text(
                        text = plotText,
                        color = Color(0xFFCBD5E1),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            if (item.mediaType == MediaType.SERIES) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Bölümler",
                    color = Color(0xFFF8FAFC),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                if (seasons.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(seasons, key = { it }) { seasonNum ->
                            val isSelectedSeason = selectedSeason == seasonNum
                            var isSeasonFocused by remember { mutableStateOf(false) }

                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(
                                        when {
                                            isSelectedSeason -> Color(0xFFF59E0B)
                                            isSeasonFocused -> Color(0xFF1C2434)
                                            else -> Color(0xFF141923)
                                        }
                                    )
                                    .border(
                                        width = if (isSeasonFocused) 2.dp else 1.dp,
                                        color = if (isSeasonFocused) Color(0xFF38BDF8) else Color(0xFF263042),
                                        shape = RoundedCornerShape(18.dp)
                                    )
                                    .onFocusChanged { isSeasonFocused = it.isFocused }
                                    .focusable()
                                    .clickable { selectedSeason = seasonNum }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "Sezon $seasonNum",
                                    color = if (isSelectedSeason) Color(0xFF090C12) else Color(0xFFF8FAFC),
                                    fontWeight = if (isSelectedSeason || isSeasonFocused) FontWeight.Bold else FontWeight.Medium,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                when {
                    isLoadingMeta && episodes.isEmpty() -> {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            CircularProgressIndicator(color = Color(0xFFF59E0B))
                        }
                    }
                    detailError != null && episodes.isEmpty() -> {
                        Text(
                            text = detailError.orEmpty(),
                            color = Color(0xFF94A3B8),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(visibleEpisodes, key = { it.id }) { ep ->
                                val epId = "ep_${ep.id}"
                                val isSelected = playingEpisodeId == epId
                                var isFocused by remember { mutableStateOf(false) }

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = when {
                                        isFocused -> Color(0xFF1C2434)
                                        isSelected -> Color(0xFF132A3A)
                                        else -> Color(0xFF141923)
                                    },
                                    border = BorderStroke(
                                        width = if (isFocused) 2.5.dp else 1.dp,
                                        color = when {
                                            isFocused -> Color(0xFFF59E0B)
                                            isSelected -> Color(0xFF38BDF8)
                                            else -> Color(0xFF263042)
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onFocusChanged { isFocused = it.isFocused }
                                        .focusable()
                                        .clickable { startStream(epId, "${item.name} - ${ep.title}", ep.streamUrl) }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            tint = if (isSelected || isFocused) Color(0xFFF59E0B) else Color(0xFF38BDF8)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = ep.title,
                                                color = Color(0xFFF8FAFC),
                                                fontWeight = if (isSelected || isFocused) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "Sezon ${ep.season} • Bölüm ${ep.episodeNum}",
                                                color = Color(0xFF94A3B8),
                                                style = MaterialTheme.typography.bodySmall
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
