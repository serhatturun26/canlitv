package com.example.tvxtream.ui

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Handler
import android.util.Base64
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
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
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.tvxtream.data.*
import com.example.tvxtream.network.LocalPlaylistServer
import com.example.tvxtream.network.XtreamApi
import com.example.tvxtream.network.buildQrBitmapAsync
import com.google.gson.JsonElement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

private val TopBlue = Color(0xFF2B5B9A)
private val ScreenBg = Color(0xFF363636)
private val CardBg = Color(0xFF444444)
private val AccentGold = Color(0xFFF5C518)
private val ActiveBlue = Color(0xFF3B82B6)
private val FocusFill = Color(0x66F5C518)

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

private data class EpgSlot(
    val currentTitle: String? = null,
    val nextTitle: String? = null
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

private fun isTelevisionDevice(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val hasLeanback = context.packageManager.hasSystemFeature("android.software.leanback")
    return isTvMode || hasLeanback
}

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

private fun formatEpgSubtitle(slot: EpgSlot?, fallback: String?): String {
    val current = slot?.currentTitle?.takeIf { it.isNotBlank() } ?: fallback?.takeIf { it.isNotBlank() }
    val next = slot?.nextTitle?.takeIf { it.isNotBlank() }
    return buildString {
        if (!current.isNullOrBlank()) append(current)
        if (!next.isNullOrBlank()) {
            if (isNotEmpty()) append("  •  Sonra: ")
            append(next)
        }
    }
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
            result[key] = CastMember(name = cleanName, role = role?.trim()?.takeIf { it.isNotEmpty() }, imageUrl = img)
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
                el.asString.split(",", "/", ";").map { it.trim() }.filter { it.isNotEmpty() }
                    .forEach { addMember(it, null, null) }
            }
            el.isJsonArray -> el.asJsonArray.forEach { item -> parseElement(item) }
            el.isJsonObject -> {
                val obj = el.asJsonObject
                val name = listOf("name", "actor", "original_name", "title")
                    .firstNotNullOfOrNull { k -> obj.get(k)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.trim() }
                val role = listOf("character", "role", "job")
                    .firstNotNullOfOrNull { k -> obj.get(k)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.trim() }
                val img = listOf("profile_path", "profilePath", "image", "avatar", "photo", "thumb", "picture", "url")
                    .firstNotNullOfOrNull { k -> obj.get(k)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.trim() }
                if (!name.isNullOrBlank()) addMember(name, role, img)
                else listOf("cast", "actors", "starring", "credits").forEach { k -> parseElement(obj.get(k)) }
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
            val m = cls.methods.firstOrNull { it.name.equals(name, ignoreCase = true) && it.parameterCount == 0 }
            if (m != null) m.invoke(obj)
            else cls.declaredFields.firstOrNull { it.name.replace("_", "").equals(name.replace("_", ""), ignoreCase = true) }
                ?.apply { isAccessible = true }?.get(obj)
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
        val res = XtreamApi.create(profile.host).getVodInfo(profile.username, profile.password, vodId = vodId)
        val info = res.info
        val vodMovieData: Map<String, JsonElement>? = res.movieData
        val castStr = jsonToDisplayText(info?.cast) ?: jsonToDisplayText(vodMovieData?.get("cast"))
        val actorsStr = jsonToDisplayText(info?.actors) ?: jsonToDisplayText(info?.starring)
            ?: jsonToDisplayText(vodMovieData?.get("actors")) ?: jsonToDisplayText(vodMovieData?.get("starring"))
        val mergedActors = listOfNotNull(actorsStr, castStr)
            .flatMap { it.split(",", "/", ";") }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .joinToString(", ").ifBlank { null }
        val castMembers = extractCastMembers(
            info?.castImages, info?.actorsImages, info?.tmdbCast, info?.credits,
            info?.cast, info?.actors, info?.starring,
            vodMovieData?.get("cast"), vodMovieData?.get("actors"), vodMovieData?.get("starring")
        )
        val resolvedName = info?.name ?: jsonToDisplayText(vodMovieData?.get("name")) ?: fallbackName
        val audioFromApi = listOfNotNull(vodMovieData?.get("audio"), vodMovieData?.get("languages"), vodMovieData?.get("language"))
            .flatMap { jsonToLanguageList(it) }
        val audioLangs = (audioFromApi + extractTitleLanguageTags(resolvedName)).distinct()
        val subtitleLangs = listOfNotNull(vodMovieData?.get("subtitles"), vodMovieData?.get("subtitle"))
            .flatMap { jsonToLanguageList(it) }.distinct()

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
        for (trackIdx in 0 until group.length) {
            val fmt = group.getTrackFormat(trackIdx)
            val lang = languageCodeToLabel(fmt.language) ?: "Varsayılan"
            val labelText = fmt.label?.takeIf { it.isNotBlank() }
            val chInfo = if (trackType == C.TRACK_TYPE_AUDIO && fmt.channelCount > 0) " (${fmt.channelCount}ch)" else ""
            val finalLabel = if (labelText != null && !labelText.equals(lang, ignoreCase = true)) "$lang · $labelText$chInfo" else "$lang$chInfo"
            list.add(MediaTrackOption(groupIdx, trackIdx, finalLabel, group.isTrackSelected(trackIdx)))
        }
    }
    return list
}

