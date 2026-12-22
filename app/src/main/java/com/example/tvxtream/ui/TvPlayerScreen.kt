package com.example.tvxtream.ui

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.util.Base64
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.tvxtream.data.*
import com.example.tvxtream.network.XtreamApi
import com.google.gson.JsonElement
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID

private val TopBlue = Color(0xFF2B5B9A)
private val ScreenBg = Color(0xFF363636)
private val CardBg = Color(0xFF444444)
private val AccentGold = Color(0xFFF5C518)
private val ActiveBlue = Color(0xFF3B82B6)

private enum class ScreenRoute {
    PLAYLISTS,
    ADD_XTREAM,
    ADD_URL,
    CATALOG
}

private enum class CatalogTab(val label: String) {
    LIVE("CANLI"),
    SERIES("DİZİ"),
    VOD("SEÇ-İZLE")
}

private enum class PlayerMediaMode {
    LIVE,
    SERIES,
    VOD
}

private data class CategorySection(
    val id: String,
    val title: String
)

private data class CastMember(
    val name: String,
    val role: String? = null,
    val imageUrl: String? = null
)

private data class MediaTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val isSelected: Boolean
)

private data class VodDetailMeta(
    val name: String? = null,
    val plot: String? = null,
    val cast: String? = null,
    val actors: String? = null,
    val castMembers: List<CastMember> = emptyList(),
    val director: String? = null,
    val genre: String? = null,
    val releaseDate: String? = null,
    val duration: String? = null,
    val rating: String? = null,
    val cover: String? = null,
    val backdrop: String? = null,
    val audioLanguages: List<String> = emptyList(),
    val subtitleLanguages: List<String> = emptyList()
)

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

private fun normalizeImageUrl(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    return when {
        trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("/") -> "https://image.tmdb.org/t/p/w185$trimmed"
        else -> trimmed
    }
}

private fun decodeEpgTitle(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    return runCatching {
        val decoded = Base64.decode(raw, Base64.DEFAULT)
        val text = String(decoded, StandardCharsets.UTF_8).trim()
        if (text.isNotEmpty() && text.all { it.code >= 32 || it == '\n' }) text else raw
    }.getOrDefault(raw)
}

