package com.tv2000.player.player

import android.app.Activity
import android.content.Context
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.tv2000.player.storage.TvStorage
import java.util.Locale
import kotlin.math.roundToInt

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

private fun ratingToStars(rawRating: String?): Int {
    if (rawRating.isNullOrBlank()) return 4
    val cleaned = rawRating.replace(",", ".").trim()
    val num = cleaned.toFloatOrNull() ?: return 4
    return if (num > 5f) {
        ((num / 10f) * 5f).roundToInt().coerceIn(1, 5)
    } else {
        num.roundToInt().coerceIn(1, 5)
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
    var genreText by remember(item.id) { mutableStateOf(item.group.takeIf { it.isNotBlank() }) }
    var ageRating by remember(item.id) { mutableStateOf<String?>(null) }
    var directorText by remember(item.id) { mutableStateOf<String?>(null) }
    var castText by remember(item.id) { mutableStateOf<String?>(null) }

    var isFavorite by remember(item.id) {
        mutableStateOf(TvStorage.getFavoriteIds(context).contains(item.id))
    }

    var episodes by remember { mutableStateOf<List<SeriesEpisode>>(emptyList()) }
    var selectedSeason by remember { mutableStateOf<Int?>(null) }
    var isLoadingMeta by remember { mutableStateOf(true) }
    var detailError by remember { mutableStateOf<String?>(null) }

    var playingUrl by remember { mutableStateOf("") }
    var playingTitle by remember { mutableStateOf(item.name) }
    var playingEpisodeId by remember { mutableStateOf<String?>(null) }
    var isFullscreenPlayback by remember { mutableStateOf(false) }
    var skipMtkHevc by remember { mutableStateOf(false) }
    var playerGeneration by remember { mutableIntStateOf(0) }
    var playerStatus by remember { mutableStateOf("") }

    var isFavFocused by remember { mutableStateOf(false) }
    var isPlayFocused by remember { mutableStateOf(false) }
    val playFocusRequester = remember { FocusRequester() }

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
        isFullscreenPlayback = true
        playerStatus = "Yükleniyor: $title"
        onPlaybackStarted(id, title, url)
        detailPlayer.setMediaItem(MediaItem.fromUri(url))
        detailPlayer.prepare()
        detailPlayer.play()
    }

    fun exitPlaybackToDetail() {
        detailPlayer.stop()
        isFullscreenPlayback = false
        activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // Kumanda Geri tuşu: Oynatıcı açıksa detay ekranına, detay ekranındaysa listeye döner
    BackHandler {
        if (isFullscreenPlayback) {
            exitPlaybackToDetail()
        } else {
            onBack()
        }
    }

    LaunchedEffect(playerGeneration, playingUrl) {
        if (playerGeneration > 0 && playingUrl.isNotBlank() && isFullscreenPlayback) {
            detailPlayer.setMediaItem(MediaItem.fromUri(playingUrl))
            detailPlayer.prepare()
            detailPlayer.play()
        }
    }

    LaunchedEffect(item.id) {
        isLoadingMeta = true
        detailError = null
        selectedSeason = null
        isFullscreenPlayback = false
        skipMtkHevc = false
        runCatching { playFocusRequester.requestFocus() }
        try {
            when (item.mediaType) {
                MediaType.SERIES -> {
                    val seriesId = item.seriesId
                    if (seriesId != null) {
                        val full = PlaylistParser.loadSeriesFullDetail(xtreamConfig, seriesId)
                        releaseYear = full.meta.releaseYear ?: releaseYear
                        rating = full.meta.rating ?: rating
                        plot = full.meta.plot ?: plot
                        genreText = full.genre ?: genreText
                        ageRating = full.ageRating
                        directorText = full.director
                        castText = full.cast
                        episodes = full.episodes
                        selectedSeason = full.episodes.map { it.season }.distinct().sorted().firstOrNull()
                        if (full.episodes.isEmpty()) {
                            detailError = "Bu dizi için bölüm bilgisi bulunamadı."
                        }
                    }
                }
                MediaType.MOVIE -> {
                    val vodId = item.id.removePrefix("xt_vod_").toIntOrNull()
                    if (vodId != null) {
                        val full = PlaylistParser.loadMovieFullDetail(xtreamConfig, vodId)
                        releaseYear = full.meta.releaseYear ?: releaseYear
                        rating = full.meta.rating ?: rating
                        plot = full.meta.plot ?: plot
                        genreText = full.genre ?: genreText
                        ageRating = full.ageRating
                        directorText = full.director
                        castText = full.cast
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
                if (isPlaying && isFullscreenPlayback) {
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

    // Tam ekran oynatma modu (OYNAT veya bölüm seçildiğinde açılır)
    if (isFullscreenPlayback && playingUrl.isNotBlank()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            AndroidView(
                factory = { ctx: Context ->
                    PlayerView(ctx).apply {
                        player = detailPlayer
                        useController = true
                        keepScreenOn = true
                        setFullscreenButtonClickListener { isFull ->
                            if (!isFull) exitPlaybackToDetail()
                        }
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { pv ->
                    pv.player = detailPlayer
                    pv.keepScreenOn = true
                },
                modifier = Modifier.fillMaxSize()
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(14.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xCC0B1324),
                    border = BorderStroke(1.dp, Color(0xFF38BDF8)),
                    modifier = Modifier.clickable { exitPlaybackToDetail() }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FullscreenExit,
                            contentDescription = "Detaya Dön",
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Detaya Dön",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Text(
                    text = playingTitle,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (playerStatus.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xCC090D16),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(14.dp)
                ) {
                    Text(
                        text = playerStatus,
                        color = Color(0xFFFBBF24),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
        return
    }

    // Görseldeki Film / Dizi Detay Sayfası:
    // Sol dikey büyük afiş + Sağda Başlık (Yıl), Tur, | Yıl | Yıldızlar, Yonetmen, Oyuncular, Yatay Çizgi, Özet + Sağ Alt FAVORİ EKLE / OYNAT
    val yearClean = releaseYear?.trim().orEmpty()
    val titleWithYear = remember(item.name, yearClean) {
        if (yearClean.isNotEmpty() && !item.name.contains(yearClean)) {
            "${item.name.uppercase(Locale.getDefault())} ($yearClean)"
        } else {
            item.name.uppercase(Locale.getDefault())
        }
    }
    val starCount = ratingToStars(rating)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        Color(0xFF050A18),
                        Color(0xFF0A1633),
                        Color(0xFF0F2654)
                    )
                )
            )
            .padding(horizontal = 26.dp, vertical = 20.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(26.dp),
            verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxSize()
        ) {
            // Sol dikey afiş kutusu
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(220.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFF101C36))
                    .border(1.dp, Color(0xFF28477A), RoundedCornerShape(4.dp))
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
                        tint = Color(0xFFFBBF24),
                        modifier = Modifier.size(54.dp)
                    )
                }
            }

            // Sağ içerik alanı
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                // Üst & Orta metin bloğu
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    Spacer(modifier = Modifier.height(6.dp))

                    // Büyük Başlık: TAD'IN SİHİRLİ LAMBASI (2026)
                    Text(
                        text = titleWithYear,
                        color = Color.White,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Tur satırı: Tur: Animasyon, Komedi, Aile
                    Text(
                        text = "Tur: ${genreText ?: if (item.mediaType == MediaType.MOVIE) "Film" else "Dizi"}",
                        color = Color(0xFFF1F5F9),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    // Ayraçlı yıl + yıldız puanı satırı: | 2026 | ★★★★
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val ageVal = ageRating?.trim().orEmpty()
                        if (ageVal.isNotEmpty()) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .border(1.dp, Color(0xFF94A3B8), RoundedCornerShape(2.dp))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = ageVal,
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height(18.dp)
                                    .background(Color(0xFFCBD5E1))
                            )
                        }

                        Box(
                            modifier = Modifier
                                .width(1.5.dp)
                                .height(18.dp)
                                .background(Color(0xFFCBD5E1))
                        )

                        Text(
                            text = yearClean.ifEmpty { "2026" },
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )

                        Box(
                            modifier = Modifier
                                .width(1.5.dp)
                                .height(18.dp)
                                .background(Color(0xFFCBD5E1))
                        )

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            for (i in 1..5) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = null,
                                    tint = if (i <= starCount) Color.White else Color(0xFF3B527A),
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Yönetmen satırı: Yonetmen:Enrique Gato
                    if (!directorText.isNullOrBlank()) {
                        Text(
                            text = "Yonetmen:${directorText.orEmpty()}",
                            color = Color(0xFFF1F5F9),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    // Oyuncu kadrosu satırı
                    if (!castText.isNullOrBlank()) {
                        Text(
                            text = castText.orEmpty(),
                            color = Color(0xFFE2E8F0),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    // Yatay ince beyaz/açık mavi çizgi
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = Color(0xFF94A3B8).copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Film / Dizi Özeti (tam paragraf)
                    val plotDisplay = when {
                        !plot.isNullOrBlank() -> plot.orEmpty()
                        isLoadingMeta -> "İçerik özeti yükleniyor..."
                        else -> "Bu içerik için özet bilgisi bulunmuyor."
                    }
                    Text(
                        text = plotDisplay,
                        color = Color(0xFFF8FAFC),
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp)
                    )

                    // Dizi ise sezon ve bölüm listesi
                    if (item.mediaType == MediaType.SERIES) {
                        Spacer(modifier = Modifier.height(12.dp))
                        if (isLoadingMeta && episodes.isEmpty()) {
                            Text(
                                text = "Sezon ve bölümler yükleniyor...",
                                color = Color(0xFF38BDF8),
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else if (detailError != null && episodes.isEmpty()) {
                            Text(
                                text = detailError.orEmpty(),
                                color = Color(0xFF94A3B8),
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else if (episodes.isNotEmpty()) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                            ) {
                                items(seasons, key = { it }) { sNum ->
                                    val active = selectedSeason == sNum
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (active) Color(0xFF22B8CF) else Color(0xFF13274A))
                                            .border(1.dp, Color(0xFF67E8F9), RoundedCornerShape(4.dp))
                                            .clickable { selectedSeason = sNum }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "Sezon $sNum",
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                }
                            }

                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 150.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                visibleEpisodes.forEach { ep ->
                                    val epKey = "ep_${ep.id}"
                                    val selected = playingEpisodeId == epKey
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = if (selected) Color(0xFF22B8CF).copy(alpha = 0.35f) else Color(0xFF0E1D3B),
                                        border = BorderStroke(1.dp, Color(0xFF2B497A)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                startStream(epKey, "${item.name} - ${ep.title}", ep.streamUrl)
                                            }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = null,
                                                tint = Color(0xFF67E8F9),
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = ep.title,
                                                color = Color.White,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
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

                Spacer(modifier = Modifier.height(12.dp))

                // Sağ en alttaki yan yana FAVORİ EKLE ve OYNAT butonları
                Row(
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .width(172.dp)
                            .height(44.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (isFavorite) Color(0xFF159BB5) else Color(0xFF22B8CF))
                            .border(
                                width = if (isFavFocused) 2.5.dp else 1.5.dp,
                                color = if (isFavFocused) Color.White else Color(0xFFA5F3FC),
                                shape = RoundedCornerShape(3.dp)
                            )
                            .onFocusChanged { isFavFocused = it.isFocused }
                            .focusable()
                            .clickable {
                                TvStorage.toggleFavorite(context, item.id)
                                isFavorite = TvStorage.getFavoriteIds(context).contains(item.id)
                            }
                    ) {
                        Text(
                            text = if (isFavorite) "FAVORİDE" else "FAVORİ EKLE",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    val playTargetUrl = when (item.mediaType) {
                        MediaType.MOVIE -> item.streamUrl
                        MediaType.SERIES -> visibleEpisodes.firstOrNull()?.streamUrl.orEmpty()
                        MediaType.LIVE -> item.streamUrl
                    }
                    val playTargetId = when (item.mediaType) {
                        MediaType.MOVIE -> item.id
                        MediaType.SERIES -> visibleEpisodes.firstOrNull()?.let { "ep_${it.id}" } ?: item.id
                        MediaType.LIVE -> item.id
                    }
                    val playTargetTitle = when (item.mediaType) {
                        MediaType.SERIES -> visibleEpisodes.firstOrNull()?.let { "${item.name} - ${it.title}" } ?: item.name
                        else -> item.name
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .width(172.dp)
                            .height(44.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0xFF22B8CF))
                            .border(
                                width = if (isPlayFocused) 2.5.dp else 1.5.dp,
                                color = if (isPlayFocused) Color.White else Color(0xFFA5F3FC),
                                shape = RoundedCornerShape(3.dp)
                            )
                            .focusRequester(playFocusRequester)
                            .onFocusChanged { isPlayFocused = it.isFocused }
                            .focusable()
                            .clickable(enabled = playTargetUrl.isNotBlank()) {
                                startStream(playTargetId, playTargetTitle, playTargetUrl)
                            }
                    ) {
                        Text(
                            text = "OYNAT",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}