private fun applyPlayerWindowFlags(activity: Activity?, enabled: Boolean, brightness: Float? = null) {
    val act = activity ?: return
    runCatching {
        val window = act.window
        val attrs = window.attributes
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            if (brightness != null) {
                attrs.screenBrightness = brightness.coerceIn(0.05f, 1.0f)
                window.attributes = attrs
            }
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED)
            attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = attrs
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (enabled) {
            controller.hide(WindowInsetsCompat.Type.ime())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
private fun AdaptiveFocusableBox(
    isTv: Boolean,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    shape: Shape = RoundedCornerShape(8.dp),
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val showTvFocus = isTv && focused
    Box(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clip(shape)
            .border(
                width = if (showTvFocus) 3.dp else 0.dp,
                color = if (showTvFocus) AccentGold else Color.Transparent,
                shape = shape
            )
            .background(if (showTvFocus) FocusFill else Color.Transparent)
            .then(
                if (isTv) {
                    Modifier.onFocusChanged { focused = it.isFocused }.focusable()
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}

@Composable
private fun AdaptiveListRow(
    isTv: Boolean,
    selected: Boolean,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val showTvFocus = isTv && focused
    val bgColor = when {
        showTvFocus -> Color(0xFF5A4908)
        selected -> ActiveBlue
        else -> Color(0x99191D1B)
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .background(bgColor)
                .border(
                    width = if (showTvFocus) 2.dp else 0.dp,
                    color = if (showTvFocus) AccentGold else Color.Transparent
                )
                .then(
                    if (isTv) {
                        Modifier.onFocusChanged { focused = it.isFocused }.focusable()
                    } else {
                        Modifier
                    }
                )
                .clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .fillMaxHeight()
                    .background(
                        when {
                            showTvFocus -> AccentGold
                            selected -> Color.White
                            else -> Color.Transparent
                        }
                    )
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(if (selected && !showTvFocus) Color.White else Color.Transparent)
        )
    }
}

@Composable
private fun SatelliteZapBanner(
    channelNumber: Int?,
    title: String,
    subtitle: String,
    logoUrl: String?,
    audioSummary: String?,
    hasSubtitle: Boolean,
    isLive: Boolean,
    bufferedDelayLabel: String? = null,
    modifier: Modifier = Modifier
) {
    val numText = channelNumber?.coerceAtLeast(1)?.toString()?.padStart(3, '0') ?: "---"
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
        shape = RoundedCornerShape(12.dp),
        color = Color(0xE612151A),
        border = BorderStroke(1.dp, Color(0x55F5C518))
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Brush.horizontalGradient(listOf(AccentGold, ActiveBlue, Color.Transparent)))
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF1F2530),
                    border = BorderStroke(1.dp, AccentGold)
                ) {
                    Text(
                        text = numText,
                        color = AccentGold,
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xFF262A30),
                    modifier = Modifier.width(68.dp).height(44.dp)
                ) {
                    LogoBox(url = logoUrl, title = title, size = 44.dp, fillWidth = true)
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle.ifBlank { "EPG bilgisi bekleniyor" },
                        color = Color(0xFFD1D5DB),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!bufferedDelayLabel.isNullOrBlank()) {
                        Surface(color = Color(0xFF27272A), shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, Color(0xFF71717A))) {
                            Text(
                                text = bufferedDelayLabel,
                                color = Color(0xFFE4E4E7),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (!audioSummary.isNullOrBlank()) {
                        Surface(color = Color(0xFF1E3A5F), shape = RoundedCornerShape(4.dp)) {
                            Text(
                                text = audioSummary,
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (hasSubtitle) {
                        Surface(color = Color(0xFF2D2A1E), shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, AccentGold)) {
                            Text(
                                text = "SUB",
                                color = AccentGold,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (isLive) {
                        Surface(color = Color(0xFF991B1B), shape = RoundedCornerShape(4.dp)) {
                            Text(
                                text = "CANLI",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QrUploadDialog(
    onDismiss: () -> Unit,
    onProfileUploaded: (XtreamProfile) -> Unit
) {
    val context = LocalContext.current
    var serverUrl by remember { mutableStateOf<String?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val server = remember {
        LocalPlaylistServer(port = 8080) { profile ->
            Handler(context.mainLooper).post {
                onProfileUploaded(profile)
                onDismiss()
            }
        }
    }

    DisposableEffect(Unit) {
        serverUrl = server.start()
        onDispose { server.stop() }
    }

    LaunchedEffect(serverUrl) {
        val url = serverUrl ?: return@LaunchedEffect
        qrBitmap = buildQrBitmapAsync(url)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF22252A),
        title = { Text("QR ile Liste Yükle", color = Color.White) },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val bmp = qrBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "QR Kod",
                        modifier = Modifier.size(220.dp).background(Color.White).padding(8.dp)
                    )
                } else {
                    CircularProgressIndicator(color = AccentGold)
                }
                Text(serverUrl ?: "Yerel Wi-Fi IP adresi bulunamadı.", color = AccentGold, fontWeight = FontWeight.Bold)
                Text(
                    "Telefonu aynı Wi-Fi ağına bağla, QR'ı okut veya adresi tarayıcıda aç.",
                    color = Color(0xFFD1D5DB),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Kapat", color = Color.White) } }
    )
}

@Composable
private fun LanguageBadgesRow(audioLanguages: List<String>, subtitleLanguages: List<String>) {
    if (audioLanguages.isEmpty() && subtitleLanguages.isEmpty()) return
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(audioLanguages) { lang ->
            Surface(color = Color(0xFF1E3A5F), shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, Color(0xFF60A5FA))) {
                Text("Ses: $lang", color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
        items(subtitleLanguages) { lang ->
            Surface(color = Color(0xFF2D2A1E), shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, AccentGold)) {
                Text("Altyazı: $lang", color = AccentGold, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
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
                Column(modifier = Modifier.width(78.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(shape = CircleShape, color = Color(0xFF3F3F46), border = BorderStroke(1.dp, Color(0xFF6B7280)), modifier = Modifier.size(64.dp)) {
                        LogoBox(url = member.imageUrl, title = member.name, size = 64.dp, fillWidth = true)
                    }
                    Text(member.name, color = Color(0xFFE5E7EB), style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    if (!member.role.isNullOrBlank()) {
                        Text(member.role, color = Color(0xFF9CA3AF), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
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
    val isTv = remember(context) { isTelevisionDevice(context) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val scope = rememberCoroutineScope()
    val storage = remember { ProfileStorage(context) }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    var profiles by remember { mutableStateOf(storage.loadProfiles()) }
    var activeId by remember { mutableStateOf(storage.loadActiveProfileId()) }
    val activeProfile = profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()

    var importOptions by remember { mutableStateOf(storage.loadImportOptions()) }
    var favorites by remember { mutableStateOf(storage.loadFavorites()) }
    var history by remember { mutableStateOf(storage.loadHistory()) }

    var route by remember { mutableStateOf(if (profiles.isEmpty()) ScreenRoute.PLAYLISTS else ScreenRoute.CATALOG) }
    var activeTab by remember { mutableStateOf(CatalogTab.LIVE) }
    var expandedCategoryId by remember { mutableStateOf<String?>(null) }
    var showDrawer by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val liveShelfState = rememberLazyListState()
    val seriesShelfState = rememberLazyListState()
    val vodShelfState = rememberLazyListState()
    val gridStates = remember { mutableStateMapOf<String, LazyGridState>() }
    val landscapeLeftListState = rememberLazyListState()

    fun getGridState(tab: CatalogTab, categoryId: String): LazyGridState =
        gridStates.getOrPut("${tab.name}_$categoryId") { LazyGridState() }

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
    val epgSlotsByStreamId = remember { mutableStateMapOf<Int, EpgSlot>() }
    var epgFetchJob by remember { mutableStateOf<Job?>(null) }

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
    var mobileLocked by remember { mutableStateOf(false) }
    var phoneBrightness by remember { mutableStateOf<Float?>(null) }
    var gestureFeedback by remember { mutableStateOf<String?>(null) }

    var showDrawerInPlayer by remember { mutableStateOf(false) }
    var showControlsOverlay by remember { mutableStateOf(false) }
    var showZapBanner by remember { mutableStateOf(false) }
    var zapBannerTrigger by remember { mutableIntStateOf(0) }
    var showTrackDialog by remember { mutableStateOf(false) }
    var audioTrackOptions by remember { mutableStateOf<List<MediaTrackOption>>(emptyList()) }
    var subtitleTrackOptions by remember { mutableStateOf<List<MediaTrackOption>>(emptyList()) }
    var lastInteractionMs by remember { mutableStateOf(0L) }
    val dilButtonFocus = remember { FocusRequester() }
    val playerOverlayFocus = remember { FocusRequester() }
    val drawerBackFocus = remember { FocusRequester() }
    val landscapeLeftFocus = remember { FocusRequester() }

    var playerErrorText by remember { mutableStateOf<String?>(null) }
    var nowPlayingTitle by remember { mutableStateOf("") }
    var nowPlayingSubtitle by remember { mutableStateOf("") }
    var nowPlayingFavKey by remember { mutableStateOf<String?>(null) }
    var currentLiveIndex by remember { mutableStateOf(-1) }
    var previousLiveIndex by remember { mutableStateOf(-1) }
    var channelDigitBuffer by remember { mutableStateOf("") }
    var channelDigitTrigger by remember { mutableIntStateOf(0) }
    var reconnectAttempts by remember { mutableIntStateOf(0) }
    var reconnectingBanner by remember { mutableStateOf<String?>(null) }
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

    val loadControl = remember {
        DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 45_000, 3_500, 6_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
    }

    val exoPlayer = remember {
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .build()
            .apply { playWhenReady = true }
    }

    val flatSeriesEpisodes by remember {
        derivedStateOf { seriesSeasons.value.flatMap { (seasonKey, eps) -> eps.map { seasonKey to it } } }
    }

    fun hideImeNow() {
        searchOpen = false
        showDrawer = false
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        activity?.currentFocus?.clearFocus()
    }

    fun refreshTracks(tracks: Tracks) {
        audioTrackOptions = extractTrackOptions(tracks, C.TRACK_TYPE_AUDIO)
        subtitleTrackOptions = extractTrackOptions(tracks, C.TRACK_TYPE_TEXT)
    }

    fun selectTrack(trackType: @C.TrackType Int, option: MediaTrackOption?) {
        val tracks = exoPlayer.currentTracks
        val builder = trackSelector.parameters.buildUpon()
        if (option == null) builder.setTrackTypeDisabled(trackType, true)
        else {
            builder.setTrackTypeDisabled(trackType, false)
            tracks.groups.getOrNull(option.groupIndex)?.let { group ->
                builder.clearOverridesOfType(trackType)
                builder.addOverride(TrackSelectionOverride(group.mediaTrackGroup, listOf(option.trackIndex)))
            }
        }
        trackSelector.parameters = builder.build()
        refreshTracks(exoPlayer.currentTracks)
    }

    fun closePlayer() {
        playerErrorText = null
        reconnectingBanner = null
        gestureFeedback = null
        mobileLocked = false
        channelDigitBuffer = ""
        showDrawer = false
        showDrawerInPlayer = false
        showTrackDialog = false
        showControlsOverlay = false
        showZapBanner = false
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
        val pct = readVolumePercent()
        volumePercent = pct
        if (!isTv) gestureFeedback = "Ses: %$pct"
    }

    fun seekRelativeMs(deltaMs: Long) {
        if (playerMode == PlayerMediaMode.LIVE && durationMs <= 0L) return
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
        exoPlayer.seekTo(target)
        gestureFeedback = if (deltaMs >= 0) "+${deltaMs / 1000} sn" else "${deltaMs / 1000} sn"
    }

    fun digitFromKeyCode(keyCode: Int): Char? = when (keyCode) {
        KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> '0'
        KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> '1'
        KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> '2'
        KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> '3'
        KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> '4'
        KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> '5'
        KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> '6'
        KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> '7'
        KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> '8'
        KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> '9'
        else -> null
    }

    fun fetchEpg(profile: XtreamProfile, streamId: Int) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val res = XtreamApi.create(profile.host)
                    .getShortEpg(profile.username, profile.password, streamId = streamId, limit = 2)
                val current = decodeEpgTitle(res.listings.getOrNull(0)?.title)
                val next = decodeEpgTitle(res.listings.getOrNull(1)?.title)
                if (!current.isNullOrBlank() || !next.isNullOrBlank()) {
                    withContext(Dispatchers.Main) {
                        val slot = EpgSlot(currentTitle = current, nextTitle = next)
                        if (!current.isNullOrBlank()) epgByStreamId[streamId] = current
                        epgSlotsByStreamId[streamId] = slot
                        if (playerMode == PlayerMediaMode.LIVE && liveStreams.getOrNull(currentLiveIndex)?.streamId == streamId) {
                            nowPlayingSubtitle = formatEpgSubtitle(slot, current)
                        }
                    }
                }
            }
        }
    }

    fun prefetchAllLiveEpg(profile: XtreamProfile, streams: List<LiveStreamItem>) {
        epgFetchJob?.cancel()
        epgFetchJob = scope.launch(Dispatchers.IO) {
            val uniqueIds = streams.map { it.streamId }.distinct()
            uniqueIds.chunked(6).forEach { batch ->
                while (showDrawerInPlayer) {
                    delay(1000L)
                }
                batch.forEach { streamId ->
                    if (!epgSlotsByStreamId.containsKey(streamId)) {
                        runCatching {
                            val res = XtreamApi.create(profile.host)
                                .getShortEpg(profile.username, profile.password, streamId = streamId, limit = 2)
                            val current = decodeEpgTitle(res.listings.getOrNull(0)?.title)
                            val next = decodeEpgTitle(res.listings.getOrNull(1)?.title)
                            if (!current.isNullOrBlank() || !next.isNullOrBlank()) {
                                withContext(Dispatchers.Main) {
                                    val slot = EpgSlot(currentTitle = current, nextTitle = next)
                                    if (!current.isNullOrBlank()) epgByStreamId[streamId] = current
                                    epgSlotsByStreamId[streamId] = slot
                                    if (playerMode == PlayerMediaMode.LIVE && liveStreams.getOrNull(currentLiveIndex)?.streamId == streamId) {
                                        nowPlayingSubtitle = formatEpgSubtitle(slot, current)
                                    }
                                }
                            }
                        }
                    }
                }
                delay(500L)
            }
        }
    }

    fun loadCatalog(profile: XtreamProfile, opts: ImportOptions = importOptions) {
        scope.launch {
            epgFetchJob?.cancel()
            isLoading = true
            statusText = ""
            liveCategories = emptyList(); liveStreams = emptyList()
            seriesCategories = emptyList(); seriesList = emptyList()
            selectedSeries = null; selectedSeriesMeta = null; seriesSeasons.value = emptyList()
            vodCategories = emptyList(); vodStreams = emptyList()
            selectedVod = null; selectedVodMeta = null; expandedCategoryId = null

            runCatching {
                val api = XtreamApi.create(profile.host)
                if (opts.importLive) {
                    liveCategories = api.getLiveCategories(profile.username, profile.password)
                    liveStreams = api.getLiveStreams(profile.username, profile.password)
                    liveStreams.take(12).forEach { fetchEpg(profile, it.streamId) }
                    prefetchAllLiveEpg(profile, liveStreams)
                }
                if (opts.importSeries) {
                    seriesCategories = api.getSeriesCategories(profile.username, profile.password)
                    seriesList = api.getSeries(profile.username, profile.password)
                }
                if (opts.importVod) {
                    vodCategories = api.getVodCategories(profile.username, profile.password)
                    vodStreams = api.getVodStreams(profile.username, profile.password)
                }
            }.onFailure { e -> statusText = "Bağlantı hatası: ${e.localizedMessage ?: "Sunucuya ulaşılamadı"}" }
            isLoading = false
        }
    }

    fun applyUploadedProfile(profile: XtreamProfile) {
        val updated = profiles + profile
        profiles = updated; activeId = profile.id
        storage.saveProfiles(updated); storage.saveActiveProfileId(profile.id)
        route = ScreenRoute.CATALOG
        if (profile.username.isNotBlank() && profile.password.isNotBlank()) loadCatalog(profile)
        else statusText = "M3U URL kaydedildi"
    }

    fun openVod(item: VodStreamItem) {
        val prof = activeProfile ?: return
        selectedVod = item; selectedVodMeta = null; vodPlotExpanded = false; loadingVodMeta = true
        scope.launch {
            selectedVodMeta = fetchVodDetailSafe(prof, item.streamId, item.name)
            loadingVodMeta = false
        }
    }

    fun playLive(item: LiveStreamItem, index: Int? = null) {
        val prof = activeProfile ?: return
        hideImeNow()
        val useTs = importOptions.streamFormat.equals("TS", ignoreCase = true)
        val ext1 = if (useTs) "ts" else "m3u8"
        val ext2 = if (useTs) "m3u8" else "ts"
        val url1 = "${prof.host}/live/${prof.username}/${prof.password}/${item.streamId}.$ext1"
        val url2 = "${prof.host}/live/${prof.username}/${prof.password}/${item.streamId}.$ext2"

        playerErrorText = null; playerMode = PlayerMediaMode.LIVE
        val resolvedIndex = index ?: liveStreams.indexOfFirst { it.streamId == item.streamId }
        if (currentLiveIndex in liveStreams.indices && currentLiveIndex != resolvedIndex) previousLiveIndex = currentLiveIndex
        reconnectAttempts = 0; reconnectingBanner = null; channelDigitBuffer = ""
        currentLiveIndex = resolvedIndex; nowPlayingTitle = item.name
        nowPlayingSubtitle = formatEpgSubtitle(epgSlotsByStreamId[item.streamId], epgByStreamId[item.streamId])
        nowPlayingFavKey = "live_${item.streamId}"
        fallbackUrl = url2; currentUrl = url1; playerVisible = true
        showDrawerInPlayer = false; showControlsOverlay = false; showZapBanner = true; zapBannerTrigger += 1
        lastInteractionMs = System.currentTimeMillis()
        if (resolvedIndex in liveStreams.indices) scope.launch { drawerLiveListState.scrollToItem(resolvedIndex) }
        history = storage.pushHistory(WatchHistoryItem("live_${item.streamId}", item.name, "Canlı · ${importOptions.streamFormat}", url1, url2, true, item.streamId))
        fetchEpg(prof, item.streamId)
    }

    fun switchToLastLiveChannel() {
        if (playerMode == PlayerMediaMode.LIVE && previousLiveIndex in liveStreams.indices && previousLiveIndex != currentLiveIndex) {
            playLive(liveStreams[previousLiveIndex], previousLiveIndex)
        }
    }

    fun playVod(item: VodStreamItem, index: Int? = null) {
        val prof = activeProfile ?: return
        hideImeNow()
        val ext = item.containerExtension?.ifBlank { "mp4" } ?: "mp4"
        val url = "${prof.host}/movie/${prof.username}/${prof.password}/${item.streamId}.$ext"
        playerErrorText = null; reconnectingBanner = null; reconnectAttempts = 0; playerMode = PlayerMediaMode.VOD
        selectedVod = item
        val resolvedIndex = index ?: vodStreams.indexOfFirst { it.streamId == item.streamId }
        currentVodIndex = resolvedIndex
        nowPlayingTitle = selectedVodMeta?.name ?: item.name
        nowPlayingSubtitle = (selectedVodMeta?.rating ?: item.rating)?.takeIf { it.isNotBlank() } ?: ""
        nowPlayingFavKey = "vod_${item.streamId}"
        fallbackUrl = null; currentUrl = url; playerVisible = true
        showDrawerInPlayer = false; showControlsOverlay = false; showZapBanner = true; zapBannerTrigger += 1
        lastInteractionMs = System.currentTimeMillis()
        if (resolvedIndex in vodStreams.indices) scope.launch { drawerVodListState.scrollToItem(resolvedIndex) }
        history = storage.pushHistory(WatchHistoryItem("vod_${item.streamId}", item.name, "Film · ${ext.uppercase()}", url))
    }

    fun openSeries(serie: SeriesItem) {
        val prof = activeProfile ?: return
        selectedSeries = serie; selectedSeriesMeta = null; seriesSeasons.value = emptyList()
        expandedSeasonKey = null; plotExpanded = false; loadingEpisodes = true
        scope.launch {
            runCatching {
                val info = XtreamApi.create(prof.host).getSeriesInfo(prof.username, prof.password, seriesId = serie.seriesId)
                selectedSeriesMeta = info.info
                seriesSeasons.value = info.episodes.entries.sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }.map { it.key to it.value }
            }
            loadingEpisodes = false
        }
    }

    fun playEpisode(serieName: String, season: String, ep: SeriesEpisode, flatIndex: Int? = null) {
        val prof = activeProfile ?: return
        hideImeNow()
        val ext = ep.containerExtension?.ifBlank { "mp4" } ?: "mp4"
        val epTitle = ep.title.ifBlank { "Bölüm ${ep.episodeNum}" }
        val url = "${prof.host}/series/${prof.username}/${prof.password}/${ep.id}.$ext"
        playerErrorText = null; reconnectingBanner = null; reconnectAttempts = 0; playerMode = PlayerMediaMode.SERIES
        playingEpisodeId = ep.id
        val resolvedIndex = flatIndex ?: flatSeriesEpisodes.indexOfFirst { it.second.id == ep.id }
        currentEpisodeFlatIndex = resolvedIndex
        nowPlayingTitle = "$serieName | S${season.padStart(2, '0')}E${ep.episodeNum.toString().padStart(2, '0')}"
        nowPlayingSubtitle = epTitle; nowPlayingFavKey = null; fallbackUrl = null; currentUrl = url; playerVisible = true
        showDrawerInPlayer = false; showControlsOverlay = false; showZapBanner = true; zapBannerTrigger += 1
        lastInteractionMs = System.currentTimeMillis()
        if (resolvedIndex in flatSeriesEpisodes.indices) scope.launch { drawerSeriesListState.scrollToItem(resolvedIndex) }
        history = storage.pushHistory(WatchHistoryItem("ep_${ep.id}", "$serieName · S${season}B${ep.episodeNum} - $epTitle", "Dizi · ${ext.uppercase()}", url))
    }

    fun stepPlayerMedia(delta: Int) {
        hideImeNow()
        when (playerMode) {
            PlayerMediaMode.LIVE -> if (liveStreams.isNotEmpty()) {
                val next = ((if (currentLiveIndex >= 0) currentLiveIndex else 0) + delta + liveStreams.size) % liveStreams.size
                playLive(liveStreams[next], next)
            }
            PlayerMediaMode.SERIES -> {
                val serie = selectedSeries ?: return
                if (flatSeriesEpisodes.isEmpty()) return
                val next = ((if (currentEpisodeFlatIndex >= 0) currentEpisodeFlatIndex else 0) + delta + flatSeriesEpisodes.size) % flatSeriesEpisodes.size
                val (seasonKey, ep) = flatSeriesEpisodes[next]
                playEpisode(serie.name, seasonKey, ep, next)
            }
            PlayerMediaMode.VOD -> if (vodStreams.isNotEmpty()) {
                val next = ((if (currentVodIndex >= 0) currentVodIndex else 0) + delta + vodStreams.size) % vodStreams.size
                val v = vodStreams[next]; openVod(v); playVod(v, next)
            }
        }
    }

    LaunchedEffect(showDrawerInPlayer) {
        if (showDrawerInPlayer && playerMode == PlayerMediaMode.LIVE && currentLiveIndex in liveStreams.indices) {
            drawerLiveListState.scrollToItem((currentLiveIndex - 2).coerceAtLeast(0))
        }
    }

    LaunchedEffect(channelDigitTrigger) {
        if (!isTv || channelDigitTrigger == 0 || channelDigitBuffer.isEmpty()) return@LaunchedEffect
        val snap = channelDigitBuffer
        delay(1200)
        if (channelDigitBuffer == snap) {
            val number = snap.toIntOrNull()
            channelDigitBuffer = ""
            if (playerMode == PlayerMediaMode.LIVE && number != null && number - 1 in liveStreams.indices) {
                playLive(liveStreams[number - 1], number - 1)
            }
        }
    }

    LaunchedEffect(playerVisible, zapBannerTrigger) {
        if (!playerVisible || zapBannerTrigger == 0) return@LaunchedEffect
        delay(9000L)
        showZapBanner = false
    }

    LaunchedEffect(gestureFeedback) {
        if (gestureFeedback != null) {
            delay(900)
            gestureFeedback = null
        }
    }

    LaunchedEffect(playerVisible, showControlsOverlay, showDrawerInPlayer, showTrackDialog, isPlaying, lastInteractionMs) {
        if (playerVisible && showControlsOverlay && !showDrawerInPlayer && !showTrackDialog && isPlaying) {
            delay(5000)
            showControlsOverlay = false
        }
    }

    LaunchedEffect(playerVisible, showControlsOverlay, showDrawerInPlayer, showTrackDialog) {
        if (!playerVisible || !isTv) return@LaunchedEffect
        hideImeNow()
        delay(80)
        when {
            showTrackDialog -> Unit
            showDrawerInPlayer -> runCatching { drawerBackFocus.requestFocus() }
            showControlsOverlay -> runCatching { dilButtonFocus.requestFocus() }
            else -> runCatching { playerOverlayFocus.requestFocus() }
        }
    }

    LaunchedEffect(isTv, isLandscape, activeTab, selectedSeries?.seriesId, selectedVod?.streamId) {
        if (isTv && isLandscape && !playerVisible && route == ScreenRoute.CATALOG && (selectedSeries != null || selectedVod != null)) {
            delay(120)
            runCatching { landscapeLeftFocus.requestFocus() }
        }
    }

    LaunchedEffect(volumePercent) {
        if (volumePercent != null) {
            delay(1400)
            volumePercent = null
        }
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) = refreshTracks(tracks)
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) { playerErrorText = null; reconnectingBanner = null; reconnectAttempts = 0 }
            }
            override fun onPlayerError(error: PlaybackException) {
                val alt = fallbackUrl
                if (alt != null && alt != currentUrl) {
                    fallbackUrl = null; reconnectingBanner = "Alternatif akış deneniyor..."; currentUrl = alt; return
                }
                val isNetworkError = error.errorCode in listOf(
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
                    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                    PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
                )
                if (playerMode == PlayerMediaMode.LIVE && isNetworkError && reconnectAttempts < 3 && currentUrl != null) {
                    reconnectAttempts += 1
                    reconnectingBanner = "Yayın koptu, yeniden bağlanılıyor ($reconnectAttempts/3)..."
                    scope.launch {
                        delay((reconnectAttempts * 1500L).coerceAtMost(5000L))
                        val url = currentUrl ?: return@launch
                        val liveItem = MediaItem.Builder()
                            .setUri(url)
                            .setLiveConfiguration(
                                MediaItem.LiveConfiguration.Builder()
                                    .setTargetOffsetMs(10_000L)
                                    .setMinOffsetMs(6_000L)
                                    .setMaxOffsetMs(20_000L)
                                    .build()
                            )
                            .build()
                        runCatching { exoPlayer.setMediaItem(liveItem); exoPlayer.prepare(); exoPlayer.play() }
                    }
                    return
                }
                reconnectingBanner = null
                playerErrorText = if (error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED || error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)
                    "Codec/Decoder hatası (${error.errorCodeName})." else "Oynatma hatası: ${error.errorCodeName}"
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            epgFetchJob?.cancel()
            exoPlayer.removeListener(listener)
            runCatching { exoPlayer.release() }
            applyPlayerWindowFlags(activity, false)
            runCatching { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        }
    }

    DisposableEffect(playerVisible, isTv, phoneBrightness) {
        if (playerVisible) {
            hideImeNow()
            if (isTv) runCatching { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
            applyPlayerWindowFlags(activity, true, if (!isTv) phoneBrightness else null)
        } else {
            applyPlayerWindowFlags(activity, false)
            runCatching { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        }
        onDispose { if (playerVisible) applyPlayerWindowFlags(activity, false) }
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
        audioTrackOptions = emptyList(); subtitleTrackOptions = emptyList()
        val mediaItem = if (playerMode == PlayerMediaMode.LIVE) {
            MediaItem.Builder()
                .setUri(url)
                .setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setTargetOffsetMs(10_000L)
                        .setMinOffsetMs(6_000L)
                        .setMaxOffsetMs(20_000L)
                        .build()
                )
                .build()
        } else {
            MediaItem.fromUri(url)
        }
        runCatching { exoPlayer.setMediaItem(mediaItem); exoPlayer.prepare(); exoPlayer.play() }
            .onFailure { reconnectingBanner = null; playerErrorText = "Akış başlatılamadı" }
    }

    LaunchedEffect(activeProfile?.id) {
        val prof = activeProfile ?: return@LaunchedEffect
        if (liveStreams.isEmpty() && vodStreams.isEmpty() && seriesList.isEmpty()) loadCatalog(prof)
    }

    BackHandler(enabled = playerVisible) {
        when {
            mobileLocked -> gestureFeedback = "Ekran kilitli — açmak için kilide dokun"
            showTrackDialog -> showTrackDialog = false
            showDrawerInPlayer -> showDrawerInPlayer = false
            else -> closePlayer()
        }
    }
    BackHandler(enabled = !playerVisible && route == ScreenRoute.CATALOG && expandedSeasonKey != null) { expandedSeasonKey = null }
    BackHandler(enabled = !playerVisible && route == ScreenRoute.CATALOG && expandedSeasonKey == null && selectedSeries != null) { selectedSeries = null; selectedSeriesMeta = null }
    BackHandler(enabled = !playerVisible && route == ScreenRoute.CATALOG && selectedSeries == null && selectedVod != null) { selectedVod = null; selectedVodMeta = null }
    BackHandler(enabled = !playerVisible && route == ScreenRoute.CATALOG && selectedSeries == null && selectedVod == null && expandedCategoryId != null) { expandedCategoryId = null }

    val colorScheme = darkColorScheme(primary = TopBlue, onPrimary = Color.White, background = ScreenBg, surface = CardBg, onBackground = Color.White, onSurface = Color.White)

    MaterialTheme(colorScheme = colorScheme) {
        if (showQrDialog) {
            QrUploadDialog(onDismiss = { showQrDialog = false }, onProfileUploaded = { applyUploadedProfile(it) })
        }

        Box(modifier = Modifier.fillMaxSize().background(ScreenBg)) {
            if (!playerVisible) {
                val hideTopBarForDetail = !isLandscape && route == ScreenRoute.CATALOG && (
                    (activeTab == CatalogTab.SERIES && selectedSeries != null) || (activeTab == CatalogTab.VOD && selectedVod != null)
                    )

                Scaffold(
                    containerColor = ScreenBg,
                    topBar = {
                        if (!hideTopBarForDetail) {
                            TopAppBar(
                                colors = TopAppBarDefaults.topAppBarColors(containerColor = TopBlue),
                                navigationIcon = {
                                    if (route == ScreenRoute.ADD_XTREAM || route == ScreenRoute.ADD_URL) {
                                        AdaptiveFocusableBox(isTv, Modifier.size(48.dp), onClick = { route = ScreenRoute.PLAYLISTS }) {
                                            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                                        }
                                    } else {
                                        AdaptiveFocusableBox(isTv, Modifier.size(48.dp), onClick = { showDrawer = !showDrawer }) {
                                            Icon(Icons.Default.Menu, null, tint = Color.White)
                                        }
                                    }
                                },
                                title = {
                                    if (searchOpen && route == ScreenRoute.CATALOG) {
                                        OutlinedTextField(value = searchQuery, onValueChange = { searchQuery = it }, singleLine = true, placeholder = { Text("Ara...", color = Color(0xFFE0E7FF)) }, modifier = Modifier.fillMaxWidth())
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
                                                AdaptiveFocusableBox(isTv, Modifier.size(48.dp), onClick = { showAddMenu = true }) { Icon(Icons.Default.MoreVert, null, tint = Color.White) }
                                                DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }, containerColor = Color(0xFF232325)) {
                                                    DropdownMenuItem(text = { Text("QR ile Liste Yükle", color = AccentGold) }, onClick = { showAddMenu = false; showQrDialog = true })
                                                    DropdownMenuItem(text = { Text("URL Ekle", color = Color.White) }, onClick = { showAddMenu = false; route = ScreenRoute.ADD_URL })
                                                    DropdownMenuItem(text = { Text("Xtream kodu giriş", color = Color.White) }, onClick = { showAddMenu = false; route = ScreenRoute.ADD_XTREAM })
                                                }
                                            }
                                        }
                                        ScreenRoute.ADD_XTREAM -> AdaptiveFocusableBox(isTv, Modifier.size(48.dp), onClick = {
                                            val cleanHost = normalizeHostInput(formHost); val u = formUser.trim(); val p = formPass.trim()
                                            if (cleanHost.isNotBlank() && u.isNotBlank() && p.isNotBlank()) {
                                                storage.saveImportOptions(importOptions)
                                                applyUploadedProfile(XtreamProfile(UUID.randomUUID().toString(), formTitle.ifBlank { u }, cleanHost, u, p))
                                            }
                                        }) { Icon(Icons.Default.Check, null, tint = Color.White) }
                                        ScreenRoute.ADD_URL -> AdaptiveFocusableBox(isTv, Modifier.size(48.dp), onClick = {
                                            val raw = formM3uUrl.trim()
                                            if (raw.isNotBlank()) applyUploadedProfile(XtreamProfile(UUID.randomUUID().toString(), formTitle.ifBlank { "M3U Liste" }, normalizeHostInput(raw), "", ""))
                                        }) { Icon(Icons.Default.Check, null, tint = Color.White) }
                                        ScreenRoute.CATALOG -> {
                                            AdaptiveFocusableBox(isTv, Modifier.size(48.dp), onClick = { searchOpen = !searchOpen; if (!searchOpen) searchQuery = "" }) { Icon(Icons.Default.Search, null, tint = Color.White) }
                                            AdaptiveFocusableBox(isTv, Modifier.size(48.dp), onClick = { activeProfile?.let { loadCatalog(it) } }) { Icon(Icons.Default.Refresh, null, tint = Color.White) }
                                            Box {
                                                AdaptiveFocusableBox(isTv, Modifier.size(48.dp), onClick = { showAddMenu = true }) { Icon(Icons.Default.MoreVert, null, tint = Color.White) }
                                                DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }, containerColor = Color(0xFF232325)) {
                                                    DropdownMenuItem(text = { Text("QR ile Liste Yükle", color = AccentGold) }, onClick = { showAddMenu = false; showQrDialog = true })
                                                    DropdownMenuItem(text = { Text("Çalma Listeleri", color = Color.White) }, onClick = { showAddMenu = false; route = ScreenRoute.PLAYLISTS })
                                                    DropdownMenuItem(text = { Text("Xtream kodu giriş", color = Color.White) }, onClick = { showAddMenu = false; route = ScreenRoute.ADD_XTREAM })
                                                }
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
                                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    if (profiles.isEmpty()) {
                                        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("TV kanalları için M3U veya XSPF dosyalarına veya linklerine ulaşabilmek için TV sağlayıcınız ile iletişim kurun", color = Color(0xFFD1D5DB), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
                                            Spacer(Modifier.height(16.dp))
                                            AdaptiveFocusableBox(isTv, Modifier.height(48.dp).padding(horizontal = 20.dp), onClick = { showQrDialog = true }) { Text("QR ile Liste Yükle", color = Color.White, fontWeight = FontWeight.Bold) }
                                            Spacer(Modifier.height(10.dp))
                                            AdaptiveFocusableBox(isTv, Modifier.height(48.dp).padding(horizontal = 16.dp), onClick = { showAddMenu = true }) {
                                                Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Add, null, tint = Color.White); Spacer(Modifier.width(6.dp)); Text("Çalma listesi ekle", color = Color.White, style = MaterialTheme.typography.titleMedium) }
                                            }
                                        }
                                    } else {
                                        profiles.forEach { prof ->
                                            AdaptiveListRow(isTv, prof.id == activeId, onClick = { activeId = prof.id; storage.saveActiveProfileId(prof.id); route = ScreenRoute.CATALOG; loadCatalog(prof) }) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(prof.title, color = Color.White, fontWeight = FontWeight.SemiBold)
                                                    Text("${prof.host} · ${prof.username}", color = Color(0xFFCBD5E1), style = MaterialTheme.typography.bodySmall)
                                                }
                                                if (prof.id == activeId) Icon(Icons.Default.Check, null, tint = AccentGold)
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            AdaptiveFocusableBox(isTv, Modifier.height(44.dp).padding(horizontal = 14.dp), onClick = { showQrDialog = true }) { Text("QR Yükle", color = AccentGold, fontWeight = FontWeight.Bold) }
                                            AdaptiveFocusableBox(isTv, Modifier.height(44.dp).padding(horizontal = 14.dp), onClick = { showAddMenu = true }) { Text("+ Çalma listesi ekle", color = Color.White) }
                                        }
                                    }
                                }
                            }
                            ScreenRoute.ADD_XTREAM -> {
                                LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    item { Text("Xtream kodu giriş bilgileri", color = Color(0xFFE5E7EB)) }
                                    item { OutlinedTextField(value = formHost, onValueChange = { formHost = it }, placeholder = { Text("Sunucu:Port", color = Color(0xFF9CA3AF)) }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                                    item { OutlinedTextField(value = formUser, onValueChange = { formUser = it }, placeholder = { Text("Giriş", color = Color(0xFF9CA3AF)) }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                                    item {
                                        OutlinedTextField(
                                            value = formPass, onValueChange = { formPass = it }, placeholder = { Text("Parola", color = Color(0xFF9CA3AF)) }, singleLine = true,
                                            visualTransformation = if (formPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                            trailingIcon = { TextButton(onClick = { formPasswordVisible = !formPasswordVisible }) { Text(if (formPasswordVisible) "Gizle" else "Göster", color = Color.White) } },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    item { OutlinedTextField(value = formTitle, onValueChange = { formTitle = it }, placeholder = { Text("Oynatma listesi ismi (Opsiyonel)", color = Color(0xFF9CA3AF)) }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                                    item {
                                        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                                            Column(modifier = Modifier.padding(12.dp)) {
                                                Text("Akış formatı", color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall)
                                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                                                    listOf("TS", "HLS").forEach { fmt -> FilterChip(selected = importOptions.streamFormat == fmt, onClick = { importOptions = importOptions.copy(streamFormat = fmt) }, label = { Text(fmt) }) }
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
                                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    Text("Lütfen çalma listeniz için bir URL girin", color = Color(0xFFE5E7EB))
                                    OutlinedTextField(value = formM3uUrl, onValueChange = { formM3uUrl = it }, label = { Text("Oynatma listesi URL", color = Color.White) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = formTitle, onValueChange = { formTitle = it }, placeholder = { Text("Oynatma listesi ismi (Opsiyonel)", color = Color(0xFF9CA3AF)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { formCatchHeaders = !formCatchHeaders }) {
                                        Text(if (formCatchHeaders) "▾" else "▸", color = Color.White); Spacer(Modifier.width(6.dp)); Text("YAKALA", color = Color.White, fontWeight = FontWeight.Medium)
                                    }
                                    if (formCatchHeaders) OutlinedTextField(value = formUserAgent, onValueChange = { formUserAgent = it }, placeholder = { Text("User-Agent", color = Color(0xFF9CA3AF)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                }
                            }
                            ScreenRoute.CATALOG -> {
                                val activeSerie = selectedSeries
                                val activeVod = selectedVod

                                if (isLandscape && activeTab == CatalogTab.SERIES && activeSerie != null) {
                                    val filteredSeries = seriesList.filter { searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true) }
                                    val catTitle = seriesCategories.firstOrNull { it.categoryId == activeSerie.categoryId }?.categoryName ?: "Diziler"
                                    val backdropUrl = selectedSeriesMeta?.backdropPath?.firstOrNull()?.takeIf { it.isNotBlank() } ?: selectedSeriesMeta?.cover?.takeIf { it.isNotBlank() } ?: activeSerie.cover
                                    val seriesLangTags = extractTitleLanguageTags(selectedSeriesMeta?.name ?: activeSerie.name)
                                    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF232624))) {
                                        if (!backdropUrl.isNullOrBlank()) { AsyncImage(model = backdropUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()); Box(modifier = Modifier.fillMaxSize().background(Color(0xBF202422))) }
                                        Row(modifier = Modifier.fillMaxSize()) {
                                            Column(modifier = Modifier.weight(0.46f).fillMaxHeight().background(Color(0xD91A1D1B))) {
                                                Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    AdaptiveFocusableBox(isTv, Modifier.size(44.dp), if (isTv) landscapeLeftFocus else null, onClick = { expandedSeasonKey = null; selectedSeries = null; selectedSeriesMeta = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
                                                    Text(catTitle, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
                                                }
                                                LazyColumn(state = landscapeLeftListState, modifier = Modifier.fillMaxSize()) {
                                                    items(filteredSeries, key = { it.seriesId }) { s ->
                                                        AdaptiveListRow(isTv, s.seriesId == activeSerie.seriesId, onClick = { openSeries(s) }) {
                                                            LogoBox(s.cover, s.name, 48.dp); Spacer(Modifier.width(10.dp))
                                                            Text(s.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                        }
                                                    }
                                                }
                                            }
                                            Column(modifier = Modifier.weight(0.54f).fillMaxHeight().background(Color(0xB8252B27))) {
                                                Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    AdaptiveFocusableBox(isTv, Modifier.size(44.dp), onClick = { expandedSeasonKey = null; selectedSeries = null; selectedSeriesMeta = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
                                                    Text("Bölümler", color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 6.dp))
                                                }
                                                if (seriesLangTags.isNotEmpty()) Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { LanguageBadgesRow(seriesLangTags, emptyList()) }
                                                if (loadingEpisodes) Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White) }
                                                else LazyColumn(modifier = Modifier.fillMaxSize()) {
                                                    items(
                                                        count = flatSeriesEpisodes.size,
                                                        key = { idx -> flatSeriesEpisodes[idx].second.id },
                                                        contentType = { "landscape_episode_row" }
                                                    ) { idx ->
                                                        val (seasonKey, ep) = flatSeriesEpisodes[idx]
                                                        val epTitle = ep.title.ifBlank { "${activeSerie.name} | S${seasonKey.padStart(2, '0')}E${ep.episodeNum.toString().padStart(2, '0')}" }
                                                        val epThumb = ep.movieImage?.takeIf { it.isNotBlank() } ?: ep.info?.movieImage?.takeIf { it.isNotBlank() } ?: ep.info?.image?.takeIf { it.isNotBlank() } ?: selectedSeriesMeta?.cover?.takeIf { it.isNotBlank() } ?: activeSerie.cover
                                                        AdaptiveListRow(isTv, ep.id == playingEpisodeId, onClick = { playEpisode(activeSerie.name, seasonKey, ep, idx) }) {
                                                            LogoBox(epThumb, activeSerie.name, 56.dp); Spacer(Modifier.width(12.dp))
                                                            Text(epTitle, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    return@Box
                                }

                                if (isLandscape && activeTab == CatalogTab.VOD && activeVod != null) {
                                    val filteredVod = vodStreams.filter { searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true) }
                                    val catTitle = vodCategories.firstOrNull { it.categoryId == activeVod.categoryId }?.categoryName ?: "Seç-İzle"
                                    val favKey = "vod_${activeVod.streamId}"; val meta = selectedVodMeta
                                    val backdropUrl = meta?.backdrop ?: meta?.cover ?: activeVod.streamIcon
                                    val ratingText = meta?.rating ?: activeVod.rating
                                    val plotText = meta?.plot ?: readPropString(activeVod, "plot", "description", "overview") ?: ""
                                    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF232624))) {
                                        if (!backdropUrl.isNullOrBlank()) { AsyncImage(model = backdropUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()); Box(modifier = Modifier.fillMaxSize().background(Color(0xBF202422))) }
                                        Row(modifier = Modifier.fillMaxSize()) {
                                            Column(modifier = Modifier.weight(0.42f).fillMaxHeight().background(Color(0xD91A1D1B))) {
                                                Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    AdaptiveFocusableBox(isTv, Modifier.size(44.dp), if (isTv) landscapeLeftFocus else null, onClick = { selectedVod = null; selectedVodMeta = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
                                                    Text(catTitle, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
                                                }
                                                LazyColumn(state = landscapeLeftListState, modifier = Modifier.fillMaxSize()) {
                                                    items(
                                                        count = filteredVod.size,
                                                        key = { idx -> filteredVod[idx].streamId },
                                                        contentType = { "landscape_vod_row" }
                                                    ) { idx ->
                                                        val v = filteredVod[idx]
                                                        AdaptiveListRow(isTv, v.streamId == activeVod.streamId, onClick = { openVod(v) }) {
                                                            LogoBox(v.streamIcon, v.name, 48.dp); Spacer(Modifier.width(10.dp))
                                                            Text(v.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                        }
                                                    }
                                                }
                                            }
                                            LazyColumn(modifier = Modifier.weight(0.58f).fillMaxHeight().background(Color(0xB8252B27)), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                item {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Surface(shape = RoundedCornerShape(4.dp), modifier = Modifier.width(100.dp).height(145.dp)) { LogoBox(meta?.cover ?: activeVod.streamIcon, activeVod.name, 145.dp, true) }
                                                        Spacer(Modifier.width(14.dp))
                                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            Text(meta?.name ?: activeVod.name, color = Color.White, style = MaterialTheme.typography.titleLarge)
                                                            if (!ratingText.isNullOrBlank()) Text("★ $ratingText", color = Color.White)
                                                            LanguageBadgesRow(meta?.audioLanguages ?: extractTitleLanguageTags(activeVod.name), meta?.subtitleLanguages.orEmpty())
                                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                                                AdaptiveFocusableBox(isTv, Modifier.height(44.dp).padding(horizontal = 14.dp), onClick = { playVod(activeVod) }) {
                                                                    Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.PlayArrow, null, tint = Color.White); Spacer(Modifier.width(6.dp)); Text("İZLEMEYE BAŞLA", color = Color.White, fontWeight = FontWeight.Bold) }
                                                                }
                                                                AdaptiveFocusableBox(isTv, Modifier.size(44.dp), onClick = { favorites = storage.toggleFavorite(favKey) }) {
                                                                    if (favorites.contains(favKey)) Icon(Icons.Default.Star, null, tint = AccentGold) else Text("☆", color = Color.White, style = MaterialTheme.typography.titleLarge)
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                if (loadingVodMeta) item { CircularProgressIndicator(color = Color.White) }
                                                if (plotText.isNotBlank()) item { Text(plotText, color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodyMedium) }
                                                if (meta != null && meta.castMembers.isNotEmpty()) item { CastStrip(meta.castMembers) }
                                            }
                                        }
                                    }
                                    return@Box
                                }

                                if (activeTab == CatalogTab.VOD && activeVod != null) {
                                    val meta = selectedVodMeta; val favKey = "vod_${activeVod.streamId}"
                                    val ratingVal = (meta?.rating ?: activeVod.rating)?.replace(",", ".")?.toFloatOrNull() ?: 0f
                                    val ratingStars = (if (ratingVal > 5f) ratingVal / 2f else ratingVal).coerceIn(0f, 5f).toInt()
                                    val plotText = meta?.plot ?: readPropString(activeVod, "plot", "description", "overview") ?: ""
                                    val backdropUrl = meta?.backdrop ?: meta?.cover ?: activeVod.streamIcon
                                    LazyColumn(modifier = Modifier.fillMaxSize().background(Color(0xFF2B2B2B)), contentPadding = PaddingValues(bottom = 24.dp)) {
                                        item {
                                            Box(modifier = Modifier.fillMaxWidth().height(230.dp).background(Color(0xFF232323))) {
                                                if (!backdropUrl.isNullOrBlank()) { AsyncImage(model = backdropUrl, contentDescription = activeVod.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()); Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x66000000), Color(0xCC2B2B2B), Color(0xFF2B2B2B))))) }
                                                Row(modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    AdaptiveFocusableBox(isTv, Modifier.size(44.dp), onClick = { selectedVod = null; selectedVodMeta = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
                                                    Spacer(Modifier.weight(1f))
                                                    AdaptiveFocusableBox(isTv, Modifier.size(44.dp), onClick = { favorites = storage.toggleFavorite(favKey) }) {
                                                        if (favorites.contains(favKey)) Icon(Icons.Default.Star, null, tint = AccentGold) else Text("☆", color = Color.White, style = MaterialTheme.typography.titleLarge)
                                                    }
                                                }
                                                Column(modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp, vertical = 10.dp)) {
                                                    Text(meta?.name ?: activeVod.name, color = Color.White, style = MaterialTheme.typography.headlineSmall)
                                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { repeat(5) { idx -> Text(if (idx < ratingStars) "★" else "☆", color = Color.White) } }
                                                }
                                            }
                                        }
                                        item {
                                            Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                LanguageBadgesRow(meta?.audioLanguages ?: extractTitleLanguageTags(activeVod.name), meta?.subtitleLanguages.orEmpty())
                                                if (plotText.isNotBlank()) Text(plotText, color = Color(0xFFD1D5DB), maxLines = if (vodPlotExpanded) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { vodPlotExpanded = !vodPlotExpanded })
                                                if (meta != null && meta.castMembers.isNotEmpty()) CastStrip(meta.castMembers)
                                                AdaptiveFocusableBox(isTv, Modifier.fillMaxWidth().height(50.dp), onClick = { playVod(activeVod) }) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.PlayArrow, null, tint = Color.White); Spacer(Modifier.width(6.dp)); Text("İZLEMEYE BAŞLA", color = Color.White, fontWeight = FontWeight.Bold) }
                                                }
                                            }
                                        }
                                    }
                                    return@Box
                                }

                                if (activeTab == CatalogTab.SERIES && activeSerie != null) {
                                    val meta = selectedSeriesMeta; val favKey = "series_${activeSerie.seriesId}"
                                    val plotText = meta?.plot ?: activeSerie.plot ?: ""
                                    val backdropUrl = meta?.backdropPath?.firstOrNull()?.takeIf { it.isNotBlank() } ?: meta?.cover?.takeIf { it.isNotBlank() } ?: activeSerie.cover
                                    val seriesLangTags = extractTitleLanguageTags(meta?.name ?: activeSerie.name)
                                    LazyColumn(modifier = Modifier.fillMaxSize().background(Color(0xFF2B2B2B)), contentPadding = PaddingValues(bottom = 24.dp)) {
                                        item {
                                            Box(modifier = Modifier.fillMaxWidth().height(210.dp).background(Color(0xFF232323))) {
                                                if (!backdropUrl.isNullOrBlank()) { AsyncImage(model = backdropUrl, contentDescription = activeSerie.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()); Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x66000000), Color(0xCC2B2B2B), Color(0xFF2B2B2B))))) }
                                                Row(modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    AdaptiveFocusableBox(isTv, Modifier.size(44.dp), onClick = { expandedSeasonKey = null; selectedSeries = null; selectedSeriesMeta = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
                                                    Spacer(Modifier.weight(1f))
                                                    AdaptiveFocusableBox(isTv, Modifier.size(44.dp), onClick = { favorites = storage.toggleFavorite(favKey) }) {
                                                        if (favorites.contains(favKey)) Icon(Icons.Default.Star, null, tint = AccentGold) else Text("☆", color = Color.White, style = MaterialTheme.typography.titleLarge)
                                                    }
                                                }
                                                Text(meta?.name ?: activeSerie.name, color = Color.White, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.align(Alignment.BottomStart).padding(16.dp))
                                            }
                                        }
                                        item {
                                            Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                LanguageBadgesRow(seriesLangTags, emptyList())
                                                if (plotText.isNotBlank()) Text(plotText, color = Color(0xFFD1D5DB), maxLines = if (plotExpanded) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { plotExpanded = !plotExpanded })
                                                AdaptiveFocusableBox(isTv, Modifier.fillMaxWidth().height(50.dp), onClick = {
                                                    val firstSeason = seriesSeasons.value.firstOrNull(); val firstEp = firstSeason?.second?.firstOrNull()
                                                    if (firstSeason != null && firstEp != null) playEpisode(activeSerie.name, firstSeason.first, firstEp, 0)
                                                }) { Text("İZLEMEYE BAŞLA", color = Color.White, fontWeight = FontWeight.Bold) }
                                            }
                                        }
                                        if (loadingEpisodes) item { Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color(0xFF60A5FA)) } }
                                        val seasonsToShow = if (expandedSeasonKey != null) seriesSeasons.value.filter { it.first == expandedSeasonKey } else seriesSeasons.value
                                        items(seasonsToShow, key = { it.first }) { (seasonKey, episodes) ->
                                            Column(modifier = Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Text("Season $seasonKey", color = Color.White, style = MaterialTheme.typography.titleMedium)
                                                    AdaptiveFocusableBox(isTv, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), onClick = { expandedSeasonKey = if (expandedSeasonKey == seasonKey) null else seasonKey }) {
                                                        Text(if (expandedSeasonKey == seasonKey) "Geri" else "Tümü", color = AccentGold)
                                                    }
                                                }
                                                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                    items(episodes, key = { it.id }) { ep ->
                                                        val epLabel = ep.title.ifBlank { "${activeSerie.name} · S${seasonKey}E${ep.episodeNum}" }
                                                        val epThumb = ep.movieImage?.takeIf { it.isNotBlank() } ?: ep.info?.movieImage?.takeIf { it.isNotBlank() } ?: ep.info?.image?.takeIf { it.isNotBlank() } ?: meta?.cover?.takeIf { it.isNotBlank() } ?: activeSerie.cover
                                                        AdaptiveFocusableBox(isTv, Modifier.width(156.dp), onClick = { playEpisode(activeSerie.name, seasonKey, ep) }) {
                                                            Column(modifier = Modifier.fillMaxWidth().padding(4.dp)) {
                                                                Surface(shape = RoundedCornerShape(4.dp), modifier = Modifier.fillMaxWidth().height(104.dp)) { LogoBox(epThumb, activeSerie.name, 104.dp, true) }
                                                                Text(epLabel, color = Color(0xFFE5E7EB), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                                                            }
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
                                            AdaptiveFocusableBox(isTv, Modifier.weight(1f), onClick = { activeTab = tab; expandedCategoryId = null; selectedSeries = null; selectedSeriesMeta = null; selectedVod = null; selectedVodMeta = null }) {
                                                Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Text(tab.label, color = if (selected) Color.White else Color(0xFFBFD4EE), fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                                                    Spacer(Modifier.height(10.dp))
                                                    Box(modifier = Modifier.fillMaxWidth().height(3.dp).background(if (selected) Color(0xFF60A5FA) else Color.Transparent))
                                                }
                                            }
                                        }
                                    }
                                    if (isLoading) { Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color(0xFF60A5FA)) }; return@Box }
                                    if (statusText.isNotBlank()) Text(statusText, color = Color.White, modifier = Modifier.padding(12.dp))
                                    when (activeTab) {
                                        CatalogTab.LIVE -> {
                                            val filtered = liveStreams.filter { searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true) }
                                            val sections = liveCategories.map { CategorySection(it.categoryId, it.categoryName) }
                                            val expanded = expandedCategoryId
                                            if (expanded != null) {
                                                ExpandedGridHeader(isTv, sections.firstOrNull { it.id == expanded }?.title ?: "Kategori") { expandedCategoryId = null }
                                                LazyVerticalGrid(state = getGridState(CatalogTab.LIVE, expanded), columns = GridCells.Adaptive(minSize = 120.dp), contentPadding = PaddingValues(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                    items(filtered.filter { it.categoryId == expanded }, key = { it.streamId }) { ch -> LiveShelfCard(isTv, ch.name, epgByStreamId[ch.streamId], ch.streamIcon) { playLive(ch) } }
                                                }
                                            } else {
                                                LazyColumn(state = liveShelfState, contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                                    items(sections, key = { it.id }) { sec ->
                                                        val rowItems = filtered.filter { it.categoryId == sec.id }
                                                        if (rowItems.isNotEmpty()) {
                                                            ShelfHeader(isTv, sec.title) { expandedCategoryId = sec.id }
                                                            LazyRow(contentPadding = PaddingValues(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                                items(rowItems.take(12), key = { it.streamId }) { ch -> LiveShelfCard(isTv, ch.name, epgByStreamId[ch.streamId], ch.streamIcon) { playLive(ch) } }
                                                                item { ShowAllCard(isTv) { expandedCategoryId = sec.id } }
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
                                                ExpandedGridHeader(isTv, sections.firstOrNull { it.id == expanded }?.title ?: "Diziler") { expandedCategoryId = null }
                                                LazyVerticalGrid(state = getGridState(CatalogTab.SERIES, expanded), columns = GridCells.Adaptive(minSize = 115.dp), contentPadding = PaddingValues(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                    items(filtered.filter { it.categoryId == expanded }, key = { it.seriesId }) { s -> PosterShelfCard(isTv, s.name, s.cover) { openSeries(s) } }
                                                }
                                            } else {
                                                LazyColumn(state = seriesShelfState, contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                                    items(sections, key = { it.id }) { sec ->
                                                        val rowItems = filtered.filter { it.categoryId == sec.id }
                                                        if (rowItems.isNotEmpty()) {
                                                            ShelfHeader(isTv, sec.title) { expandedCategoryId = sec.id }
                                                            LazyRow(contentPadding = PaddingValues(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                                items(rowItems.take(12), key = { it.seriesId }) { s -> PosterShelfCard(isTv, s.name, s.cover) { openSeries(s) } }
                                                                item { ShowAllCard(isTv) { expandedCategoryId = sec.id } }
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
                                                ExpandedGridHeader(isTv, sections.firstOrNull { it.id == expanded }?.title ?: "Seç-İzle") { expandedCategoryId = null }
                                                LazyVerticalGrid(state = getGridState(CatalogTab.VOD, expanded), columns = GridCells.Adaptive(minSize = 115.dp), contentPadding = PaddingValues(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                    items(filtered.filter { it.categoryId == expanded }, key = { it.streamId }) { v -> PosterShelfCard(isTv, v.name, v.streamIcon) { openVod(v) } }
                                                }
                                            } else {
                                                LazyColumn(state = vodShelfState, contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                                    items(sections, key = { it.id }) { sec ->
                                                        val rowItems = filtered.filter { it.categoryId == sec.id }
                                                        if (rowItems.isNotEmpty()) {
                                                            ShelfHeader(isTv, sec.title) { expandedCategoryId = sec.id }
                                                            LazyRow(contentPadding = PaddingValues(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                                items(rowItems.take(12), key = { it.streamId }) { v -> PosterShelfCard(isTv, v.name, v.streamIcon) { openVod(v) } }
                                                                item { ShowAllCard(isTv) { expandedCategoryId = sec.id } }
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
                                Column(modifier = Modifier.fillMaxHeight().width(270.dp).background(Color(0xFF222222)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(activeProfile?.title ?: "TV Xtream", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                    HorizontalDivider(color = Color(0xFF444444))
                                    AdaptiveFocusableBox(isTv, Modifier.fillMaxWidth().height(42.dp), onClick = { showDrawer = false; route = ScreenRoute.CATALOG }) { Text("Katalog", color = Color.White) }
                                    AdaptiveFocusableBox(isTv, Modifier.fillMaxWidth().height(42.dp), onClick = { showDrawer = false; route = ScreenRoute.PLAYLISTS }) { Text("Çalma Listeleri", color = Color.White) }
                                    AdaptiveFocusableBox(isTv, Modifier.fillMaxWidth().height(42.dp), onClick = { showDrawer = false; showQrDialog = true }) { Text("QR ile Liste Yükle", color = AccentGold) }
                                    AdaptiveFocusableBox(isTv, Modifier.fillMaxWidth().height(42.dp), onClick = { showDrawer = false; route = ScreenRoute.ADD_XTREAM }) { Text("Xtream kodu giriş", color = Color.White) }
                                    Text("Son İzlenenler", color = AccentGold, style = MaterialTheme.typography.labelLarge)
                                    LazyColumn(modifier = Modifier.weight(1f)) {
                                        items(history.take(10), key = { it.id }) { h ->
                                            AdaptiveListRow(isTv, false, onClick = { showDrawer = false; playerErrorText = null; nowPlayingTitle = h.title; nowPlayingSubtitle = h.subtitle; fallbackUrl = h.fallbackUrl; currentUrl = h.url; showControlsOverlay = false; showZapBanner = true; zapBannerTrigger += 1; playerVisible = true }) {
                                                Text(h.title, color = Color(0xFFE5E7EB), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                                Box(modifier = Modifier.weight(1f).fillMaxHeight().clickable { showDrawer = false })
                            }
                        }
                    }
                }
            }

            if (playerVisible) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .then(if (isTv) Modifier.focusGroup() else Modifier)
                        .then(
                            if (isTv) {
                                Modifier.onPreviewKeyEvent { ev ->
                                    if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                        lastInteractionMs = System.currentTimeMillis()
                                        when (ev.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_ASSIST, KeyEvent.KEYCODE_VOICE_ASSIST -> { hideImeNow(); true }
                                            KeyEvent.KEYCODE_LAST_CHANNEL -> { switchToLastLiveChannel(); true }
                                            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> { stepPlayerMedia(1); true }
                                            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { stepPlayerMedia(-1); true }
                                            KeyEvent.KEYCODE_DPAD_UP -> {
                                                if (!showControlsOverlay && !showDrawerInPlayer && !showTrackDialog) {
                                                    stepPlayerMedia(1)
                                                    true
                                                } else false
                                            }
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                if (!showControlsOverlay && !showDrawerInPlayer && !showTrackDialog) {
                                                    stepPlayerMedia(-1)
                                                    true
                                                } else false
                                            }
                                            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                                                if (!showTrackDialog && !showDrawerInPlayer) {
                                                    lastInteractionMs = System.currentTimeMillis()
                                                    showControlsOverlay = false
                                                    showZapBanner = false
                                                    showDrawerInPlayer = true
                                                    true
                                                } else false
                                            }
                                            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                                if (!showControlsOverlay && !showDrawerInPlayer && !showTrackDialog) {
                                                    lastInteractionMs = System.currentTimeMillis()
                                                    showControlsOverlay = true
                                                    showZapBanner = false
                                                    true
                                                } else false
                                            }
                                            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_GUIDE -> {
                                                if (ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_INFO) {
                                                    showControlsOverlay = false
                                                    showZapBanner = !showZapBanner
                                                    if (showZapBanner) zapBannerTrigger += 1
                                                } else {
                                                    showControlsOverlay = false
                                                    showZapBanner = false
                                                    showDrawerInPlayer = !showDrawerInPlayer
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_VOLUME_UP -> { adjustVolume(1); true }
                                            KeyEvent.KEYCODE_VOLUME_DOWN -> { adjustVolume(-1); true }
                                            else -> {
                                                val digit = digitFromKeyCode(ev.nativeKeyEvent.keyCode)
                                                if (digit != null && playerMode == PlayerMediaMode.LIVE && !showDrawerInPlayer && !showTrackDialog) {
                                                    channelDigitBuffer = (channelDigitBuffer + digit).takeLast(4); channelDigitTrigger += 1; true
                                                } else false
                                            }
                                        }
                                    } else false
                                }
                            } else Modifier
                        )
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer; useController = false; keepScreenOn = true
                                isFocusable = isTv; isFocusableInTouchMode = isTv
                                descendantFocusability = if (isTv) ViewGroup.FOCUS_BLOCK_DESCENDANTS else ViewGroup.FOCUS_AFTER_DESCENDANTS
                                resizeMode = if (fillScreenZoom) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            }
                        },
                        update = { view ->
                            view.keepScreenOn = true
                            view.resizeMode = if (fillScreenZoom) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                    )

                    if (!isTv && !showDrawerInPlayer && !showTrackDialog) {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val halfWidthPx = constraints.maxWidth * 0.5f
                            var dragDeltaX by remember { mutableStateOf(0f) }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(mobileLocked, playerMode, durationMs) {
                                        detectTapGestures(
                                            onTap = {
                                                lastInteractionMs = System.currentTimeMillis()
                                                if (mobileLocked) gestureFeedback = "Ekran kilitli"
                                                else {
                                                    showControlsOverlay = !showControlsOverlay
                                                    if (showControlsOverlay) showZapBanner = false
                                                }
                                            },
                                            onDoubleTap = { offset ->
                                                if (mobileLocked) return@detectTapGestures
                                                lastInteractionMs = System.currentTimeMillis()
                                                if (offset.x < size.width * 0.35f) seekRelativeMs(-10_000L)
                                                else if (offset.x > size.width * 0.65f) seekRelativeMs(10_000L)
                                                else { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() }
                                            }
                                        )
                                    }
                                    .pointerInput(mobileLocked, playerMode, durationMs) {
                                        detectHorizontalDragGestures(
                                            onDragStart = { dragDeltaX = 0f },
                                            onHorizontalDrag = { _, dragAmount -> dragDeltaX += dragAmount },
                                            onDragEnd = {
                                                if (!mobileLocked && abs(dragDeltaX) > 70f) {
                                                    seekRelativeMs(if (dragDeltaX > 0) 10_000L else -10_000L)
                                                }
                                            }
                                        )
                                    }
                            )
                            if (!mobileLocked) {
                                var leftAcc by remember { mutableStateOf(0f) }
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .width(with(LocalDensity.current) { halfWidthPx.toDp() })
                                        .align(Alignment.CenterStart)
                                        .pointerInput(Unit) {
                                            detectVerticalDragGestures { _, dragAmount ->
                                                leftAcc -= dragAmount / 420f
                                                if (abs(leftAcc) >= 0.04f) {
                                                    val next = ((phoneBrightness ?: 0.65f) + leftAcc).coerceIn(0.08f, 1.0f)
                                                    phoneBrightness = next
                                                    applyPlayerWindowFlags(activity, true, next)
                                                    gestureFeedback = "Parlaklık: %${(next * 100).toInt()}"
                                                    leftAcc = 0f
                                                }
                                            }
                                        }
                                )
                                var rightAcc by remember { mutableStateOf(0f) }
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .width(with(LocalDensity.current) { halfWidthPx.toDp() })
                                        .align(Alignment.CenterEnd)
                                        .pointerInput(Unit) {
                                            detectVerticalDragGestures { _, dragAmount ->
                                                rightAcc -= dragAmount
                                                if (abs(rightAcc) >= 48f) {
                                                    adjustVolume(if (rightAcc > 0) 1 else -1)
                                                    rightAcc = 0f
                                                }
                                            }
                                        }
                                )
                            }
                        }
                    }

                    if (isTv && !showControlsOverlay && !showDrawerInPlayer && !showTrackDialog) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .focusRequester(playerOverlayFocus)
                                .focusable()
                        )
                    }

                    val currentLiveChannel = if (playerMode == PlayerMediaMode.LIVE) liveStreams.getOrNull(currentLiveIndex) else null
                    val currentVodItem = if (playerMode == PlayerMediaMode.VOD) vodStreams.getOrNull(currentVodIndex) else null
                    val currentEpThumb = if (playerMode == PlayerMediaMode.SERIES) {
                        flatSeriesEpisodes.getOrNull(currentEpisodeFlatIndex)?.second?.movieImage?.takeIf { it.isNotBlank() }
                            ?: selectedSeriesMeta?.cover?.takeIf { it.isNotBlank() }
                            ?: selectedSeries?.cover
                    } else null
                    val activeLogoUrl = when (playerMode) {
                        PlayerMediaMode.LIVE -> currentLiveChannel?.streamIcon
                        PlayerMediaMode.VOD -> selectedVodMeta?.cover ?: currentVodItem?.streamIcon
                        PlayerMediaMode.SERIES -> currentEpThumb
                    }
                    val activeChannelNo = when (playerMode) {
                        PlayerMediaMode.LIVE -> if (currentLiveIndex >= 0) currentLiveIndex + 1 else null
                        PlayerMediaMode.VOD -> if (currentVodIndex >= 0) currentVodIndex + 1 else null
                        PlayerMediaMode.SERIES -> if (currentEpisodeFlatIndex >= 0) currentEpisodeFlatIndex + 1 else null
                    }
                    val selectedAudioLabel = audioTrackOptions.firstOrNull { it.isSelected }?.label
                    val hasActiveSubtitle = subtitleTrackOptions.any { it.isSelected }
                    val liveSubtitleText = if (playerMode == PlayerMediaMode.LIVE && currentLiveChannel != null) {
                        formatEpgSubtitle(epgSlotsByStreamId[currentLiveChannel.streamId], nowPlayingSubtitle)
                    } else {
                        nowPlayingSubtitle
                    }

                    if (showZapBanner && !showControlsOverlay && !showDrawerInPlayer && !showTrackDialog) {
                        SatelliteZapBanner(
                            channelNumber = activeChannelNo,
                            title = nowPlayingTitle,
                            subtitle = liveSubtitleText,
                            logoUrl = activeLogoUrl,
                            audioSummary = selectedAudioLabel,
                            hasSubtitle = hasActiveSubtitle,
                            isLive = playerMode == PlayerMediaMode.LIVE && durationMs <= 0L,
                            bufferedDelayLabel = if (playerMode == PlayerMediaMode.LIVE) "-10s TAMPON" else null,
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }

                    if (!isTv && mobileLocked) {
                        AdaptiveFocusableBox(
                            isTv = false,
                            modifier = Modifier.align(Alignment.TopEnd).padding(16.dp).size(48.dp).background(Color(0xAA000000), CircleShape),
                            onClick = { mobileLocked = false; showControlsOverlay = true; gestureFeedback = "Kilit açıldı" }
                        ) { Icon(Icons.Default.Lock, null, tint = AccentGold) }
                    }

                    if (showControlsOverlay && !showDrawerInPlayer && !(!isTv && mobileLocked)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Brush.verticalGradient(listOf(Color(0xD9000000), Color.Transparent)))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AdaptiveFocusableBox(isTv, Modifier.size(44.dp), onClick = { closePlayer() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                            }
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                                Text(nowPlayingTitle, color = Color.White, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (liveSubtitleText.isNotBlank()) {
                                    Text(liveSubtitleText, color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                }
                            }
                            AdaptiveFocusableBox(
                                isTv = isTv,
                                modifier = Modifier.padding(horizontal = 4.dp).height(38.dp).padding(horizontal = 12.dp),
                                focusRequester = if (isTv) dilButtonFocus else null,
                                onClick = {
                                    lastInteractionMs = System.currentTimeMillis()
                                    showTrackDialog = true
                                }
                            ) {
                                Text("DİL", color = AccentGold, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    gestureFeedback?.let { msg ->
                        Surface(color = Color(0xCC111111), shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, AccentGold), modifier = Modifier.align(Alignment.TopCenter).padding(top = 68.dp)) {
                            Text(msg, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                        }
                    }

                    if (isTv && channelDigitBuffer.isNotEmpty()) {
                        Surface(color = Color(0xE6181A1C), shape = RoundedCornerShape(8.dp), border = BorderStroke(2.dp, AccentGold), modifier = Modifier.align(Alignment.TopEnd).padding(top = 68.dp, end = 20.dp)) {
                            Text("Kanal $channelDigitBuffer", color = AccentGold, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                        }
                    }

                    reconnectingBanner?.let { banner ->
                        Surface(color = Color(0xCC111111), shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, AccentGold), modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 68.dp, end = 16.dp)) {
                            Text(banner, color = Color.White, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                        }
                    }

                    if (showTrackDialog) {
                        AlertDialog(
                            onDismissRequest = { showTrackDialog = false },
                            containerColor = Color(0xFF22252A),
                            title = { Text("Ses ve Altyazı Dilleri", color = Color.White) },
                            text = {
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    item { Text("Ses Paketleri", color = AccentGold, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge) }
                                    if (audioTrackOptions.isEmpty()) item { Text("Akışta ek ses paketi bulunamadı (varsayılan ses aktif).", color = Color(0xFFCBD5E1), style = MaterialTheme.typography.bodySmall) }
                                    else items(audioTrackOptions) { opt ->
                                        AdaptiveListRow(isTv, opt.isSelected, onClick = { selectTrack(C.TRACK_TYPE_AUDIO, opt); showTrackDialog = false }) {
                                            Text(opt.label, color = Color.White, modifier = Modifier.weight(1f)); if (opt.isSelected) Icon(Icons.Default.Check, null, tint = AccentGold)
                                        }
                                    }
                                    item { Spacer(Modifier.height(6.dp)); Text("Altyazı Paketleri", color = AccentGold, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge) }
                                    item {
                                        val noneSelected = subtitleTrackOptions.none { it.isSelected }
                                        AdaptiveListRow(isTv, noneSelected, onClick = { selectTrack(C.TRACK_TYPE_TEXT, null); showTrackDialog = false }) {
                                            Text("Kapalı", color = Color.White, modifier = Modifier.weight(1f)); if (noneSelected) Icon(Icons.Default.Check, null, tint = AccentGold)
                                        }
                                    }
                                    items(subtitleTrackOptions) { opt ->
                                        AdaptiveListRow(isTv, opt.isSelected, onClick = { selectTrack(C.TRACK_TYPE_TEXT, opt); showTrackDialog = false }) {
                                            Text(opt.label, color = Color.White, modifier = Modifier.weight(1f)); if (opt.isSelected) Icon(Icons.Default.Check, null, tint = AccentGold)
                                        }
                                    }
                                }
                            },
                            confirmButton = { TextButton(onClick = { showTrackDialog = false }) { Text("Kapat", color = Color.White) } }
                        )
                    }

                    playerErrorText?.let { err ->
                        Surface(color = Color(0xE6181A1C), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, Color(0xFF888888)), modifier = Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = 420.dp)) {
                            Column(modifier = Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(err, color = Color.White, textAlign = TextAlign.Center)
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    AdaptiveFocusableBox(isTv, Modifier.height(42.dp).padding(horizontal = 14.dp), onClick = { closePlayer() }) { Text("Kapat", color = Color.White) }
                                    AdaptiveFocusableBox(isTv, Modifier.height(42.dp).padding(horizontal = 14.dp), onClick = {
                                        val url = currentUrl ?: return@AdaptiveFocusableBox
                                        playerErrorText = null; reconnectAttempts = 0
                                        val retryItem = if (playerMode == PlayerMediaMode.LIVE) {
                                            MediaItem.Builder()
                                                .setUri(url)
                                                .setLiveConfiguration(
                                                    MediaItem.LiveConfiguration.Builder()
                                                        .setTargetOffsetMs(10_000L)
                                                        .setMinOffsetMs(6_000L)
                                                        .setMaxOffsetMs(20_000L)
                                                        .build()
                                                )
                                                .build()
                                        } else {
                                            MediaItem.fromUri(url)
                                        }
                                        runCatching { exoPlayer.setMediaItem(retryItem); exoPlayer.prepare(); exoPlayer.play() }
                                    }) { Text("Tekrar Dene", color = AccentGold, fontWeight = FontWeight.Bold) }
                                }
                            }
                        }
                    }

                    volumePercent?.let { vol ->
                        Surface(color = Color(0xCC111111), shape = RoundedCornerShape(10.dp), modifier = Modifier.align(Alignment.Center).width(120.dp)) {
                            Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Ses", color = Color.White, style = MaterialTheme.typography.titleMedium)
                                Text("%$vol", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
                                LinearProgressIndicator(progress = { vol / 100f }, modifier = Modifier.fillMaxWidth().height(8.dp), color = Color.White)
                            }
                        }
                    }

                    if (showDrawerInPlayer) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (isTv) Modifier.focusGroup() else Modifier)
                                .onPreviewKeyEvent { ev ->
                                    if (isTv && ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                        when (ev.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                            else -> false
                                        }
                                    } else false
                                }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .width(if (isTv) 360.dp else 300.dp)
                                    .background(Color(0xE61A1D1B))
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AdaptiveFocusableBox(
                                        isTv = isTv,
                                        modifier = Modifier.size(44.dp),
                                        focusRequester = if (isTv) drawerBackFocus else null,
                                        onClick = { showDrawerInPlayer = false }
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                                    }
                                    val drawerTitle = when (playerMode) {
                                        PlayerMediaMode.LIVE -> "Canlı Kanallar"
                                        PlayerMediaMode.SERIES -> "Bölümler"
                                        PlayerMediaMode.VOD -> "Filmler"
                                    }
                                    Text(
                                        text = drawerTitle,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.padding(start = 8.dp)
                                    )
                                }

                                when (playerMode) {
                                    PlayerMediaMode.LIVE -> LazyColumn(
                                        state = drawerLiveListState,
                                        contentPadding = PaddingValues(vertical = 4.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        items(
                                            count = liveStreams.size,
                                            key = { idx -> liveStreams[idx].streamId },
                                            contentType = { "drawer_live_row" }
                                        ) { idx ->
                                            val ch = liveStreams[idx]
                                            val epg = epgByStreamId[ch.streamId]
                                            AdaptiveListRow(
                                                isTv = isTv,
                                                selected = idx == currentLiveIndex,
                                                onClick = {
                                                    showDrawerInPlayer = false
                                                    playLive(ch, idx)
                                                }
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(64.dp)
                                                        .height(40.dp)
                                                        .clip(RoundedCornerShape(3.dp))
                                                        .background(Color(0xFF2B2B2B))
                                                ) {
                                                    LogoBox(ch.streamIcon, ch.name, 40.dp, true)
                                                }
                                                Spacer(Modifier.width(10.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(ch.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(
                                                        text = epg.orEmpty().ifBlank { " " },
                                                        color = Color(0xFFD1D5DB),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color(0xFFCBD5E1))
                                            }
                                        }
                                    }

                                    PlayerMediaMode.SERIES -> {
                                        val serieName = selectedSeries?.name ?: "Dizi"
                                        LazyColumn(state = drawerSeriesListState, modifier = Modifier.weight(1f)) {
                                            items(
                                                count = flatSeriesEpisodes.size,
                                                key = { idx -> flatSeriesEpisodes[idx].second.id },
                                                contentType = { "drawer_series_row" }
                                            ) { idx ->
                                                val (seasonKey, ep) = flatSeriesEpisodes[idx]
                                                val epTitle = ep.title.ifBlank {
                                                    "$serieName | S${seasonKey.padStart(2, '0')}E${ep.episodeNum.toString().padStart(2, '0')}"
                                                }
                                                val epThumb = ep.movieImage?.takeIf { it.isNotBlank() }
                                                    ?: ep.info?.movieImage?.takeIf { it.isNotBlank() }
                                                    ?: ep.info?.image?.takeIf { it.isNotBlank() }
                                                    ?: selectedSeriesMeta?.cover?.takeIf { it.isNotBlank() }
                                                    ?: selectedSeries?.cover
                                                AdaptiveListRow(
                                                    isTv = isTv,
                                                    selected = idx == currentEpisodeFlatIndex,
                                                    onClick = {
                                                        showDrawerInPlayer = false
                                                        playEpisode(serieName, seasonKey, ep, idx)
                                                    }
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .width(64.dp)
                                                            .height(44.dp)
                                                            .clip(RoundedCornerShape(3.dp))
                                                            .background(Color(0xFF2B2B2B))
                                                    ) {
                                                        LogoBox(epThumb, serieName, 44.dp, true)
                                                    }
                                                    Spacer(Modifier.width(10.dp))
                                                    Text(epTitle, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                }
                                            }
                                        }
                                    }

                                    PlayerMediaMode.VOD -> LazyColumn(state = drawerVodListState, modifier = Modifier.weight(1f)) {
                                        items(
                                            count = vodStreams.size,
                                            key = { idx -> vodStreams[idx].streamId },
                                            contentType = { "drawer_vod_row" }
                                        ) { idx ->
                                            val v = vodStreams[idx]
                                            AdaptiveListRow(
                                                isTv = isTv,
                                                selected = idx == currentVodIndex,
                                                onClick = {
                                                    showDrawerInPlayer = false
                                                    playVod(v, idx)
                                                }
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(44.dp)
                                                        .height(48.dp)
                                                        .clip(RoundedCornerShape(3.dp))
                                                        .background(Color(0xFF2B2B2B))
                                                ) {
                                                    LogoBox(v.streamIcon, v.name, 48.dp, true)
                                                }
                                                Spacer(Modifier.width(10.dp))
                                                Text(v.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                            Box(modifier = Modifier.weight(1f).fillMaxHeight().clickable { showDrawerInPlayer = false })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White)
        Switch(checked = checked, onCheckedChange = onCheckedChange, colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = ActiveBlue))
    }
}

@Composable
private fun ShelfHeader(isTv: Boolean, title: String, onAllClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        AdaptiveFocusableBox(isTv, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), onClick = onAllClick) { Text("Tümü", color = AccentGold, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun ExpandedGridHeader(isTv: Boolean, title: String, onBack: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        AdaptiveFocusableBox(isTv, Modifier.size(44.dp), onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun ShowAllCard(isTv: Boolean, onClick: () -> Unit) {
    AdaptiveFocusableBox(isTv, Modifier.width(105.dp).padding(top = 28.dp), onClick = onClick) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(6.dp)) {
            Box(modifier = Modifier.size(56.dp).clip(CircleShape).background(Color(0xFF555555)), contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color.White) }
            Text("Tümünü göster", color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun LiveShelfCard(isTv: Boolean, title: String, epg: String?, iconUrl: String?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val showTvFocus = isTv && focused
    Column(
        modifier = Modifier
            .width(122.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (showTvFocus) FocusFill else Color.Transparent)
            .then(if (isTv) Modifier.onFocusChanged { focused = it.isFocused }.focusable() else Modifier)
            .clickable(onClick = onClick)
            .padding(3.dp)
    ) {
        Surface(shape = RoundedCornerShape(4.dp), border = BorderStroke(if (showTvFocus) 3.dp else 1.dp, if (showTvFocus) AccentGold else Color(0xFF666666)), modifier = Modifier.fillMaxWidth().height(92.dp)) { LogoBox(iconUrl, title, 92.dp, true) }
        Text(title, color = if (showTvFocus) AccentGold else Color.White, fontWeight = if (showTvFocus) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        if (!epg.isNullOrBlank()) Text(epg, color = Color(0xFFBDBDBD), style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PosterShelfCard(isTv: Boolean, title: String, coverUrl: String?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val showTvFocus = isTv && focused
    Column(
        modifier = Modifier
            .width(114.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (showTvFocus) FocusFill else Color.Transparent)
            .then(if (isTv) Modifier.onFocusChanged { focused = it.isFocused }.focusable() else Modifier)
            .clickable(onClick = onClick)
            .padding(3.dp)
    ) {
        Surface(shape = RoundedCornerShape(4.dp), border = BorderStroke(if (showTvFocus) 3.dp else 0.dp, if (showTvFocus) AccentGold else Color.Transparent), modifier = Modifier.fillMaxWidth().aspectRatio(0.68f)) { LogoBox(coverUrl, title, 160.dp, true) }
        Text(title, color = if (showTvFocus) AccentGold else Color.White, fontWeight = if (showTvFocus) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun LogoBox(url: String?, title: String, size: Dp, fillWidth: Boolean = false) {
    val initial = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Box(modifier = (if (fillWidth) Modifier.fillMaxSize() else Modifier.size(size)).background(Color(0xFF525252)), contentAlignment = Alignment.Center) {
        Text(initial, color = AccentGold, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineMedium)
        if (!url.isNullOrBlank()) AsyncImage(model = url, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}