private fun formatMs(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

private fun languageCodeToLabel(codeOrName: String?): String? {
    val raw = codeOrName?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val lower = raw.lowercase(Locale.ROOT)
    if (lower == "und" || lower == "zxx" || lower == "mis") return null
    val locale = Locale.forLanguageTag(raw.replace("_", "-"))
    val display = locale.getDisplayLanguage(Locale("tr")).takeIf {
        it.isNotBlank() && !it.equals(raw, ignoreCase = true) && it.length > 1
    }
    return (display ?: raw).uppercase(Locale.ROOT)
}

private fun extractTitleLanguageTags(title: String?): List<String> {
    val t = title.orEmpty()
    val candidates = listOf(
        "TR" to listOf("[TR]", "(TR)", "TR:", "TURKCE", "TÜRKÇE", "DUBLAJ"),
        "EN" to listOf("[EN]", "(EN)", "ENG", "ENGLISH"),
        "DE" to listOf("[DE]", "(DE)", "GER", "ALMANCA"),
        "FR" to listOf("[FR]", "(FR)", "FRA"),
        "AR" to listOf("[AR]", "(AR)", "ARABIC"),
        "MULTI" to listOf("MULTI", "DUAL", " DUAL ")
    )
    return candidates.filter { (_, keys) ->
        keys.any { k -> t.contains(k, ignoreCase = true) }
    }.map { it.first }
}

private fun jsonToLanguageList(el: JsonElement?): List<String> {
    if (el == null || el.isJsonNull) return emptyList()
    return when {
        el.isJsonPrimitive -> el.asString
            .split(",", "/", ";", "|", " ")
            .mapNotNull { languageCodeToLabel(it) }
            .distinct()
        el.isJsonArray -> el.asJsonArray.mapNotNull { item ->
            when {
                item == null || item.isJsonNull -> null
                item.isJsonPrimitive -> languageCodeToLabel(item.asString)
                item.isJsonObject -> {
                    val obj = item.asJsonObject
                    val code = listOf("lang", "language", "code", "iso_639_1", "name")
                        .firstNotNullOfOrNull { k ->
                            obj.get(k)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString
                        }
                    languageCodeToLabel(code)
                }
                else -> null
            }
        }.distinct()
        else -> emptyList()
    }
}

private fun jsonToDisplayText(el: JsonElement?): String? {
    if (el == null || el.isJsonNull) return null
    return when {
        el.isJsonPrimitive -> el.asString.trim().takeIf { it.isNotEmpty() }
        el.isJsonArray -> el.asJsonArray
            .mapNotNull { item ->
                when {
                    item == null || item.isJsonNull -> null
                    item.isJsonPrimitive -> item.asString.trim().takeIf { it.isNotEmpty() }
                    item.isJsonObject -> {
                        val obj = item.asJsonObject
                        listOf("name", "actor", "title")
                            .firstNotNullOfOrNull { k ->
                                obj.get(k)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.trim()
                            }
                    }
                    else -> null
                }
            }
            .distinct()
            .joinToString(", ")
            .takeIf { it.isNotEmpty() }
        el.isJsonObject -> {
            val obj = el.asJsonObject
            listOf("actors", "cast", "starring", "name")
                .mapNotNull { k -> jsonToDisplayText(obj.get(k)) }
                .distinct()
                .joinToString(", ")
                .takeIf { it.isNotEmpty() }
        }
        else -> null
    }
}

private fun extractCastMembers(vararg sources: JsonElement?): List<CastMember> {
    val result = linkedMapOf<String, CastMember>()

    fun addMember(name: String?, role: String?, rawImage: String?) {
        val cleanName = name?.trim().orEmpty()
        if (cleanName.isEmpty()) return
        val key = cleanName.lowercase()
        val img = normalizeImageUrl(rawImage)
        val existing = result[key]
        if (existing == null) {
            result[key] = CastMember(
                name = cleanName,
                role = role?.trim()?.takeIf { it.isNotEmpty() },
                imageUrl = img
            )
        } else {
            result[key] = existing.copy(
                role = existing.role ?: role?.trim()?.takeIf { it.isNotEmpty() },
                imageUrl = existing.imageUrl ?: img
            )
        }
    }

    fun parseElement(el: JsonElement?) {
        if (el == null || el.isJsonNull) return
        when {
            el.isJsonPrimitive -> {
                el.asString
                    .split(",", "/", ";")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { addMember(it, null, null) }
            }
            el.isJsonArray -> {
                el.asJsonArray.forEach { item -> parseElement(item) }
            }
            el.isJsonObject -> {
                val obj = el.asJsonObject
                val name = listOf("name", "actor", "original_name", "title")
                    .firstNotNullOfOrNull { k ->
                        obj.get(k)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.trim()
                    }
                val role = listOf("character", "role", "job")
                    .firstNotNullOfOrNull { k ->
                        obj.get(k)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.trim()
                    }
                val img = listOf(
                    "profile_path",
                    "profilePath",
                    "image",
                    "avatar",
                    "photo",
                    "thumb",
                    "picture",
                    "url"
                ).firstNotNullOfOrNull { k ->
                    obj.get(k)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.trim()
                }

                if (!name.isNullOrBlank()) {
                    addMember(name, role, img)
                } else {
                    listOf("cast", "actors", "starring", "credits")
                        .forEach { k -> parseElement(obj.get(k)) }
                }
            }
        }
    }

    sources.forEach { parseElement(it) }
    return result.values.toList()
}

private fun readPropString(obj: Any?, vararg names: String): String? {
    if (obj == null) return null
    val cls = obj.javaClass
    for (name in names) {
        val v = runCatching {
            val m = cls.methods.firstOrNull {
                it.name.equals(name, ignoreCase = true) && it.parameterCount == 0
            }
            if (m != null) {
                m.invoke(obj)
            } else {
                val field = cls.declaredFields.firstOrNull {
                    it.name.replace("_", "").equals(name.replace("_", ""), ignoreCase = true)
                }
                field?.apply { isAccessible = true }?.get(obj)
            }
        }.getOrNull()
        if (v is JsonElement) {
            val s = jsonToDisplayText(v)
            if (!s.isNullOrBlank()) return s
        }
        if (v is String && v.isNotBlank()) return v.trim()
        if (v is Number && v.toDouble() != 0.0) return v.toString()
        if (v is List<*>) {
            val first = v.firstOrNull()?.toString()?.trim()
            if (!first.isNullOrBlank()) return first
        }
    }
    return null
}

private suspend fun fetchVodDetailSafe(profile: XtreamProfile, vodId: Int, fallbackName: String = ""): VodDetailMeta? {
    return runCatching {
        val res = XtreamApi.create(profile.host)
            .getVodInfo(profile.username, profile.password, vodId = vodId)
        val info = res.info
        val vodMovieData: Map<String, JsonElement>? = res.movieData

        val castStr = jsonToDisplayText(info?.cast)
            ?: jsonToDisplayText(vodMovieData?.get("cast"))
        val actorsStr = jsonToDisplayText(info?.actors)
            ?: jsonToDisplayText(info?.starring)
            ?: jsonToDisplayText(vodMovieData?.get("actors"))
            ?: jsonToDisplayText(vodMovieData?.get("starring"))

        val mergedActors = listOfNotNull(actorsStr, castStr)
            .flatMap { it.split(",", "/", ";") }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(", ")
            .ifBlank { null }

        val castMembers = extractCastMembers(
            info?.castImages,
            info?.actorsImages,
            info?.tmdbCast,
            info?.credits,
            info?.cast,
            info?.actors,
            info?.starring,
            vodMovieData?.get("cast"),
            vodMovieData?.get("actors"),
            vodMovieData?.get("starring")
        )

        val resolvedName = info?.name ?: jsonToDisplayText(vodMovieData?.get("name")) ?: fallbackName
        val audioFromApi = listOfNotNull(
            vodMovieData?.get("audio"),
            vodMovieData?.get("languages"),
            vodMovieData?.get("language")
        ).flatMap { jsonToLanguageList(it) }
        val audioLangs = (audioFromApi + extractTitleLanguageTags(resolvedName)).distinct()

        val subtitleLangs = listOfNotNull(
            vodMovieData?.get("subtitles"),
            vodMovieData?.get("subtitle")
        ).flatMap { jsonToLanguageList(it) }.distinct()

        VodDetailMeta(
            name = resolvedName.ifBlank { null },
            plot = info?.plot ?: info?.description ?: jsonToDisplayText(vodMovieData?.get("plot")),
            cast = castStr,
            actors = mergedActors,
            castMembers = castMembers,
            director = jsonToDisplayText(info?.director) ?: jsonToDisplayText(vodMovieData?.get("director")),
            genre = jsonToDisplayText(info?.genre) ?: jsonToDisplayText(vodMovieData?.get("genre")),
            releaseDate = info?.releaseDate ?: jsonToDisplayText(vodMovieData?.get("release_date")),
            duration = info?.duration ?: jsonToDisplayText(vodMovieData?.get("duration")),
            rating = jsonToDisplayText(info?.rating) ?: jsonToDisplayText(vodMovieData?.get("rating")),
            cover = normalizeImageUrl(info?.movieImage ?: info?.cover ?: jsonToDisplayText(vodMovieData?.get("stream_icon"))),
            backdrop = normalizeImageUrl(info?.backdropPath?.firstOrNull()),
            audioLanguages = audioLangs,
            subtitleLanguages = subtitleLangs
        )
    }.getOrNull()
}

private fun extractTrackOptions(tracks: Tracks, trackType: @C.TrackType Int): List<MediaTrackOption> {
    val list = mutableListOf<MediaTrackOption>()
    tracks.groups.forEachIndexed { groupIdx, group ->
        if (group.type != trackType) return@forEachIndexed
        val mediaGroup = group.mediaTrackGroup
        for (trackIdx in 0 until group.length) {
            val fmt = group.getTrackFormat(trackIdx)
            val lang = languageCodeToLabel(fmt.language) ?: "Varsayılan"
            val labelText = fmt.label?.takeIf { it.isNotBlank() }
            val chInfo = if (trackType == C.TRACK_TYPE_AUDIO && fmt.channelCount > 0) " (${fmt.channelCount}ch)" else ""
            val finalLabel = if (labelText != null && !labelText.equals(lang, ignoreCase = true)) {
                "$lang · $labelText$chInfo"
            } else {
                "$lang$chInfo"
            }
            list.add(
                MediaTrackOption(
                    groupIndex = groupIdx,
                    trackIndex = trackIdx,
                    label = finalLabel,
                    isSelected = group.isTrackSelected(trackIdx)
                )
            )
        }
    }
    return list
}

private fun applyPlayerWindowFlags(activity: Activity?, enabled: Boolean) {
    val act = activity ?: return
    runCatching {
        val window = act.window
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (enabled) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
private fun LanguageBadgesRow(audioLanguages: List<String>, subtitleLanguages: List<String>) {
    if (audioLanguages.isEmpty() && subtitleLanguages.isEmpty()) return
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(audioLanguages) { lang ->
            Surface(
                color = Color(0xFF1E3A5F),
                shape = RoundedCornerShape(4.dp),
                border = BorderStroke(1.dp, Color(0xFF60A5FA))
            ) {
                Text(
                    "Ses: $lang",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
        items(subtitleLanguages) { lang ->
            Surface(
                color = Color(0xFF2D2A1E),
                shape = RoundedCornerShape(4.dp),
                border = BorderStroke(1.dp, AccentGold)
            ) {
                Text(
                    "Altyazı: $lang",
                    color = AccentGold,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun CastStrip(members: List<CastMember>) {
    if (members.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Oyuncular", color = Color(0xFF9CA3AF), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(members, key = { it.name }) { member ->
                Column(
                    modifier = Modifier.width(78.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF3F3F46),
                        border = BorderStroke(1.dp, Color(0xFF6B7280)),
                        modifier = Modifier.size(64.dp)
                    ) {
                        LogoBox(url = member.imageUrl, title = member.name, size = 64.dp, fillWidth = true)
                    }
                    Text(
                        member.name,
                        color = Color(0xFFE5E7EB),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    if (!member.role.isNullOrBlank()) {
                        Text(
                            member.role,
                            color = Color(0xFF9CA3AF),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvPlayerScreen() {
    val context = LocalContext.current
    val activity = context as? Activity
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val scope = rememberCoroutineScope()
    val storage = remember { ProfileStorage(context) }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    var profiles by remember { mutableStateOf(storage.loadProfiles()) }
    var activeId by remember { mutableStateOf(storage.loadActiveProfileId()) }
    val activeProfile = profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()

    var importOptions by remember { mutableStateOf(storage.loadImportOptions()) }
    var favorites by remember { mutableStateOf(storage.loadFavorites()) }
    var history by remember { mutableStateOf(storage.loadHistory()) }

    var route by remember {
        mutableStateOf(if (profiles.isEmpty()) ScreenRoute.PLAYLISTS else ScreenRoute.CATALOG)
    }
    var activeTab by remember { mutableStateOf(CatalogTab.LIVE) }
    var expandedCategoryId by remember { mutableStateOf<String?>(null) }
    var showDrawer by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    var formHost by remember { mutableStateOf(activeProfile?.host ?: "") }
    var formUser by remember { mutableStateOf(activeProfile?.username ?: "") }
    var formPass by remember { mutableStateOf(activeProfile?.password ?: "") }
    var formTitle by remember { mutableStateOf(activeProfile?.title ?: "") }
    var formPasswordVisible by remember { mutableStateOf(false) }
    var formM3uUrl by remember { mutableStateOf("") }
    var formCatchHeaders by remember { mutableStateOf(false) }
    var formUserAgent by remember { mutableStateOf("") }

    var isLoading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    var liveCategories by remember { mutableStateOf<List<XtreamCategory>>(emptyList()) }
    var liveStreams by remember { mutableStateOf<List<LiveStreamItem>>(emptyList()) }
    val epgByStreamId = remember { mutableStateMapOf<Int, String>() }

    var seriesCategories by remember { mutableStateOf<List<XtreamCategory>>(emptyList()) }
    var seriesList by remember { mutableStateOf<List<SeriesItem>>(emptyList()) }
    var selectedSeries by remember { mutableStateOf<SeriesItem?>(null) }
    var selectedSeriesMeta by remember { mutableStateOf<SeriesInfoMeta?>(null) }
    val seriesSeasons = remember { mutableStateOf<List<Pair<String, List<SeriesEpisode>>>>(emptyList()) }
    var expandedSeasonKey by remember { mutableStateOf<String?>(null) }
    var plotExpanded by remember { mutableStateOf(false) }
    var loadingEpisodes by remember { mutableStateOf(false) }
    var playingEpisodeId by remember { mutableStateOf<String?>(null) }

    var vodCategories by remember { mutableStateOf<List<XtreamCategory>>(emptyList()) }
    var vodStreams by remember { mutableStateOf<List<VodStreamItem>>(emptyList()) }
    var selectedVod by remember { mutableStateOf<VodStreamItem?>(null) }
    var selectedVodMeta by remember { mutableStateOf<VodDetailMeta?>(null) }
    var loadingVodMeta by remember { mutableStateOf(false) }
    var vodPlotExpanded by remember { mutableStateOf(false) }

    var playerMode by remember { mutableStateOf(PlayerMediaMode.LIVE) }
    var playerVisible by remember { mutableStateOf(false) }
    var fillScreenZoom by remember { mutableStateOf(true) }
    var showDrawerInPlayer by remember { mutableStateOf(false) }
    var showControlsOverlay by remember { mutableStateOf(true) }
    var showTrackDialog by remember { mutableStateOf(false) }
    var audioTrackOptions by remember { mutableStateOf<List<MediaTrackOption>>(emptyList()) }
    var subtitleTrackOptions by remember { mutableStateOf<List<MediaTrackOption>>(emptyList()) }

    var playerErrorText by remember { mutableStateOf<String?>(null) }
    var nowPlayingTitle by remember { mutableStateOf("") }
    var nowPlayingSubtitle by remember { mutableStateOf("") }
    var nowPlayingFavKey by remember { mutableStateOf<String?>(null) }
    var currentLiveIndex by remember { mutableStateOf(-1) }
    var currentEpisodeFlatIndex by remember { mutableStateOf(-1) }
    var currentVodIndex by remember { mutableStateOf(-1) }
    var currentUrl by remember { mutableStateOf<String?>(null) }
    var fallbackUrl by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }
    var volumePercent by remember { mutableStateOf<Int?>(null) }

    val drawerLiveListState = rememberLazyListState()
    val drawerSeriesListState = rememberLazyListState()
    val drawerVodListState = rememberLazyListState()

    val trackSelector = remember {
        DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .setPreferredAudioLanguage("tr")
                    .setPreferredTextLanguage("tr")
                    .setExceedRendererCapabilitiesIfNecessary(true)
                    .setExceedAudioConstraintsIfNecessary(true)
                    .setExceedVideoConstraintsIfNecessary(true)
                    .setAllowAudioMixedMimeTypeAdaptiveness(true)
                    .setAllowVideoMixedMimeTypeAdaptiveness(true)
            )
        }
    }

    val exoPlayer = remember {
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .build()
            .apply { playWhenReady = true }
    }

    val flatSeriesEpisodes by remember {
        derivedStateOf {
            seriesSeasons.value.flatMap { (seasonKey, eps) -> eps.map { seasonKey to it } }
        }
    }

    fun refreshTracks(tracks: Tracks) {
        audioTrackOptions = extractTrackOptions(tracks, C.TRACK_TYPE_AUDIO)
        subtitleTrackOptions = extractTrackOptions(tracks, C.TRACK_TYPE_TEXT)
    }

    fun selectTrack(trackType: @C.TrackType Int, option: MediaTrackOption?) {
        val tracks = exoPlayer.currentTracks
        val builder = trackSelector.parameters.buildUpon()
        if (option == null) {
            builder.setTrackTypeDisabled(trackType, true)
        } else {
            builder.setTrackTypeDisabled(trackType, false)
            val group = tracks.groups.getOrNull(option.groupIndex)
            if (group != null) {
                builder.clearOverridesOfType(trackType)
                builder.addOverride(TrackSelectionOverride(group.mediaTrackGroup, listOf(option.trackIndex)))
            }
        }
        trackSelector.parameters = builder.build()
        refreshTracks(exoPlayer.currentTracks)
    }

    fun closePlayer() {
        playerErrorText = null
        showDrawerInPlayer = false
        showTrackDialog = false
        runCatching { exoPlayer.stop() }
        playerVisible = false
    }

    fun readVolumePercent(): Int {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return ((cur * 100f) / max).toInt().coerceIn(0, 100)
    }

    fun adjustVolume(direction: Int) {
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (direction > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            0
        )
        volumePercent = readVolumePercent()
    }

    LaunchedEffect(volumePercent) {
        if (volumePercent != null) {
            delay(1400)
            volumePercent = null
        }
    }

    LaunchedEffect(showDrawerInPlayer, playerMode, currentLiveIndex, currentEpisodeFlatIndex, currentVodIndex) {
        if (!showDrawerInPlayer) return@LaunchedEffect
        when (playerMode) {
            PlayerMediaMode.LIVE -> {
                if (currentLiveIndex in liveStreams.indices) {
                    drawerLiveListState.scrollToItem(currentLiveIndex)
                }
            }
            PlayerMediaMode.SERIES -> {
                if (currentEpisodeFlatIndex in flatSeriesEpisodes.indices) {
                    drawerSeriesListState.scrollToItem(currentEpisodeFlatIndex)
                }
            }
            PlayerMediaMode.VOD -> {
                if (currentVodIndex in vodStreams.indices) {
                    drawerVodListState.scrollToItem(currentVodIndex)
                }
            }
        }
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                refreshTracks(tracks)
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) playerErrorText = null
            }

            override fun onPlayerError(error: PlaybackException) {
                val alt = fallbackUrl
                if (alt != null && alt != currentUrl) {
                    fallbackUrl = null
                    playerErrorText = "Alternatif akış deneniyor..."
                    currentUrl = alt
                } else {
                    playerErrorText = when (error.errorCode) {
                        PlaybackException.ERROR_CODE_DECODING_FAILED,
                        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
                            "Codec/Decoder hatası (${error.errorCodeName}). Bu yayında ses veya görüntü çözülemedi."
                        else -> "Oynatma hatası: ${error.errorCodeName}"
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            runCatching { exoPlayer.release() }
            applyPlayerWindowFlags(activity, false)
            runCatching { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        }
    }

    DisposableEffect(playerVisible) {
        if (playerVisible) {
            runCatching { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
            applyPlayerWindowFlags(activity, true)
        } else {
            applyPlayerWindowFlags(activity, false)
            runCatching { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        }
        onDispose {
            if (playerVisible) {
                applyPlayerWindowFlags(activity, false)
            }
        }
    }

    LaunchedEffect(playerVisible) {
        while (playerVisible) {
            positionMs = runCatching { exoPlayer.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
            durationMs = runCatching { exoPlayer.duration.coerceAtLeast(0L) }.getOrDefault(0L)
            delay(500)
        }
    }

    LaunchedEffect(currentUrl) {
        val url = currentUrl ?: return@LaunchedEffect
        audioTrackOptions = emptyList()
        subtitleTrackOptions = emptyList()
        runCatching {
            exoPlayer.setMediaItem(MediaItem.fromUri(url))
            exoPlayer.prepare()
            exoPlayer.play()
        }.onFailure {
            playerErrorText = "Akış başlatılamadı"
        }
    }

    fun fetchEpg(profile: XtreamProfile, streamId: Int) {
        scope.launch {
            runCatching {
                val res = XtreamApi.create(profile.host)
                    .getShortEpg(profile.username, profile.password, streamId = streamId, limit = 1)
                val title = decodeEpgTitle(res.listings.firstOrNull()?.title)
                if (!title.isNullOrBlank()) {
                    epgByStreamId[streamId] = title
                }
            }
        }
    }

    fun loadCatalog(profile: XtreamProfile, opts: ImportOptions = importOptions) {
        scope.launch {
            isLoading = true
            statusText = ""
            liveCategories = emptyList()
            liveStreams = emptyList()
            seriesCategories = emptyList()
            seriesList = emptyList()
            selectedSeries = null
            selectedSeriesMeta = null
            seriesSeasons.value = emptyList()
            vodCategories = emptyList()
            vodStreams = emptyList()
            selectedVod = null
            selectedVodMeta = null
            expandedCategoryId = null

            runCatching {
                val api = XtreamApi.create(profile.host)
                if (opts.importLive) {
                    liveCategories = api.getLiveCategories(profile.username, profile.password)
                    liveStreams = api.getLiveStreams(profile.username, profile.password)
                    liveStreams.take(12).forEach { fetchEpg(profile, it.streamId) }
                }
                if (opts.importSeries) {
                    seriesCategories = api.getSeriesCategories(profile.username, profile.password)
                    seriesList = api.getSeries(profile.username, profile.password)
                }
                if (opts.importVod) {
                    vodCategories = api.getVodCategories(profile.username, profile.password)
                    vodStreams = api.getVodStreams(profile.username, profile.password)
                }
            }.onFailure { e ->
                statusText = "Bağlantı hatası: ${e.localizedMessage ?: "Sunucuya ulaşılamadı"}"
            }
            isLoading = false
        }
    }

    fun openVod(item: VodStreamItem) {
        val prof = activeProfile ?: return
        selectedVod = item
        selectedVodMeta = null
        vodPlotExpanded = false
        loadingVodMeta = true
        scope.launch {
            selectedVodMeta = fetchVodDetailSafe(prof, item.streamId, item.name)
            loadingVodMeta = false
        }
    }

    fun playLive(item: LiveStreamItem, index: Int? = null) {
        val prof = activeProfile ?: return
        val useTs = importOptions.streamFormat.equals("TS", ignoreCase = true)
        val ext1 = if (useTs) "ts" else "m3u8"
        val ext2 = if (useTs) "m3u8" else "ts"
        val url1 = "${prof.host}/live/${prof.username}/${prof.password}/${item.streamId}.$ext1"
        val url2 = "${prof.host}/live/${prof.username}/${prof.password}/${item.streamId}.$ext2"

        playerErrorText = null
        playerMode = PlayerMediaMode.LIVE
        val resolvedIndex = index ?: liveStreams.indexOfFirst { it.streamId == item.streamId }
        currentLiveIndex = resolvedIndex
        nowPlayingTitle = item.name
        nowPlayingSubtitle = epgByStreamId[item.streamId] ?: ""
        nowPlayingFavKey = "live_${item.streamId}"
        fallbackUrl = url2
        currentUrl = url1
        playerVisible = true
        showDrawerInPlayer = false
        showControlsOverlay = true

        if (resolvedIndex in liveStreams.indices) {
            scope.launch { drawerLiveListState.scrollToItem(resolvedIndex) }
        }

        history = storage.pushHistory(
            WatchHistoryItem(
                id = "live_${item.streamId}",
                title = item.name,
                subtitle = "Canlı · ${importOptions.streamFormat}",
                url = url1,
                fallbackUrl = url2,
                isLive = true,
                streamId = item.streamId
            )
        )
        fetchEpg(prof, item.streamId)
    }

    fun playVod(item: VodStreamItem, index: Int? = null) {
        val prof = activeProfile ?: return
        val ext = item.containerExtension?.ifBlank { "mp4" } ?: "mp4"
        val url = "${prof.host}/movie/${prof.username}/${prof.password}/${item.streamId}.$ext"
        playerErrorText = null
        playerMode = PlayerMediaMode.VOD
        selectedVod = item
        val resolvedIndex = index ?: vodStreams.indexOfFirst { it.streamId == item.streamId }
        currentVodIndex = resolvedIndex
        nowPlayingTitle = selectedVodMeta?.name ?: item.name
        nowPlayingSubtitle = (selectedVodMeta?.rating ?: item.rating)?.takeIf { it.isNotBlank() } ?: ""
        nowPlayingFavKey = "vod_${item.streamId}"
        fallbackUrl = null
        currentUrl = url
        playerVisible = true
        showDrawerInPlayer = false
        showControlsOverlay = true

        if (resolvedIndex in vodStreams.indices) {
            scope.launch { drawerVodListState.scrollToItem(resolvedIndex) }
        }

        history = storage.pushHistory(
            WatchHistoryItem(
                id = "vod_${item.streamId}",
                title = item.name,
                subtitle = "Film · ${ext.uppercase()}",
                url = url
            )
        )
    }

    fun openSeries(serie: SeriesItem) {
        val prof = activeProfile ?: return
        selectedSeries = serie
        selectedSeriesMeta = null
        seriesSeasons.value = emptyList()
        expandedSeasonKey = null
        plotExpanded = false
        loadingEpisodes = true
        scope.launch {
            runCatching {
                val info = XtreamApi.create(prof.host)
                    .getSeriesInfo(prof.username, prof.password, seriesId = serie.seriesId)
                selectedSeriesMeta = info.info
                val sorted = info.episodes.entries
                    .sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }
                    .map { it.key to it.value }
                seriesSeasons.value = sorted
            }
            loadingEpisodes = false
        }
    }

    fun playEpisode(serieName: String, season: String, ep: SeriesEpisode, flatIndex: Int? = null) {
        val prof = activeProfile ?: return
        val ext = ep.containerExtension?.ifBlank { "mp4" } ?: "mp4"
        val epTitle = ep.title.ifBlank { "Bölüm ${ep.episodeNum}" }
        val url = "${prof.host}/series/${prof.username}/${prof.password}/${ep.id}.$ext"
        playerErrorText = null
        playerMode = PlayerMediaMode.SERIES
        playingEpisodeId = ep.id
        val resolvedIndex = flatIndex ?: flatSeriesEpisodes.indexOfFirst { it.second.id == ep.id }
        currentEpisodeFlatIndex = resolvedIndex
        nowPlayingTitle = "$serieName | S${season.padStart(2, '0')}E${ep.episodeNum.toString().padStart(2, '0')}"
        nowPlayingSubtitle = epTitle
        nowPlayingFavKey = null
        fallbackUrl = null
        currentUrl = url
        playerVisible = true
        showDrawerInPlayer = false
        showControlsOverlay = true

        if (resolvedIndex in flatSeriesEpisodes.indices) {
            scope.launch { drawerSeriesListState.scrollToItem(resolvedIndex) }
        }

        history = storage.pushHistory(
            WatchHistoryItem(
                id = "ep_${ep.id}",
                title = "$serieName · S${season}B${ep.episodeNum} - $epTitle",
                subtitle = "Dizi · ${ext.uppercase()}",
                url = url
            )
        )
    }

    fun stepPlayerMedia(delta: Int) {
        when (playerMode) {
            PlayerMediaMode.LIVE -> {
                if (liveStreams.isEmpty()) return
                val base = if (currentLiveIndex >= 0) currentLiveIndex else 0
                val next = (base + delta + liveStreams.size) % liveStreams.size
                playLive(liveStreams[next], next)
            }
            PlayerMediaMode.SERIES -> {
                val serie = selectedSeries ?: return
                if (flatSeriesEpisodes.isEmpty()) return
                val base = if (currentEpisodeFlatIndex >= 0) currentEpisodeFlatIndex else 0
                val next = (base + delta + flatSeriesEpisodes.size) % flatSeriesEpisodes.size
                val (seasonKey, ep) = flatSeriesEpisodes[next]
                playEpisode(serie.name, seasonKey, ep, next)
            }
            PlayerMediaMode.VOD -> {
                if (vodStreams.isEmpty()) return
                val base = if (currentVodIndex >= 0) currentVodIndex else 0
                val next = (base + delta + vodStreams.size) % vodStreams.size
                val v = vodStreams[next]
                openVod(v)
                playVod(v, next)
            }
        }
    }

    LaunchedEffect(activeProfile?.id) {
        val prof = activeProfile ?: return@LaunchedEffect
        if (liveStreams.isEmpty() && vodStreams.isEmpty() && seriesList.isEmpty()) {
            loadCatalog(prof)
        }
    }

    BackHandler(enabled = playerVisible) {
        when {
            showTrackDialog -> showTrackDialog = false
            showDrawerInPlayer -> showDrawerInPlayer = false
            else -> closePlayer()
        }
    }

    BackHandler(enabled = !playerVisible && route == ScreenRoute.CATALOG && expandedSeasonKey != null) {
        expandedSeasonKey = null
    }

    BackHandler(enabled = !playerVisible && route == ScreenRoute.CATALOG && expandedSeasonKey == null && selectedSeries != null) {
        selectedSeries = null
        selectedSeriesMeta = null
    }

    BackHandler(enabled = !playerVisible && route == ScreenRoute.CATALOG && selectedSeries == null && selectedVod != null) {
        selectedVod = null
        selectedVodMeta = null
    }

    BackHandler(enabled = !playerVisible && route == ScreenRoute.CATALOG && selectedSeries == null && selectedVod == null && expandedCategoryId != null) {
        expandedCategoryId = null
    }

    val colorScheme = darkColorScheme(
        primary = TopBlue,
        onPrimary = Color.White,
        background = ScreenBg,
        surface = CardBg,
        onBackground = Color.White,
        onSurface = Color.White
    )

    MaterialTheme(colorScheme = colorScheme) {
        if (playerVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .onPreviewKeyEvent { ev ->
                        if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                            when (ev.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_CHANNEL_UP -> { stepPlayerMedia(1); true }
                                KeyEvent.KEYCODE_CHANNEL_DOWN -> { stepPlayerMedia(-1); true }
                                KeyEvent.KEYCODE_VOLUME_UP -> { adjustVolume(1); true }
                                KeyEvent.KEYCODE_VOLUME_DOWN -> { adjustVolume(-1); true }
                                else -> false
                            }
                        } else false
                    }
                    .clickable { showControlsOverlay = !showControlsOverlay }
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = false
                            keepScreenOn = true
                            resizeMode = if (fillScreenZoom) {
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            } else {
                                AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    update = { view ->
                        view.keepScreenOn = true
                        view.resizeMode = if (fillScreenZoom) {
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        } else {
                            AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                    }
                )

                if (showControlsOverlay && !showDrawerInPlayer) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color(0xD9000000), Color.Transparent)
                                )
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { closePlayer() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(nowPlayingTitle, color = Color.White, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (nowPlayingSubtitle.isNotBlank()) {
                                Text(nowPlayingSubtitle, color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            }
                        }
                        TextButton(onClick = { showTrackDialog = true }) {
                            Text("DİL", color = AccentGold, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = { fillScreenZoom = !fillScreenZoom }) {
                            Text(if (fillScreenZoom) "TAM" else "SIĞDIR", color = Color.White, style = MaterialTheme.typography.labelSmall)
                        }
                        val favKey = nowPlayingFavKey
                        if (favKey != null) {
                            IconButton(onClick = { favorites = storage.toggleFavorite(favKey) }) {
                                if (favorites.contains(favKey)) {
                                    Icon(Icons.Default.Star, null, tint = Color.White)
                                } else {
                                    Text("☆", color = Color.White, style = MaterialTheme.typography.titleLarge)
                                }
                            }
                        }
                        IconButton(onClick = { showDrawerInPlayer = true }) {
                            Icon(Icons.Default.MoreVert, null, tint = Color.White)
                        }
                    }

                    if (playerErrorText == null) {
                        Row(
                            modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { showDrawerInPlayer = true }) {
                                Icon(Icons.Default.Menu, null, tint = Color.White, modifier = Modifier.size(34.dp))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(42.dp), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { stepPlayerMedia(-1) }) {
                                    Text("⏮", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                                }
                                IconButton(onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() }) {
                                    if (isPlaying) {
                                        Text("❚❚", color = Color.White, style = MaterialTheme.typography.titleLarge)
                                    } else {
                                        Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(52.dp))
                                    }
                                }
                                TextButton(onClick = { stepPlayerMedia(1) }) {
                                    Text("⏭", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                                }
                            }
                            TextButton(onClick = {
                                runCatching {
                                    activity?.requestedOrientation =
                                        if (activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE)
                                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        else ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                                }
                            }) {
                                Text("↻", color = Color.White, style = MaterialTheme.typography.titleLarge)
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color(0xD9000000))
                                )
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(formatMs(positionMs), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                            val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth().height(3.dp),
                                    color = Color.White,
                                    trackColor = Color(0x55FFFFFF)
                                )
                                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                    Box(
                                        modifier = Modifier
                                            .offset(x = maxWidth * progress - 6.dp)
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(Color.White)
                                    )
                                }
                            }
                            Text(if (durationMs > 0L) formatMs(durationMs) else "CANLI", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                if (showTrackDialog) {
                    AlertDialog(
                        onDismissRequest = { showTrackDialog = false },
                        containerColor = Color(0xFF22252A),
                        title = { Text("Ses ve Altyazı Dilleri", color = Color.White) },
                        text = {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                item {
                                    Text("Ses Paketleri", color = AccentGold, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                                }
                                if (audioTrackOptions.isEmpty()) {
                                    item {
                                        Text("Akışta ek ses paketi bulunamadı (varsayılan ses aktif).", color = Color(0xFFCBD5E1), style = MaterialTheme.typography.bodySmall)
                                    }
                                } else {
                                    items(audioTrackOptions) { opt ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (opt.isSelected) ActiveBlue else Color(0xFF32363E))
                                                .clickable {
                                                    selectTrack(C.TRACK_TYPE_AUDIO, opt)
                                                    showTrackDialog = false
                                                }
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(opt.label, color = Color.White, modifier = Modifier.weight(1f))
                                            if (opt.isSelected) {
                                                Icon(Icons.Default.Check, null, tint = Color.White)
                                            }
                                        }
                                    }
                                }
                                item {
                                    Spacer(Modifier.height(6.dp))
                                    Text("Altyazı Paketleri", color = AccentGold, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                                }
                                item {
                                    val noneSelected = subtitleTrackOptions.none { it.isSelected }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (noneSelected) ActiveBlue else Color(0xFF32363E))
                                            .clickable {
                                                selectTrack(C.TRACK_TYPE_TEXT, null)
                                                showTrackDialog = false
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Kapalı", color = Color.White, modifier = Modifier.weight(1f))
                                        if (noneSelected) {
                                            Icon(Icons.Default.Check, null, tint = Color.White)
                                        }
                                    }
                                }
                                items(subtitleTrackOptions) { opt ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (opt.isSelected) ActiveBlue else Color(0xFF32363E))
                                            .clickable {
                                                selectTrack(C.TRACK_TYPE_TEXT, opt)
                                                showTrackDialog = false
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(opt.label, color = Color.White, modifier = Modifier.weight(1f))
                                        if (opt.isSelected) {
                                            Icon(Icons.Default.Check, null, tint = Color.White)
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showTrackDialog = false }) {
                                Text("Kapat", color = Color.White)
                            }
                        }
                    )
                }

                playerErrorText?.let { err ->
                    Surface(
                        color = Color(0xE6181A1C),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFF888888)),
                        modifier = Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = 420.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(err, color = Color.White, textAlign = TextAlign.Center)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedButton(onClick = { closePlayer() }) {
                                    Text("Kapat", color = Color.White)
                                }
                                Button(
                                    onClick = {
                                        val url = currentUrl ?: return@Button
                                        playerErrorText = null
                                        runCatching {
                                            exoPlayer.setMediaItem(MediaItem.fromUri(url))
                                            exoPlayer.prepare()
                                            exoPlayer.play()
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = TopBlue)
                                ) {
                                    Text("Tekrar Dene", color = Color.White)
                                }
                            }
                        }
                    }
                }

                volumePercent?.let { vol ->
                    Surface(
                        color = Color(0xCC111111),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.align(Alignment.Center).width(120.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Ses", color = Color.White, style = MaterialTheme.typography.titleMedium)
                            Text("%$vol", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
                            LinearProgressIndicator(
                                progress = { vol / 100f },
                                modifier = Modifier.fillMaxWidth().height(8.dp),
                                color = Color.White
                            )
                        }
                    }
                }

                if (showDrawerInPlayer) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(360.dp)
                                .background(Color(0xCC1E2220))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { showDrawerInPlayer = false }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                                }
                                val drawerTitle = when (playerMode) {
                                    PlayerMediaMode.LIVE -> "Canlı Kanallar"
                                    PlayerMediaMode.SERIES -> "Bölümler"
                                    PlayerMediaMode.VOD -> "Filmler"
                                }
                                Text(drawerTitle, color = Color.White, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                            }
                            when (playerMode) {
                                PlayerMediaMode.LIVE -> {
                                    LazyColumn(state = drawerLiveListState, modifier = Modifier.weight(1f)) {
                                        items(liveStreams.size) { idx ->
                                            val ch = liveStreams[idx]
                                            val selected = idx == currentLiveIndex
                                            Column(modifier = Modifier.fillMaxWidth()) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .background(if (selected) ActiveBlue else Color.Transparent)
                                                        .clickable { playLive(ch, idx) }
                                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Surface(
                                                        shape = RoundedCornerShape(3.dp),
                                                        color = Color(0xFF2B2B2B),
                                                        modifier = Modifier.width(64.dp).height(40.dp)
                                                    ) {
                                                        LogoBox(ch.streamIcon, ch.name, size = 40.dp, fillWidth = true)
                                                    }
                                                    Spacer(Modifier.width(10.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(ch.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        val epg = epgByStreamId[ch.streamId]
                                                        if (!epg.isNullOrBlank()) {
                                                            Text(epg, color = Color(0xFFE5E7EB), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                                        }
                                                    }
                                                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color(0xFFCBD5E1))
                                                }
                                                if (selected) {
                                                    Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(Color.White))
                                                }
                                            }
                                        }
                                    }
                                }

                                PlayerMediaMode.SERIES -> {
                                    val serieName = selectedSeries?.name ?: "Dizi"
                                    LazyColumn(state = drawerSeriesListState, modifier = Modifier.weight(1f)) {
                                        items(flatSeriesEpisodes.size) { idx ->
                                            val (seasonKey, ep) = flatSeriesEpisodes[idx]
                                            val selected = idx == currentEpisodeFlatIndex
                                            val epTitle = ep.title.ifBlank { "$serieName | S${seasonKey.padStart(2, '0')}E${ep.episodeNum.toString().padStart(2, '0')}" }
                                            val epThumb = ep.movieImage?.takeIf { it.isNotBlank() }
                                                ?: ep.info?.movieImage?.takeIf { it.isNotBlank() }
                                                ?: ep.info?.image?.takeIf { it.isNotBlank() }
                                                ?: selectedSeriesMeta?.cover?.takeIf { it.isNotBlank() }
                                                ?: selectedSeries?.cover
                                            Column(modifier = Modifier.fillMaxWidth()) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .background(if (selected) ActiveBlue else Color.Transparent)
                                                        .clickable { playEpisode(serieName, seasonKey, ep, idx) }
                                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Surface(
                                                        shape = RoundedCornerShape(3.dp),
                                                        color = Color(0xFF2B2B2B),
                                                        modifier = Modifier.width(64.dp).height(44.dp)
                                                    ) {
                                                        LogoBox(epThumb, serieName, size = 44.dp, fillWidth = true)
                                                    }
                                                    Spacer(Modifier.width(10.dp))
                                                    Text(epTitle, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                }
                                                if (selected) {
                                                    Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(Color.White))
                                                }
                                            }
                                        }
                                    }
                                }

                                PlayerMediaMode.VOD -> {
                                    LazyColumn(state = drawerVodListState, modifier = Modifier.weight(1f)) {
                                        items(vodStreams.size) { idx ->
                                            val v = vodStreams[idx]
                                            val selected = idx == currentVodIndex
                                            Column(modifier = Modifier.fillMaxWidth()) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .background(if (selected) ActiveBlue else Color.Transparent)
                                                        .clickable { playVod(v, idx) }
                                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Surface(
                                                        shape = RoundedCornerShape(3.dp),
                                                        color = Color(0xFF2B2B2B),
                                                        modifier = Modifier.width(44.dp).height(60.dp)
                                                    ) {
                                                        LogoBox(v.streamIcon, v.name, size = 60.dp, fillWidth = true)
                                                    }
                                                    Spacer(Modifier.width(10.dp))
                                                    Text(v.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                }
                                                if (selected) {
                                                    Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(Color.White))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Box(modifier = Modifier.weight(1f).fillMaxHeight().clickable { showDrawerInPlayer = false })
                    }
                }
            }
            return@MaterialTheme
        }

        val hideTopBarForDetail = !isLandscape && route == ScreenRoute.CATALOG && (
            (activeTab == CatalogTab.SERIES && selectedSeries != null) ||
                (activeTab == CatalogTab.VOD && selectedVod != null)
            )

        Scaffold(
            containerColor = ScreenBg,
            topBar = {
                if (!hideTopBarForDetail) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = TopBlue),
                        navigationIcon = {
                            if (route == ScreenRoute.ADD_XTREAM || route == ScreenRoute.ADD_URL) {
                                IconButton(onClick = { route = ScreenRoute.PLAYLISTS }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                                }
                            } else {
                                IconButton(onClick = { showDrawer = !showDrawer }) {
                                    Icon(Icons.Default.Menu, null, tint = Color.White)
                                }
                            }
                        },
                        title = {
                            if (searchOpen && route == ScreenRoute.CATALOG) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    placeholder = { Text("Ara...", color = Color(0xFFE0E7FF)) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                val title = when (route) {
                                    ScreenRoute.PLAYLISTS -> "Çalma Listeleri"
                                    ScreenRoute.ADD_XTREAM -> "Xtream kodu giriş"
                                    ScreenRoute.ADD_URL -> "URL Ekle"
                                    ScreenRoute.CATALOG -> activeProfile?.title ?: "Çalma Listeleri"
                                }
                                Text(title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        actions = {
                            when (route) {
                                ScreenRoute.PLAYLISTS -> {
                                    Box {
                                        IconButton(onClick = { showAddMenu = true }) {
                                            Icon(Icons.Default.MoreVert, null, tint = Color.White)
                                        }
                                        DropdownMenu(
                                            expanded = showAddMenu,
                                            onDismissRequest = { showAddMenu = false },
                                            containerColor = Color(0xFF232325)
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("URL Ekle", color = Color.White) },
                                                onClick = { showAddMenu = false; route = ScreenRoute.ADD_URL }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Xtream kodu giriş", color = Color.White) },
                                                onClick = { showAddMenu = false; route = ScreenRoute.ADD_XTREAM }
                                            )
                                        }
                                    }
                                }
                                ScreenRoute.ADD_XTREAM -> {
                                    IconButton(onClick = {
                                        val cleanHost = normalizeHostInput(formHost)
                                        val u = formUser.trim()
                                        val p = formPass.trim()
                                        if (cleanHost.isNotBlank() && u.isNotBlank() && p.isNotBlank()) {
                                            val prof = XtreamProfile(
                                                id = UUID.randomUUID().toString(),
                                                title = formTitle.ifBlank { u },
                                                host = cleanHost,
                                                username = u,
                                                password = p
                                            )
                                            val updated = profiles + prof
                                            profiles = updated
                                            activeId = prof.id
                                            storage.saveProfiles(updated)
                                            storage.saveActiveProfileId(prof.id)
                                            storage.saveImportOptions(importOptions)
                                            route = ScreenRoute.CATALOG
                                            loadCatalog(prof, importOptions)
                                        }
                                    }) {
                                        Icon(Icons.Default.Check, null, tint = Color.White)
                                    }
                                }
                                ScreenRoute.ADD_URL -> {
                                    IconButton(onClick = {
                                        val raw = formM3uUrl.trim()
                                        if (raw.isNotBlank()) {
                                            val prof = XtreamProfile(
                                                id = UUID.randomUUID().toString(),
                                                title = formTitle.ifBlank { "M3U Liste" },
                                                host = normalizeHostInput(raw),
                                                username = "",
                                                password = ""
                                            )
                                            val updated = profiles + prof
                                            profiles = updated
                                            activeId = prof.id
                                            storage.saveProfiles(updated)
                                            storage.saveActiveProfileId(prof.id)
                                            route = ScreenRoute.CATALOG
                                            statusText = "M3U URL kaydedildi"
                                        }
                                    }) {
                                        Icon(Icons.Default.Check, null, tint = Color.White)
                                    }
                                }
                                ScreenRoute.CATALOG -> {
                                    IconButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) searchQuery = "" }) {
                                        Icon(Icons.Default.Search, null, tint = Color.White)
                                    }
                                    IconButton(onClick = { activeProfile?.let { loadCatalog(it) } }) {
                                        Icon(Icons.Default.Refresh, null, tint = Color.White)
                                    }
                                    IconButton(onClick = { showAddMenu = true }) {
                                        Icon(Icons.Default.MoreVert, null, tint = Color.White)
                                    }
                                    DropdownMenu(
                                        expanded = showAddMenu,
                                        onDismissRequest = { showAddMenu = false },
                                        containerColor = Color(0xFF232325)
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Çalma Listeleri", color = Color.White) },
                                            onClick = { showAddMenu = false; route = ScreenRoute.PLAYLISTS }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Xtream kodu giriş", color = Color.White) },
                                            onClick = { showAddMenu = false; route = ScreenRoute.ADD_XTREAM }
                                        )
                                    }
                                }
                            }
                        }
                    )
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                when (route) {
                    ScreenRoute.PLAYLISTS -> {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (profiles.isEmpty()) {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        "TV kanalları için M3U veya XSPF dosyalarına veya linklerine ulaşabilmek için TV sağlayıcınız ile iletişim kurun",
                                        color = Color(0xFFD1D5DB),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 24.dp)
                                    )
                                    Spacer(Modifier.height(22.dp))
                                    TextButton(onClick = { showAddMenu = true }) {
                                        Icon(Icons.Default.Add, null, tint = Color.White)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Çalma listesi ekle", color = Color.White, style = MaterialTheme.typography.titleMedium)
                                    }
                                }
                            } else {
                                profiles.forEach { prof ->
                                    Surface(
                                        color = CardBg,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            activeId = prof.id
                                            storage.saveActiveProfileId(prof.id)
                                            route = ScreenRoute.CATALOG
                                            loadCatalog(prof)
                                        }
                                    ) {
                                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(prof.title, color = Color.White, fontWeight = FontWeight.SemiBold)
                                                Text("${prof.host} · ${prof.username}", color = Color(0xFFCBD5E1), style = MaterialTheme.typography.bodySmall)
                                            }
                                            if (prof.id == activeId) {
                                                Icon(Icons.Default.Check, null, tint = Color.White)
                                            }
                                        }
                                    }
                                }
                                OutlinedButton(onClick = { showAddMenu = true }) {
                                    Text("+ Çalma listesi ekle", color = Color.White)
                                }
                            }
                        }
                    }

                    ScreenRoute.ADD_XTREAM -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            item { Text("Xtream kodu giriş bilgileri", color = Color(0xFFE5E7EB)) }
                            item {
                                OutlinedTextField(
                                    value = formHost,
                                    onValueChange = { formHost = it },
                                    placeholder = { Text("Sunucu:Port", color = Color(0xFF9CA3AF)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            item {
                                OutlinedTextField(
                                    value = formUser,
                                    onValueChange = { formUser = it },
                                    placeholder = { Text("Giriş", color = Color(0xFF9CA3AF)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            item {
                                OutlinedTextField(
                                    value = formPass,
                                    onValueChange = { formPass = it },
                                    placeholder = { Text("Parola", color = Color(0xFF9CA3AF)) },
                                    singleLine = true,
                                    visualTransformation = if (formPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        TextButton(onClick = { formPasswordVisible = !formPasswordVisible }) {
                                            Text(if (formPasswordVisible) "Gizle" else "Göster", color = Color.White)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            item {
                                OutlinedTextField(
                                    value = formTitle,
                                    onValueChange = { formTitle = it },
                                    placeholder = { Text("Oynatma listesi ismi (Opsiyonel)", color = Color(0xFF9CA3AF)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            item {
                                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text("Akış formatı", color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall)
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                                            listOf("TS", "HLS").forEach { fmt ->
                                                FilterChip(
                                                    selected = importOptions.streamFormat == fmt,
                                                    onClick = { importOptions = importOptions.copy(streamFormat = fmt) },
                                                    label = { Text(fmt) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            item { ToggleRow("Canlı Kanalları İçe Aktar", importOptions.importLive) { importOptions = importOptions.copy(importLive = it) } }
                            item { ToggleRow("Dizileri İçe Aktar", importOptions.importSeries) { importOptions = importOptions.copy(importSeries = it) } }
                            item { ToggleRow("Seç-izle'leri İçe Aktar", importOptions.importVod) { importOptions = importOptions.copy(importVod = it) } }
                        }
                    }

                    ScreenRoute.ADD_URL -> {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text("Lütfen çalma listeniz için bir URL girin", color = Color(0xFFE5E7EB))
                            OutlinedTextField(
                                value = formM3uUrl,
                                onValueChange = { formM3uUrl = it },
                                label = { Text("Oynatma listesi URL", color = Color.White) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = formTitle,
                                onValueChange = { formTitle = it },
                                placeholder = { Text("Oynatma listesi ismi (Opsiyonel)", color = Color(0xFF9CA3AF)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { formCatchHeaders = !formCatchHeaders }
                            ) {
                                Text(if (formCatchHeaders) "▾" else "▸", color = Color.White)
                                Spacer(Modifier.width(6.dp))
                                Text("YAKALA", color = Color.White, fontWeight = FontWeight.Medium)
                            }
                            if (formCatchHeaders) {
                                OutlinedTextField(
                                    value = formUserAgent,
                                    onValueChange = { formUserAgent = it },
                                    placeholder = { Text("User-Agent", color = Color(0xFF9CA3AF)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    ScreenRoute.CATALOG -> {
                        val activeSerie = selectedSeries
                        val activeVod = selectedVod

                        if (isLandscape && activeTab == CatalogTab.SERIES && activeSerie != null) {
                            val filteredSeries = seriesList.filter {
                                searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true)
                            }
                            val catTitle = seriesCategories.firstOrNull { it.categoryId == activeSerie.categoryId }?.categoryName ?: "Diziler"
                            val backdropUrl = selectedSeriesMeta?.backdropPath?.firstOrNull()?.takeIf { it.isNotBlank() }
                                ?: selectedSeriesMeta?.cover?.takeIf { it.isNotBlank() }
                                ?: activeSerie.cover
                            val seriesLangTags = extractTitleLanguageTags(selectedSeriesMeta?.name ?: activeSerie.name)

                            Box(modifier = Modifier.fillMaxSize().background(Color(0xFF232624))) {
                                if (!backdropUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = backdropUrl,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(modifier = Modifier.fillMaxSize().background(Color(0xBF202422)))
                                }

                                Row(modifier = Modifier.fillMaxSize()) {
                                    Column(
                                        modifier = Modifier
                                            .weight(0.46f)
                                            .fillMaxHeight()
                                            .background(Color(0xCC1E2220))
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(onClick = {
                                                expandedSeasonKey = null
                                                selectedSeries = null
                                                selectedSeriesMeta = null
                                            }) {
                                                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                                            }
                                            Text(catTitle, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                                            items(filteredSeries, key = { it.seriesId }) { s ->
                                                val isSelected = s.seriesId == activeSerie.seriesId
                                                val favKey = "series_${s.seriesId}"
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .background(if (isSelected) ActiveBlue else Color.Transparent)
                                                        .clickable { openSeries(s) }
                                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    LogoBox(s.cover, s.name, size = 48.dp)
                                                    Spacer(Modifier.width(10.dp))
                                                    Text(s.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                    if (favorites.contains(favKey)) {
                                                        Icon(Icons.Default.Star, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    Column(
                                        modifier = Modifier
                                            .weight(0.54f)
                                            .fillMaxHeight()
                                            .background(Color(0xA62A302C))
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(onClick = {
                                                expandedSeasonKey = null
                                                selectedSeries = null
                                                selectedSeriesMeta = null
                                            }) {
                                                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                                            }
                                            Text("Bölümler", color = Color.White, style = MaterialTheme.typography.titleMedium)
                                        }
                                        if (seriesLangTags.isNotEmpty()) {
                                            Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                                                LanguageBadgesRow(seriesLangTags, emptyList())
                                            }
                                        }

                                        if (loadingEpisodes) {
                                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                CircularProgressIndicator(color = Color.White)
                                            }
                                        } else {
                                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                                items(flatSeriesEpisodes.size) { idx ->
                                                    val (seasonKey, ep) = flatSeriesEpisodes[idx]
                                                    val isEpSelected = ep.id == playingEpisodeId
                                                    val epTitle = ep.title.ifBlank { "${activeSerie.name} | S${seasonKey.padStart(2, '0')}E${ep.episodeNum.toString().padStart(2, '0')}" }
                                                    val epThumb = ep.movieImage?.takeIf { it.isNotBlank() }
                                                        ?: ep.info?.movieImage?.takeIf { it.isNotBlank() }
                                                        ?: ep.info?.image?.takeIf { it.isNotBlank() }
                                                        ?: selectedSeriesMeta?.cover?.takeIf { it.isNotBlank() }
                                                        ?: activeSerie.cover

                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .background(if (isEpSelected) ActiveBlue else Color.Transparent)
                                                            .clickable { playEpisode(activeSerie.name, seasonKey, ep, idx) }
                                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        LogoBox(epThumb, activeSerie.name, size = 56.dp)
                                                        Spacer(Modifier.width(12.dp))
                                                        Text(epTitle, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            return@Box
                        }

                        if (isLandscape && activeTab == CatalogTab.VOD && activeVod != null) {
                            val filteredVod = vodStreams.filter {
                                searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true)
                            }
                            val catTitle = vodCategories.firstOrNull { it.categoryId == activeVod.categoryId }?.categoryName ?: "Seç-İzle"
                            val favKey = "vod_${activeVod.streamId}"
                            val meta = selectedVodMeta
                            val backdropUrl = meta?.backdrop ?: meta?.cover ?: activeVod.streamIcon
                            val ratingText = meta?.rating ?: activeVod.rating
                            val plotText = meta?.plot ?: readPropString(activeVod, "plot", "description", "overview") ?: ""
                            val castText = meta?.cast ?: readPropString(activeVod, "cast") ?: ""
                            val actorsText = meta?.actors ?: readPropString(activeVod, "actors", "starring") ?: ""
                            val directorText = meta?.director ?: readPropString(activeVod, "director") ?: ""
                            val genreText = meta?.genre ?: readPropString(activeVod, "genre") ?: ""

                            Box(modifier = Modifier.fillMaxSize().background(Color(0xFF232624))) {
                                if (!backdropUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = backdropUrl,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(modifier = Modifier.fillMaxSize().background(Color(0xBF202422)))
                                }

                                Row(modifier = Modifier.fillMaxSize()) {
                                    Column(
                                        modifier = Modifier
                                            .weight(0.42f)
                                            .fillMaxHeight()
                                            .background(Color(0xCC1E2220))
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(onClick = { selectedVod = null; selectedVodMeta = null }) {
                                                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                                            }
                                            Text(catTitle, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                                            items(filteredVod.size) { idx ->
                                                val v = filteredVod[idx]
                                                val isSelected = v.streamId == activeVod.streamId
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .background(if (isSelected) ActiveBlue else Color.Transparent)
                                                        .clickable { openVod(v) }
                                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    LogoBox(v.streamIcon, v.name, size = 48.dp)
                                                    Spacer(Modifier.width(10.dp))
                                                    Text(v.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                    if (favorites.contains("vod_${v.streamId}")) {
                                                        Icon(Icons.Default.Star, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    LazyColumn(
                                        modifier = Modifier
                                            .weight(0.58f)
                                            .fillMaxHeight()
                                            .background(Color(0xA62A302C)),
                                        contentPadding = PaddingValues(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        item {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Surface(shape = RoundedCornerShape(4.dp), modifier = Modifier.width(100.dp).height(145.dp)) {
                                                    LogoBox(meta?.cover ?: activeVod.streamIcon, activeVod.name, size = 145.dp, fillWidth = true)
                                                }
                                                Spacer(Modifier.width(14.dp))
                                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Text(meta?.name ?: activeVod.name, color = Color.White, style = MaterialTheme.typography.titleLarge)
                                                    if (!ratingText.isNullOrBlank()) {
                                                        Text("★ $ratingText", color = Color.White)
                                                    }
                                                    if (!meta?.duration.isNullOrBlank()) {
                                                        Text("Süre: ${meta?.duration}", color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall)
                                                    }
                                                    LanguageBadgesRow(
                                                        audioLanguages = meta?.audioLanguages ?: extractTitleLanguageTags(activeVod.name),
                                                        subtitleLanguages = meta?.subtitleLanguages.orEmpty()
                                                    )
                                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                        Button(
                                                            onClick = { playVod(activeVod) },
                                                            colors = ButtonDefaults.buttonColors(containerColor = TopBlue),
                                                            shape = RoundedCornerShape(4.dp)
                                                        ) {
                                                            Icon(Icons.Default.PlayArrow, null, tint = Color.White)
                                                            Spacer(Modifier.width(6.dp))
                                                            Text("İZLEMEYE BAŞLA", color = Color.White)
                                                        }
                                                        IconButton(onClick = { favorites = storage.toggleFavorite(favKey) }) {
                                                            if (favorites.contains(favKey)) {
                                                                Icon(Icons.Default.Star, null, tint = Color.White)
                                                            } else {
                                                                Text("☆", color = Color.White, style = MaterialTheme.typography.titleLarge)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (loadingVodMeta) {
                                            item { CircularProgressIndicator(color = Color.White) }
                                        }
                                        if (plotText.isNotBlank()) {
                                            item { Text(plotText, color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodyMedium) }
                                        }
                                        if (meta != null && meta.castMembers.isNotEmpty()) {
                                            item { CastStrip(meta.castMembers) }
                                        } else {
                                            if (castText.isNotBlank()) {
                                                item { Text("Başrolde: $castText", color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall) }
                                            }
                                            if (actorsText.isNotBlank()) {
                                                item { Text("Oyuncular: $actorsText", color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall) }
                                            }
                                        }
                                        if (directorText.isNotBlank()) {
                                            item { Text("Yönetmen: $directorText", color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall) }
                                        }
                                        if (genreText.isNotBlank()) {
                                            item { Text("Tür: $genreText", color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall) }
                                        }
                                    }
                                }
                            }
                            return@Box
                        }

                        if (activeTab == CatalogTab.VOD && activeVod != null) {
                            val meta = selectedVodMeta
                            val favKey = "vod_${activeVod.streamId}"
                            val ratingVal = (meta?.rating ?: activeVod.rating)?.replace(",", ".")?.toFloatOrNull() ?: 0f
                            val ratingStars = (if (ratingVal > 5f) ratingVal / 2f else ratingVal).coerceIn(0f, 5f).toInt()
                            val plotText = meta?.plot ?: readPropString(activeVod, "plot", "description", "overview") ?: ""
                            val castText = meta?.cast ?: readPropString(activeVod, "cast") ?: ""
                            val actorsText = meta?.actors ?: readPropString(activeVod, "actors", "starring") ?: ""
                            val directorText = meta?.director ?: readPropString(activeVod, "director") ?: ""
                            val genreText = meta?.genre ?: readPropString(activeVod, "genre") ?: ""
                            val releaseText = meta?.releaseDate ?: readPropString(activeVod, "releaseDate", "release_date", "year") ?: ""
                            val durationText = meta?.duration ?: readPropString(activeVod, "duration") ?: ""
                            val backdropUrl = meta?.backdrop ?: meta?.cover ?: activeVod.streamIcon

                            LazyColumn(
                                modifier = Modifier.fillMaxSize().background(Color(0xFF2B2B2B)),
                                contentPadding = PaddingValues(bottom = 24.dp)
                            ) {
                                item {
                                    Box(modifier = Modifier.fillMaxWidth().height(230.dp).background(Color(0xFF232323))) {
                                        if (!backdropUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = backdropUrl,
                                                contentDescription = activeVod.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Box(
                                                modifier = Modifier.fillMaxSize().background(
                                                    Brush.verticalGradient(
                                                        colors = listOf(Color(0x66000000), Color(0xCC2B2B2B), Color(0xFF2B2B2B))
                                                    )
                                                )
                                            )
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(onClick = { selectedVod = null; selectedVodMeta = null }) {
                                                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                                            }
                                            Spacer(Modifier.weight(1f))
                                            IconButton(onClick = { favorites = storage.toggleFavorite(favKey) }) {
                                                if (favorites.contains(favKey)) {
                                                    Icon(Icons.Default.Star, null, tint = Color.White)
                                                } else {
                                                    Text("☆", color = Color.White, style = MaterialTheme.typography.titleLarge)
                                                }
                                            }
                                            IconButton(onClick = { openVod(activeVod) }) {
                                                Icon(Icons.Default.Refresh, null, tint = Color.White)
                                            }
                                        }

                                        Column(
                                            modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(meta?.name ?: activeVod.name, color = Color.White, style = MaterialTheme.typography.headlineSmall)
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    repeat(5) { idx ->
                                                        Text(if (idx < ratingStars) "★" else "☆", color = Color.White, style = MaterialTheme.typography.titleMedium)
                                                    }
                                                }
                                                val score = meta?.rating ?: activeVod.rating
                                                if (!score.isNullOrBlank()) {
                                                    Text(score, color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodyMedium)
                                                }
                                            }
                                        }
                                    }
                                }

                                item {
                                    Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        LanguageBadgesRow(
                                            audioLanguages = meta?.audioLanguages ?: extractTitleLanguageTags(activeVod.name),
                                            subtitleLanguages = meta?.subtitleLanguages.orEmpty()
                                        )
                                        if (loadingVodMeta) {
                                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Color.White)
                                        }
                                        if (plotText.isNotBlank()) {
                                            Text(
                                                plotText,
                                                color = Color(0xFFD1D5DB),
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = if (vodPlotExpanded) Int.MAX_VALUE else 5,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.clickable { vodPlotExpanded = !vodPlotExpanded }
                                            )
                                            if (!vodPlotExpanded && plotText.length > 180) {
                                                Text("Detaylar...", color = Color.White, modifier = Modifier.clickable { vodPlotExpanded = true })
                                            }
                                        }
                                        if (meta != null && meta.castMembers.isNotEmpty()) {
                                            CastStrip(meta.castMembers)
                                        } else {
                                            if (castText.isNotBlank()) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text("Başrolde", color = Color(0xFF9CA3AF), fontWeight = FontWeight.SemiBold)
                                                    Text(castText, color = Color(0xFFD1D5DB))
                                                }
                                            }
                                            if (actorsText.isNotBlank()) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text("Oyuncular", color = Color(0xFF9CA3AF), fontWeight = FontWeight.SemiBold)
                                                    Text(actorsText, color = Color(0xFFD1D5DB))
                                                }
                                            }
                                        }
                                        if (directorText.isNotBlank()) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text("Yönetmen", color = Color(0xFF9CA3AF), fontWeight = FontWeight.SemiBold)
                                                Text(directorText, color = Color(0xFFD1D5DB))
                                            }
                                        }
                                        if (genreText.isNotBlank()) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text("Tür", color = Color(0xFF9CA3AF), fontWeight = FontWeight.SemiBold)
                                                Text(genreText, color = Color(0xFFD1D5DB))
                                            }
                                        }
                                        if (releaseText.isNotBlank()) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text("Yıl", color = Color(0xFF9CA3AF), fontWeight = FontWeight.SemiBold)
                                                Text(releaseText, color = Color(0xFFD1D5DB))
                                            }
                                        }
                                        if (durationText.isNotBlank()) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text("Süre", color = Color(0xFF9CA3AF), fontWeight = FontWeight.SemiBold)
                                                Text(durationText, color = Color(0xFFD1D5DB))
                                            }
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Button(
                                            onClick = { playVod(activeVod) },
                                            colors = ButtonDefaults.buttonColors(containerColor = TopBlue),
                                            shape = RoundedCornerShape(4.dp),
                                            modifier = Modifier.fillMaxWidth().height(50.dp)
                                        ) {
                                            Icon(Icons.Default.PlayArrow, null, tint = Color.White)
                                            Spacer(Modifier.width(6.dp))
                                            Text("İZLEMEYE BAŞLA", color = Color.White, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                }
                            }
                            return@Box
                        }

                        if (activeTab == CatalogTab.SERIES && activeSerie != null) {
                            val meta = selectedSeriesMeta
                            val favKey = "series_${activeSerie.seriesId}"
                            val ratingStars = ((meta?.rating5Based ?: activeSerie.rating5Based ?: 0f).coerceIn(0f, 5f)).toInt()
                            val plotText = meta?.plot ?: activeSerie.plot ?: ""
                            val castText = meta?.cast ?: activeSerie.cast ?: ""
                            val directorText = meta?.director ?: activeSerie.director ?: ""
                            val genreText = meta?.genre ?: activeSerie.genre ?: ""
                            val backdropUrl = meta?.backdropPath?.firstOrNull()?.takeIf { it.isNotBlank() }
                                ?: meta?.cover?.takeIf { it.isNotBlank() }
                                ?: activeSerie.cover
                            val seriesLangTags = extractTitleLanguageTags(meta?.name ?: activeSerie.name)

                            LazyColumn(
                                modifier = Modifier.fillMaxSize().background(Color(0xFF2B2B2B)),
                                contentPadding = PaddingValues(bottom = 24.dp)
                            ) {
                                item {
                                    Box(modifier = Modifier.fillMaxWidth().height(210.dp).background(Color(0xFF232323))) {
                                        if (!backdropUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = backdropUrl,
                                                contentDescription = activeSerie.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Box(
                                                modifier = Modifier.fillMaxSize().background(
                                                    Brush.verticalGradient(
                                                        colors = listOf(Color(0x66000000), Color(0xCC2B2B2B), Color(0xFF2B2B2B))
                                                    )
                                                )
                                            )
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(onClick = {
                                                expandedSeasonKey = null
                                                selectedSeries = null
                                                selectedSeriesMeta = null
                                            }) {
                                                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                                            }
                                            Spacer(Modifier.weight(1f))
                                            IconButton(onClick = { favorites = storage.toggleFavorite(favKey) }) {
                                                if (favorites.contains(favKey)) {
                                                    Icon(Icons.Default.Star, null, tint = AccentGold)
                                                } else {
                                                    Text("☆", color = Color.White, style = MaterialTheme.typography.titleLarge)
                                                }
                                            }
                                            IconButton(onClick = { openSeries(activeSerie) }) {
                                                Icon(Icons.Default.Refresh, null, tint = Color.White)
                                            }
                                        }

                                        Column(
                                            modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(meta?.name ?: activeSerie.name, color = Color.White, style = MaterialTheme.typography.headlineSmall)
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                repeat(5) { idx ->
                                                    Text(if (idx < ratingStars) "★" else "☆", color = Color(0xFF60A5FA), style = MaterialTheme.typography.titleMedium)
                                                }
                                            }
                                        }
                                    }
                                }

                                item {
                                    Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        LanguageBadgesRow(seriesLangTags, emptyList())
                                        if (plotText.isNotBlank()) {
                                            Text(
                                                plotText,
                                                color = Color(0xFFD1D5DB),
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = if (plotExpanded) Int.MAX_VALUE else 5,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.clickable { plotExpanded = !plotExpanded }
                                            )
                                            if (!plotExpanded && plotText.length > 180) {
                                                Text("Detaylar...", color = Color(0xFF60A5FA), modifier = Modifier.clickable { plotExpanded = true })
                                            }
                                        }
                                        if (castText.isNotBlank()) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text("Başrolde", color = Color(0xFF9CA3AF), fontWeight = FontWeight.SemiBold)
                                                Text(castText, color = Color(0xFFD1D5DB))
                                            }
                                        }
                                        if (directorText.isNotBlank()) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text("Yönetmen", color = Color(0xFF9CA3AF), fontWeight = FontWeight.SemiBold)
                                                Text(directorText, color = Color(0xFFD1D5DB))
                                            }
                                        }
                                        if (genreText.isNotBlank()) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text("Tür", color = Color(0xFF9CA3AF), fontWeight = FontWeight.SemiBold)
                                                Text(genreText, color = Color(0xFFD1D5DB))
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Button(
                                            onClick = {
                                                val firstSeason = seriesSeasons.value.firstOrNull()
                                                val firstEp = firstSeason?.second?.firstOrNull()
                                                if (firstSeason != null && firstEp != null) {
                                                    playEpisode(activeSerie.name, firstSeason.first, firstEp, 0)
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = TopBlue),
                                            shape = RoundedCornerShape(4.dp),
                                            modifier = Modifier.fillMaxWidth().height(50.dp)
                                        ) {
                                            Text("İZLEMEYE BAŞLA", color = Color.White, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                }

                                if (loadingEpisodes) {
                                    item {
                                        Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(color = Color(0xFF60A5FA))
                                        }
                                    }
                                }

                                val seasonFilterKey = expandedSeasonKey
                                val seasonsToShow = if (seasonFilterKey != null) {
                                    seriesSeasons.value.filter { it.first == seasonFilterKey }
                                } else {
                                    seriesSeasons.value
                                }

                                items(seasonsToShow, key = { it.first }) { (seasonKey, episodes) ->
                                    Column(modifier = Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Season $seasonKey", color = Color.White, style = MaterialTheme.typography.titleMedium)
                                            Text(
                                                if (expandedSeasonKey == seasonKey) "Geri" else "Tümü",
                                                color = AccentGold,
                                                modifier = Modifier.clickable {
                                                    expandedSeasonKey = if (expandedSeasonKey == seasonKey) null else seasonKey
                                                }
                                            )
                                        }
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 16.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            items(episodes, key = { it.id }) { ep ->
                                                val epLabel = ep.title.ifBlank { "${activeSerie.name} · S${seasonKey}E${ep.episodeNum}" }
                                                val epThumb = ep.movieImage?.takeIf { it.isNotBlank() }
                                                    ?: ep.info?.movieImage?.takeIf { it.isNotBlank() }
                                                    ?: ep.info?.image?.takeIf { it.isNotBlank() }
                                                    ?: meta?.cover?.takeIf { it.isNotBlank() }
                                                    ?: activeSerie.cover

                                                Column(
                                                    modifier = Modifier
                                                        .width(156.dp)
                                                        .clickable { playEpisode(activeSerie.name, seasonKey, ep) }
                                                ) {
                                                    Surface(shape = RoundedCornerShape(4.dp), modifier = Modifier.fillMaxWidth().height(104.dp)) {
                                                        LogoBox(url = epThumb, title = activeSerie.name, size = 104.dp, fillWidth = true)
                                                    }
                                                    Text(epLabel, color = Color(0xFFE5E7EB), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            return@Box
                        }

                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(modifier = Modifier.fillMaxWidth().background(TopBlue)) {
                                CatalogTab.entries.forEach { tab ->
                                    val selected = activeTab == tab
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable {
                                                activeTab = tab
                                                expandedCategoryId = null
                                                selectedSeries = null
                                                selectedSeriesMeta = null
                                                selectedVod = null
                                                selectedVodMeta = null
                                            }
                                            .padding(top = 12.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            tab.label,
                                            color = if (selected) Color.White else Color(0xFFBFD4EE),
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                        Spacer(Modifier.height(10.dp))
                                        Box(modifier = Modifier.fillMaxWidth().height(3.dp).background(if (selected) Color(0xFF60A5FA) else Color.Transparent))
                                    }
                                }
                            }

                            if (isLoading) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        CircularProgressIndicator(color = Color(0xFF60A5FA))
                                        Text("Yükleniyor...", color = Color.White)
                                    }
                                }
                                return@Box
                            }

                            if (statusText.isNotBlank()) {
                                Text(statusText, color = Color.White, modifier = Modifier.padding(12.dp))
                            }

                            when (activeTab) {
                                CatalogTab.LIVE -> {
                                    val filtered = liveStreams.filter { searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true) }
                                    val sections = liveCategories.map { CategorySection(it.categoryId, it.categoryName) }
                                    val expanded = expandedCategoryId
                                    if (expanded != null) {
                                        val itemsInCat = filtered.filter { it.categoryId == expanded }
                                        ExpandedGridHeader(sections.firstOrNull { it.id == expanded }?.title ?: "Kategori") { expandedCategoryId = null }
                                        LazyVerticalGrid(
                                            columns = GridCells.Adaptive(minSize = 120.dp),
                                            contentPadding = PaddingValues(10.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            items(itemsInCat, key = { it.streamId }) { ch ->
                                                LiveShelfCard(ch.name, epgByStreamId[ch.streamId], ch.streamIcon) { playLive(ch) }
                                            }
                                        }
                                    } else {
                                        LazyColumn(contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                            items(sections, key = { it.id }) { sec ->
                                                val rowItems = filtered.filter { it.categoryId == sec.id }
                                                if (rowItems.isNotEmpty()) {
                                                    ShelfHeader(sec.title) { expandedCategoryId = sec.id }
                                                    LazyRow(contentPadding = PaddingValues(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                        items(rowItems.take(12), key = { it.streamId }) { ch ->
                                                            LiveShelfCard(ch.name, epgByStreamId[ch.streamId], ch.streamIcon) { playLive(ch) }
                                                        }
                                                        item { ShowAllCard { expandedCategoryId = sec.id } }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                CatalogTab.SERIES -> {
                                    val filtered = seriesList.filter { searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true) }
                                    val sections = seriesCategories.map { CategorySection(it.categoryId, it.categoryName) }
                                    val expanded = expandedCategoryId
                                    if (expanded != null) {
                                        val itemsInCat = filtered.filter { it.categoryId == expanded }
                                        ExpandedGridHeader(sections.firstOrNull { it.id == expanded }?.title ?: "Diziler") { expandedCategoryId = null }
                                        LazyVerticalGrid(
                                            columns = GridCells.Adaptive(minSize = 115.dp),
                                            contentPadding = PaddingValues(10.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            items(itemsInCat, key = { it.seriesId }) { s ->
                                                PosterShelfCard(s.name, s.cover) { openSeries(s) }
                                            }
                                        }
                                    } else {
                                        LazyColumn(contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                            items(sections, key = { it.id }) { sec ->
                                                val rowItems = filtered.filter { it.categoryId == sec.id }
                                                if (rowItems.isNotEmpty()) {
                                                    ShelfHeader(sec.title) { expandedCategoryId = sec.id }
                                                    LazyRow(contentPadding = PaddingValues(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                        items(rowItems.take(12), key = { it.seriesId }) { s ->
                                                            PosterShelfCard(s.name, s.cover) { openSeries(s) }
                                                        }
                                                        item { ShowAllCard { expandedCategoryId = sec.id } }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                CatalogTab.VOD -> {
                                    val filtered = vodStreams.filter { searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true) }
                                    val sections = vodCategories.map { CategorySection(it.categoryId, it.categoryName) }
                                    val expanded = expandedCategoryId
                                    if (expanded != null) {
                                        val itemsInCat = filtered.filter { it.categoryId == expanded }
                                        ExpandedGridHeader(sections.firstOrNull { it.id == expanded }?.title ?: "Seç-İzle") { expandedCategoryId = null }
                                        LazyVerticalGrid(
                                            columns = GridCells.Adaptive(minSize = 115.dp),
                                            contentPadding = PaddingValues(10.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            items(itemsInCat, key = { it.streamId }) { v ->
                                                PosterShelfCard(v.name, v.streamIcon) { openVod(v) }
                                            }
                                        }
                                    } else {
                                        LazyColumn(contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                            items(sections, key = { it.id }) { sec ->
                                                val rowItems = filtered.filter { it.categoryId == sec.id }
                                                if (rowItems.isNotEmpty()) {
                                                    ShelfHeader(sec.title) { expandedCategoryId = sec.id }
                                                    LazyRow(contentPadding = PaddingValues(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                        items(rowItems.take(12), key = { it.streamId }) { v ->
                                                            PosterShelfCard(v.name, v.streamIcon) { openVod(v) }
                                                        }
                                                        item { ShowAllCard { expandedCategoryId = sec.id } }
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

                if (showDrawer) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier.fillMaxHeight().width(270.dp).background(Color(0xFF222222)).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(activeProfile?.title ?: "TV Xtream", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            HorizontalDivider(color = Color(0xFF444444))
                            TextButton(onClick = { showDrawer = false; route = ScreenRoute.CATALOG }) { Text("Katalog", color = Color.White) }
                            TextButton(onClick = { showDrawer = false; route = ScreenRoute.PLAYLISTS }) { Text("Çalma Listeleri", color = Color.White) }
                            TextButton(onClick = { showDrawer = false; route = ScreenRoute.ADD_XTREAM }) { Text("Xtream kodu giriş", color = Color.White) }
                            Text("Son İzlenenler", color = AccentGold, style = MaterialTheme.typography.labelLarge)
                            LazyColumn(modifier = Modifier.weight(1f)) {
                                items(history.take(10), key = { it.id }) { h ->
                                    Text(
                                        h.title,
                                        color = Color(0xFFE5E7EB),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                showDrawer = false
                                                playerErrorText = null
                                                nowPlayingTitle = h.title
                                                nowPlayingSubtitle = h.subtitle
                                                fallbackUrl = h.fallbackUrl
                                                currentUrl = h.url
                                                playerVisible = true
                                            }
                                            .padding(vertical = 8.dp)
                                    )
                                }
                            }
                        }
                        Box(modifier = Modifier.weight(1f).fillMaxHeight().clickable { showDrawer = false })
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color.White)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = ActiveBlue)
        )
    }
}

@Composable
private fun ShelfHeader(title: String, onAllClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Color.White, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        TextButton(onClick = onAllClick) {
            Text("Tümü", color = AccentGold, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ExpandedGridHeader(title: String, onBack: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
        }
        Text(title, color = Color.White, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ShowAllCard(onClick: () -> Unit) {
    Column(
        modifier = Modifier.width(105.dp).clickable { onClick() }.padding(top = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(modifier = Modifier.size(56.dp).clip(CircleShape).background(Color(0xFF555555)), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color.White)
        }
        Text("Tümünü göster", color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
    }
}

@Composable
private fun LiveShelfCard(title: String, epg: String?, iconUrl: String?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.width(122.dp).onFocusChanged { focused = it.isFocused }.focusable().clickable { onClick() }
    ) {
        Surface(
            shape = RoundedCornerShape(4.dp),
            border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) AccentGold else Color(0xFF666666)),
            modifier = Modifier.fillMaxWidth().height(92.dp)
        ) {
            LogoBox(iconUrl, title, size = 92.dp, fillWidth = true)
        }
        Text(title, color = Color.White, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        if (!epg.isNullOrBlank()) {
            Text(epg, color = Color(0xFFBDBDBD), style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PosterShelfCard(title: String, coverUrl: String?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.width(114.dp).onFocusChanged { focused = it.isFocused }.focusable().clickable { onClick() }
    ) {
        Surface(
            shape = RoundedCornerShape(4.dp),
            border = if (focused) BorderStroke(2.dp, AccentGold) else null,
            modifier = Modifier.fillMaxWidth().aspectRatio(0.68f)
        ) {
            LogoBox(coverUrl, title, size = 160.dp, fillWidth = true)
        }
        Text(title, color = Color.White, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun LogoBox(url: String?, title: String, size: Dp, fillWidth: Boolean = false) {
    val initial = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Box(
        modifier = (if (fillWidth) Modifier.fillMaxSize() else Modifier.size(size)).background(Color(0xFF525252)),
        contentAlignment = Alignment.Center
    ) {
        Text(initial, color = AccentGold, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineMedium)
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
