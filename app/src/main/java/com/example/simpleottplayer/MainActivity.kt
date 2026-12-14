package com.example.simpleottplayer

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.simpleottplayer.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ChannelItem(
    val name: String,
    val streamUrl: String,
    val group: String,
    var isFavorite: Boolean = false,
    val posterUrl: String? = null
)

data class EpisodeOption(
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val streamUrl: String
)

private data class TrackChoice(
    val label: String,
    val trackType: Int,
    val group: TrackGroup?,
    val trackIndex: Int,
    val isDisableOption: Boolean = false
)

class MainActivity : AppCompatActivity() {

    private enum class SectionTab {
        LIVE, VOD, SERIES
    }

    private lateinit var binding: ActivityMainBinding
    private var categoryRowAdapter: CategoryRowAdapter? = null
    private var bottomStripAdapter: BottomChannelStripAdapter? = null
    private var exoPlayer: ExoPlayer? = null
    private var vlcManager: VlcPlayerManager? = null
    private var useVlc = false

    private var highBufferMode = false
    private var resizeModeIndex = 0
    private val resizeModes = listOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT to "Fit",
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Zoom",
        AspectRatioFrameLayout.RESIZE_MODE_FILL to "Fill"
    )

    private var originalPlayerHeight: Int = ViewGroup.LayoutParams.WRAP_CONTENT
    private var originalRootPadding: Int = 0
    private var isPlayerFullscreen = false
    private var isScreenLocked = false
    private var isOsdVisible = true
    private var isUserScrubbing = false
    private var isStripInteracting = false

    private var currentVideoWidth = 0
    private var currentVideoHeight = 0
    private var currentVideoFps = 0f
    private var currentVideoCodec = ""

    private val favorites = mutableSetOf<String>()
    private val watchedEpisodes = mutableSetOf<String>()
    private var currentChannel: ChannelItem? = null
    private var previousChannel: ChannelItem? = null
    private var currentVisibleIndex: Int = -1
    private var isPlayerOpen = false

    private val pairToken: String = UUID.randomUUID().toString().take(8)
    private var localPlaylistServer: LocalPlaylistServer? = null

    private var reconnectAttempts = 0
    private val maxExoReconnectAttempts = 1
    private val bufferingTimeoutMs = 6_000L
    private val osdAutoHideMs = 10_000L
    private val uiHandler = Handler(Looper.getMainLooper())

    private val hideOsdRunnable = Runnable {
        if (isPlayerOpen && !isScreenLocked && !isUserScrubbing && !isStripInteracting && !binding.rvBottomChannelStrip.hasFocus()) {
            setOsdVisible(false)
        }
    }

    private val statsRefreshRunnable = object : Runnable {
        override fun run() {
            binding.tvClock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            if (isPlayerOpen) {
                updateOsdStreamStats()
                updateTimelineUi()
                uiHandler.postDelayed(this, 1_000L)
            }
        }
    }

    private val reconnectRunnable = Runnable {
        val target = currentChannel ?: return@Runnable
        if (!isPlayerOpen) return@Runnable
        if (!useVlc && reconnectAttempts >= maxExoReconnectAttempts && vlcManager != null) {
            switchToVlcAutomatically(target)
            return@Runnable
        }
        reconnectAttempts += 1
        binding.tvCurrentChannel.text = "Bağlantı yenileniyor: ${target.name}"
        startStreamInternal(target.streamUrl)
    }

    private val bufferingWatchdogRunnable = Runnable {
        val exo = exoPlayer ?: return@Runnable
        val target = currentChannel ?: return@Runnable
        if (!isPlayerOpen || useVlc) return@Runnable
        if (exo.playbackState == Player.STATE_BUFFERING) {
            if (vlcManager != null) switchToVlcAutomatically(target) else scheduleReconnect()
        }
    }

    private var activeTab = SectionTab.LIVE
    private var activeCategory: String? = null
    private var searchQuery: String = ""
    private var onlyFavorites: Boolean = false

    private val liveChannels = mutableListOf<ChannelItem>()
    private val vodItems = mutableListOf<ChannelItem>()
    private val seriesItems = mutableListOf<ChannelItem>()
    private val visibleChannels = mutableListOf<ChannelItem>()
    private val visibleCategoryRows = mutableListOf<CategoryRow>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        originalRootPadding = binding.root.paddingLeft
        originalPlayerHeight = binding.playerContainer.layoutParams.height
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setupWindowInsets()
        setupButtons()
        setupSeekBar()
        setupCategoryRowsList()
        setupBottomChannelStrip()
        setupBackNavigation()
        initPlayers()
        startLocalPairingServer()

        setPlayerVisible(false)
        switchTab(SectionTab.LIVE)
        restoreSavedSession()
    }

    private fun stopAllPlayersCompletely() {
        try {
            exoPlayer?.stop()
            exoPlayer?.clearMediaItems()
        } catch (_: Throwable) {
        }
        try {
            vlcManager?.stop()
        } catch (_: Throwable) {
        }
    }

    private fun switchToVlcAutomatically(target: ChannelItem) {
        if (vlcManager == null || useVlc) return
        useVlc = true
        reconnectAttempts = 0
        stopBufferingWatchdog()
        syncPlayerVisibility()
        updateOsdControlsState()
        updateTimelineUi()
        startStreamInternal(target.streamUrl)
    }

    private fun shouldPreferVlcInitially(channel: ChannelItem): Boolean {
        if (vlcManager == null) return false
        val urlLower = channel.streamUrl.lowercase(Locale.ROOT)
        return urlLower.startsWith("rtsp://")
    }

    private fun hasUnsupportedAudioOrVideoTrack(tracks: Tracks): Boolean {
        var hasAudio = false
        var supportedAudio = false
        var hasVideo = false
        var supportedVideo = false
        for (group in tracks.groups) {
            if (group.type == C.TRACK_TYPE_AUDIO) {
                hasAudio = true
                if ((0 until group.length).any { group.isTrackSupported(it) }) supportedAudio = true
            } else if (group.type == C.TRACK_TYPE_VIDEO) {
                hasVideo = true
                if ((0 until group.length).any { group.isTrackSupported(it) }) supportedVideo = true
            }
        }
        return (hasAudio && !supportedAudio) || (hasVideo && !supportedVideo)
    }

    private fun startLocalPairingServer() {
        localPlaylistServer?.stop()
        localPlaylistServer = LocalPlaylistServer(
            port = 8787,
            token = pairToken,
            onPayloadReceived = { payload -> runOnUiThread { handleIncomingRemotePayload(payload) } }
        ).also { it.start() }
    }

    private fun handleIncomingRemotePayload(payload: IncomingPlaylistPayload) {
        when (payload) {
            is IncomingPlaylistPayload.M3uUrl -> loadM3uFromUrl(payload.url, autoPlayFirst = false)
            is IncomingPlaylistPayload.M3uRaw -> {
                lifecycleScope.launch {
                    val parsed = withContext(Dispatchers.Default) { M3uParser.parse(payload.content) }
                    if (parsed.isNotEmpty()) {
                        liveChannels.clear()
                        liveChannels.addAll(parsed)
                        vodItems.clear()
                        seriesItems.clear()
                        syncFavoritesState()
                        switchTab(SectionTab.LIVE)
                        binding.tvCurrentChannel.text = "QR ile ${liveChannels.size} kanal yüklendi"
                    }
                }
            }
            is IncomingPlaylistPayload.Xtream -> {
                loadXtreamAllContent(XtreamConfig(payload.host, payload.username, payload.password), autoPlayFirst = false)
            }
        }
    }

    private fun showQrPairingDialog() {
        val server = localPlaylistServer ?: return
        val pairUrl = server.getDevicePairUrl()
        if (pairUrl == null) {
            binding.tvCurrentChannel.text = "Yerel Wi-Fi/Modem IP adresi bulunamadı."
            return
        }
        val qrBitmap = try {
            QrCodeGenerator.createBitmap(pairUrl, 640, quietZone = 4)
        } catch (_: Throwable) {
            null
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 28, 40, 20)
            gravity = android.view.Gravity.CENTER_HORIZONTAL
        }
        if (qrBitmap != null) {
            container.addView(ImageView(this).apply {
                setBackgroundColor(Color.WHITE)
                setPadding(24, 24, 24, 24)
                setImageBitmap(qrBitmap)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(560, 560)
            })
        }
        container.addView(TextView(this).apply {
            setPadding(0, 18, 0, 0)
            setTextColor(Color.WHITE)
            textSize = 13f
            text = "Aynı ağdaki telefondan tarayın veya açın:\n$pairUrl"
        })
        AlertDialog.Builder(this)
            .setTitle("QR ile Liste Gönder")
            .setView(container)
            .setPositiveButton("Kapat", null)
            .show()
    }

    private fun setupWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            if (isPlayerFullscreen) {
                binding.root.setPadding(0, 0, 0, 0)
            } else {
                binding.root.setPadding(
                    originalRootPadding,
                    sysBars.top + originalRootPadding,
                    originalRootPadding,
                    sysBars.bottom + originalRootPadding
                )
            }
            insets
        }
    }

    private fun applySystemBarsVisibility(fullscreen: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (fullscreen) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun formatDurationMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0L) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        else String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }

    private fun updateTimelineUi() {
        val exo = exoPlayer
        val isVodOrSeries = activeTab == SectionTab.VOD || activeTab == SectionTab.SERIES
        if (useVlc || exo == null) {
            binding.tvElapsedTime.text = "00:00"
            binding.tvTotalDuration.text = if (isVodOrSeries) "00:00" else "● CANLI"
            binding.sbPlaybackPosition.isEnabled = isVodOrSeries
            return
        }
        val duration = exo.duration
        if (duration > 0L && duration != C.TIME_UNSET && !exo.isCurrentMediaItemLive) {
            val pos = exo.currentPosition.coerceIn(0L, duration)
            binding.sbPlaybackPosition.isEnabled = true
            binding.tvElapsedTime.text = formatDurationMs(pos)
            binding.tvTotalDuration.text = formatDurationMs(duration)
            if (!isUserScrubbing) {
                binding.sbPlaybackPosition.progress = ((pos.toDouble() / duration.toDouble()) * 1000.0).toInt()
            }
        } else {
            binding.sbPlaybackPosition.isEnabled = isVodOrSeries
            binding.tvElapsedTime.text = formatDurationMs(exo.currentPosition)
            binding.tvTotalDuration.text = if (isVodOrSeries) "VİDEO" else "● CANLI"
            if (!isUserScrubbing) binding.sbPlaybackPosition.progress = 1000
        }
    }

    private fun setupSeekBar() {
        binding.sbPlaybackPosition.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) resetOsdAutoHide()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isUserScrubbing = true
                uiHandler.removeCallbacks(hideOsdRunnable)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isUserScrubbing = false
                val exo = exoPlayer
                if (!useVlc && exo != null && exo.duration > 0L && exo.duration != C.TIME_UNSET) {
                    val target = (((seekBar?.progress ?: 0) / 1000.0) * exo.duration).toLong()
                    exo.seekTo(target)
                }
                updateTimelineUi()
                resetOsdAutoHide()
            }
        })
    }

    private fun updateBottomChannelStripVisibilityAndSelection() {
        val showStrip = isPlayerOpen && isOsdVisible && !isScreenLocked &&
            activeTab == SectionTab.LIVE && visibleChannels.isNotEmpty()
        binding.rvBottomChannelStrip.visibility = if (showStrip) View.VISIBLE else View.GONE
        if (showStrip) {
            bottomStripAdapter?.setActiveStreamUrl(currentChannel?.streamUrl)
            bottomStripAdapter?.notifyDataSetChanged()
            if (currentVisibleIndex in visibleChannels.indices) {
                binding.rvBottomChannelStrip.scrollToPosition(currentVisibleIndex)
            }
        }
    }

    private fun setOsdVisible(visible: Boolean) {
        if (isScreenLocked && visible) return
        isOsdVisible = visible
        binding.playerOsdOverlay.visibility = if (visible) View.VISIBLE else View.GONE
        updateBottomChannelStripVisibilityAndSelection()
        uiHandler.removeCallbacks(hideOsdRunnable)
        if (visible && isPlayerOpen) {
            updateOsdControlsState()
            updateOsdStreamStats()
            updateTimelineUi()
            if (!isStripInteracting) uiHandler.postDelayed(hideOsdRunnable, osdAutoHideMs)
        }
    }

    private fun resetOsdAutoHide() {
        uiHandler.removeCallbacks(hideOsdRunnable)
        if (isOsdVisible && isPlayerOpen && !isScreenLocked && !isUserScrubbing && !isStripInteracting) {
            uiHandler.postDelayed(hideOsdRunnable, osdAutoHideMs)
        }
    }

    private fun setScreenLocked(locked: Boolean) {
        isScreenLocked = locked
        if (locked) {
            isStripInteracting = false
            setOsdVisible(false)
            binding.btnUnlockScreen.visibility = View.VISIBLE
        } else {
            binding.btnUnlockScreen.visibility = View.GONE
            setOsdVisible(true)
        }
    }

    private fun updateOsdControlsState() {
        val isPlayingNow = if (useVlc) isPlayerOpen else (exoPlayer?.isPlaying == true || exoPlayer?.playWhenReady == true)
        binding.btnOsdPlayPause.text = if (isPlayingNow) "⏸ Duraklat" else "▶ Oynat"
        binding.btnOsdFullscreen.text = if (isPlayerFullscreen) "🗗" else "⛶"
    }

    private fun updateOsdStreamStats() {
        if (useVlc) {
            binding.tvOsdStreamInfo.text = "VLC • Otomatik Kodek"
            return
        }
        val exo = exoPlayer ?: return
        val res = if (currentVideoWidth > 0 && currentVideoHeight > 0) {
            when {
                currentVideoHeight >= 2160 -> "4K"
                currentVideoHeight >= 1080 -> "1080p FHD"
                currentVideoHeight >= 720 -> "720p HD"
                else -> "${currentVideoHeight}p"
            }
        } else {
            "HD"
        }
        val fps = if (currentVideoFps > 1f) String.format(Locale.US, " • %.0ffps", currentVideoFps) else ""
        val codec = if (currentVideoCodec.isNotBlank()) " • $currentVideoCodec" else ""
        val bufSec = ((exo.bufferedPosition - exo.currentPosition).coerceAtLeast(0L)) / 1000L
        binding.tvOsdStreamInfo.text = "$res$fps$codec • ${bufSec}s"
    }

    private fun showAudioSubtitleTrackDialog() {
        resetOsdAutoHide()
        val exo = exoPlayer ?: return
        val choices = mutableListOf<TrackChoice>()
        choices.add(TrackChoice("🚫 Altyazıyı Kapat", C.TRACK_TYPE_TEXT, null, -1, isDisableOption = true))

        for (groupInfo in exo.currentTracks.groups) {
            val type = groupInfo.type
            if (type != C.TRACK_TYPE_AUDIO && type != C.TRACK_TYPE_TEXT) continue
            val tag = if (type == C.TRACK_TYPE_AUDIO) "🔊 Ses" else "💬 Altyazı"
            for (i in 0 until groupInfo.length) {
                if (!groupInfo.isTrackSupported(i)) continue
                val fmt: Format = groupInfo.getTrackFormat(i)
                val label = fmt.label?.takeIf { it.isNotBlank() } ?: (fmt.language?.uppercase(Locale.ROOT) ?: "Dil")
                val mark = if (groupInfo.isTrackSelected(i)) " ✓" else ""
                choices.add(TrackChoice("$tag: $label$mark", type, groupInfo.mediaTrackGroup, i))
            }
        }

        if (choices.size <= 1) {
            binding.tvCurrentChannel.text = "Ek ses veya altyazı kanalı bulunamadı."
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Ses ve Altyazı")
            .setItems(choices.map { it.label }.toTypedArray()) { _, which ->
                val picked = choices[which]
                val builder = exo.trackSelectionParameters.buildUpon()
                if (picked.isDisableOption) {
                    builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                } else if (picked.group != null) {
                    builder.setTrackTypeDisabled(picked.trackType, false)
                    builder.setOverrideForType(TrackSelectionOverride(picked.group, listOf(picked.trackIndex)))
                }
                exo.trackSelectionParameters = builder.build()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun setPlayerFullscreen(fullscreen: Boolean) {
        if (!isPlayerOpen && fullscreen) return
        if (isPlayerFullscreen == fullscreen) {
            applySystemBarsVisibility(fullscreen)
            updateBottomChannelStripVisibilityAndSelection()
            return
        }
        isPlayerFullscreen = fullscreen
        requestedOrientation = if (fullscreen) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }

        val menuVis = if (fullscreen) View.GONE else View.VISIBLE
        binding.topBar.visibility = menuVis
        binding.infoCard.visibility = menuVis
        binding.modeTabs.visibility = menuVis
        binding.rvChannels.visibility = menuVis

        val lp = binding.playerContainer.layoutParams as LinearLayout.LayoutParams
        if (fullscreen) {
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT
            lp.topMargin = 0
        } else {
            lp.height = originalPlayerHeight
            lp.topMargin = (8 * resources.displayMetrics.density).toInt()
        }
        binding.playerContainer.layoutParams = lp
        applySystemBarsVisibility(fullscreen)
        updateOsdControlsState()
        updateBottomChannelStripVisibilityAndSelection()
        resetOsdAutoHide()
    }

    private fun applyResizeMode(index: Int) {
        resizeModeIndex = (index + resizeModes.size) % resizeModes.size
        val (mode, label) = resizeModes[resizeModeIndex]
        binding.playerView.resizeMode = mode
        persistSessionState()
        resetOsdAutoHide()
        binding.tvCurrentChannel.text = "Görüntü Oranı: $label"
    }

    private fun showPlayerSettingsDialog() {
        resetOsdAutoHide()
        val ch = currentChannel
        val options = arrayOf(
            if (isPlayerFullscreen) "Normal Ekrana Dön" else "Tam Ekran Yap",
            "Görüntü Oranı (${resizeModes[resizeModeIndex].second})",
            if (highBufferMode) "Tampon: Yüksek (Dengeliye Geç)" else "Tampon: Dengeli (Yükseğe Geç)",
            "Harici Oynatıcıda Aç"
        )
        AlertDialog.Builder(this)
            .setTitle(ch?.name ?: "Oynatıcı Ayarları")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> setPlayerFullscreen(!isPlayerFullscreen)
                    1 -> applyResizeMode(resizeModeIndex + 1)
                    2 -> {
                        highBufferMode = !highBufferMode
                        persistSessionState()
                        binding.tvCurrentChannel.text = if (highBufferMode) "Yüksek tampon aktif" else "Dengeli tampon aktif"
                    }
                    3 -> {
                        val url = ch?.streamUrl ?: return@setItems
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(Uri.parse(url), "video/*")
                        }, "Harici Oynatıcı Seç"))
                    }
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun startBufferingWatchdog() {
        uiHandler.removeCallbacks(bufferingWatchdogRunnable)
        if (!useVlc && isPlayerOpen && currentChannel != null) {
            uiHandler.postDelayed(bufferingWatchdogRunnable, bufferingTimeoutMs)
        }
    }

    private fun stopBufferingWatchdog() {
        uiHandler.removeCallbacks(bufferingWatchdogRunnable)
    }

    private fun scheduleReconnect() {
        stopBufferingWatchdog()
        val target = currentChannel ?: return
        if (!isPlayerOpen) return
        if (!useVlc && vlcManager != null) {
            switchToVlcAutomatically(target)
            return
        }
        if (reconnectAttempts >= 1) {
            binding.tvCurrentChannel.text = "Bağlantı koptu: ${target.name}"
            return
        }
        uiHandler.removeCallbacks(reconnectRunnable)
        uiHandler.postDelayed(reconnectRunnable, 800L)
    }

    private fun cancelReconnect() {
        stopBufferingWatchdog()
        uiHandler.removeCallbacks(reconnectRunnable)
        reconnectAttempts = 0
    }

    private fun setPlayerVisible(visible: Boolean) {
        isPlayerOpen = visible
        binding.playerContainer.visibility = if (visible) View.VISIBLE else View.GONE
        uiHandler.removeCallbacks(statsRefreshRunnable)
        if (visible) {
            syncPlayerVisibility()
            setOsdVisible(true)
            updateTimelineUi()
            uiHandler.post(statsRefreshRunnable)
        } else {
            stopAllPlayersCompletely()
            currentChannel = null
            currentVisibleIndex = -1
            categoryRowAdapter?.setActiveStreamUrl(null)
            bottomStripAdapter?.setActiveStreamUrl(null)
            isScreenLocked = false
            isStripInteracting = false
            binding.btnUnlockScreen.visibility = View.GONE
            binding.rvBottomChannelStrip.visibility = View.GONE
            if (isPlayerFullscreen) {
                setPlayerFullscreen(false)
            } else {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                applySystemBarsVisibility(false)
            }
            cancelReconnect()
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isScreenLocked) return
                if (isPlayerFullscreen) {
                    setPlayerFullscreen(false)
                    setPlayerVisible(false)
                    return
                }
                if (isPlayerOpen) {
                    cancelReconnect()
                    setPlayerVisible(false)
                    return
                }
                if (activeCategory != null || onlyFavorites || searchQuery.isNotBlank()) {
                    activeCategory = null
                    onlyFavorites = false
                    searchQuery = ""
                    updateTabVisuals()
                    refreshVisibleList()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isPlayerFullscreen) {
            applySystemBarsVisibility(true)
            updateBottomChannelStripVisibilityAndSelection()
        }
    }

    private fun restoreSavedSession() {
        val prefs = getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE)
        highBufferMode = prefs.getBoolean("high_buffer_mode", false)
        resizeModeIndex = prefs.getInt("resize_mode_index", 0).coerceIn(0, resizeModes.lastIndex)
        binding.playerView.resizeMode = resizeModes[resizeModeIndex].first

        favorites.clear()
        favorites.addAll(prefs.getStringSet("favorites", emptySet()).orEmpty())
        watchedEpisodes.clear()
        watchedEpisodes.addAll(prefs.getStringSet("watched_episodes", emptySet()).orEmpty())

        val xtreamHost = prefs.getString("xtream_host", null)
        val xtreamUser = prefs.getString("xtream_user", null)
        val xtreamPass = prefs.getString("xtream_pass", null)
        val lastM3uUrl = prefs.getString("last_m3u_url", null)

        if (!xtreamHost.isNullOrBlank() && !xtreamUser.isNullOrBlank()) {
            loadXtreamAllContent(XtreamConfig(xtreamHost, xtreamUser, xtreamPass.orEmpty()), autoPlayFirst = false)
        } else if (!lastM3uUrl.isNullOrBlank()) {
            loadM3uFromUrl(lastM3uUrl, autoPlayFirst = false)
        }
    }

    private fun syncPlayerVisibility() {
        binding.playerView.visibility = if (useVlc) View.GONE else View.VISIBLE
        binding.vlcVideoLayout.visibility = if (useVlc) View.VISIBLE else View.GONE
        if (useVlc) {
            try { vlcManager?.attachView(binding.vlcVideoLayout) } catch (_: Throwable) {}
        }
    }

    private fun updateTabVisuals() {
        val tabs = listOf(
            SectionTab.LIVE to binding.btnTabLive,
            SectionTab.VOD to binding.btnTabVod,
            SectionTab.SERIES to binding.btnTabSeries
        )
        tabs.forEach { (tab, btn) ->
            val selected = tab == activeTab
            btn.isSelected = selected
            btn.setTextColor(if (selected) Color.WHITE else Color.parseColor("#8B949E"))
            btn.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        }
        binding.btnCategory.text = when {
            searchQuery.isNotBlank() -> "Ara: $searchQuery"
            onlyFavorites -> "Favoriler"
            activeCategory != null -> "Kat: $activeCategory"
            else -> "Kategoriler"
        }
        val tabLabel = when (activeTab) {
            SectionTab.LIVE -> "Canlı TV (${liveChannels.size})"
            SectionTab.VOD -> "Filmler (${vodItems.size})"
            SectionTab.SERIES -> "Diziler (${seriesItems.size})"
        }
        val filterSummary = buildList {
            if (onlyFavorites) add("Favoriler")
            if (activeCategory != null) add(activeCategory)
            if (searchQuery.isNotBlank()) add("\"$searchQuery\"")
        }.ifEmpty { listOf("Tüm Kategoriler") }.joinToString(" • ")

        binding.tvActiveSection.text = "Bölüm: $tabLabel  |  Filtre: $filterSummary"
    }

    private fun getTabSourceList(tab: SectionTab): List<ChannelItem> = when (tab) {
        SectionTab.LIVE -> liveChannels
        SectionTab.VOD -> vodItems
        SectionTab.SERIES -> seriesItems
    }

    private fun switchTab(tab: SectionTab, resetCategory: Boolean = true) {
        activeTab = tab
        if (resetCategory) {
            activeCategory = null
            onlyFavorites = false
        }
        updateTabVisuals()
        refreshVisibleList()
        binding.rvChannels.scrollToPosition(0)
    }

    private fun applyCategoryFilter(categoryName: String?) {
        activeCategory = categoryName
        onlyFavorites = false
        updateTabVisuals()
        refreshVisibleList()
        binding.rvChannels.scrollToPosition(0)
    }

    private fun refreshVisibleList() {
        val sourceList = getTabSourceList(activeTab)
        val q = searchQuery.trim()
        val filtered = sourceList.filter { ch ->
            val catMatch = activeCategory == null || ch.group == activeCategory
            val favMatch = !onlyFavorites || ch.isFavorite || favorites.contains(ch.streamUrl)
            val queryMatch = q.isEmpty() ||
                ch.name.contains(q, ignoreCase = true) ||
                ch.group.contains(q, ignoreCase = true)
            catMatch && favMatch && queryMatch
        }
        visibleChannels.clear()
        visibleChannels.addAll(filtered)

        val unit = when (activeTab) {
            SectionTab.LIVE -> "kanal"
            SectionTab.VOD -> "film"
            SectionTab.SERIES -> "dizi"
        }
        val grouped = linkedMapOf<String, MutableList<ChannelItem>>()
        filtered.forEach { item ->
            val cat = item.group.trim().ifEmpty { "Genel" }
            grouped.getOrPut(cat) { mutableListOf() }.add(item)
        }
        visibleCategoryRows.clear()
        grouped.forEach { (title, items) ->
            visibleCategoryRows.add(CategoryRow(title, "${items.size} $unit", items))
        }
        currentVisibleIndex = currentChannel?.let { cur -> visibleChannels.indexOfFirst { it.streamUrl == cur.streamUrl } } ?: -1

        categoryRowAdapter?.setActiveStreamUrl(currentChannel?.streamUrl)
        categoryRowAdapter?.notifyDataSetChanged()
        bottomStripAdapter?.setActiveStreamUrl(currentChannel?.streamUrl)
        bottomStripAdapter?.notifyDataSetChanged()
        updateBottomChannelStripVisibilityAndSelection()
    }

    private fun showSearchDialog() {
        val input = EditText(this).apply {
            hint = "Kanal, film veya dizi adı yazın..."
            setText(searchQuery)
        }
        AlertDialog.Builder(this)
            .setTitle("İçerik Ara")
            .setView(input)
            .setPositiveButton("Ara") { _, _ ->
                searchQuery = input.text.toString().trim()
                updateTabVisuals()
                refreshVisibleList()
                binding.rvChannels.scrollToPosition(0)
                binding.tvCurrentChannel.text = if (searchQuery.isBlank()) {
                    "Arama temizlendi"
                } else {
                    "\"$searchQuery\" için ${visibleChannels.size} sonuç"
                }
            }
            .setNeutralButton("Temizle") { _, _ ->
                searchQuery = ""
                updateTabVisuals()
                refreshVisibleList()
                binding.rvChannels.scrollToPosition(0)
                binding.tvCurrentChannel.text = "Arama temizlendi"
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showCategoryDialog() {
        val groups = getTabSourceList(activeTab)
            .map { it.group.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
        if (groups.isEmpty() && getTabSourceList(activeTab).isEmpty()) {
            binding.tvCurrentChannel.text = "Bu bölümde içerik bulunamadı."
            return
        }
        val items = arrayOf("Tüm Kategoriler", "★ Favorilerim") + groups.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Kategori Seç")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> applyCategoryFilter(null)
                    1 -> {
                        activeCategory = null
                        onlyFavorites = true
                        updateTabVisuals()
                        refreshVisibleList()
                    }
                    else -> applyCategoryFilter(groups[which - 2])
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun persistSessionState() {
        getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("high_buffer_mode", highBufferMode)
            .putInt("resize_mode_index", resizeModeIndex)
            .putStringSet("favorites", favorites.toSet())
            .putStringSet("watched_episodes", watchedEpisodes.toSet())
            .putString("current_stream_url", currentChannel?.streamUrl)
            .apply()
    }

    private fun markEpisodeWatched(url: String) {
        if (url.isNotBlank()) {
            watchedEpisodes.add(url)
            persistSessionState()
        }
    }

    private fun initPlayers() {
        val renderersFactory = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("IPTVProPlayer/1.0")
            .setAllowCrossProtocolRedirects(true)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 2_500, 5_000)
            .build()

        exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .setLoadControl(loadControl)
            .build()
            .also { exo ->
                binding.playerView.player = exo
                binding.playerView.resizeMode = resizeModes[resizeModeIndex].first
                exo.addListener(object : Player.Listener {
                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        currentVideoWidth = videoSize.width
                        currentVideoHeight = videoSize.height
                        updateOsdStreamStats()
                    }

                    override fun onTracksChanged(tracks: Tracks) {
                        val target = currentChannel
                        if (!useVlc && target != null && vlcManager != null && hasUnsupportedAudioOrVideoTrack(tracks)) {
                            stopBufferingWatchdog()
                            switchToVlcAutomatically(target)
                            return
                        }
                        for (group in tracks.groups) {
                            if (group.type == C.TRACK_TYPE_VIDEO && group.isSelected) {
                                for (i in 0 until group.length) {
                                    if (group.isTrackSelected(i)) {
                                        val fmt = group.getTrackFormat(i)
                                        if (fmt.frameRate > 0f) currentVideoFps = fmt.frameRate
                                        currentVideoCodec = fmt.codecs ?: fmt.sampleMimeType.orEmpty()
                                        break
                                    }
                                }
                            }
                        }
                        updateOsdStreamStats()
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        updateOsdControlsState()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        when (playbackState) {
                            Player.STATE_BUFFERING -> startBufferingWatchdog()
                            Player.STATE_READY -> {
                                stopBufferingWatchdog()
                                reconnectAttempts = 0
                                updateOsdControlsState()
                                updateOsdStreamStats()
                                updateTimelineUi()
                            }
                            Player.STATE_ENDED -> {
                                stopBufferingWatchdog()
                                scheduleReconnect()
                            }
                            Player.STATE_IDLE -> stopBufferingWatchdog()
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        stopBufferingWatchdog()
                        val target = currentChannel
                        if (!useVlc && target != null && vlcManager != null) {
                            switchToVlcAutomatically(target)
                        } else {
                            scheduleReconnect()
                        }
                    }
                })
            }

        try {
            vlcManager = VlcPlayerManager(this).also { it.attachView(binding.vlcVideoLayout) }
        } catch (_: Throwable) {
            vlcManager = null
            useVlc = false
        }
    }

    private fun setupButtons() {
        binding.btnQrPair.setOnClickListener { showQrPairingDialog() }
        binding.btnLoadM3u.setOnClickListener { showM3uDialog() }
        binding.btnLoadXtream.setOnClickListener { showXtreamDialog() }
        binding.root.findViewById<View>(R.id.btnSearch)?.setOnClickListener { showSearchDialog() }
        binding.btnTabLive.setOnClickListener { switchTab(SectionTab.LIVE) }
        binding.btnTabVod.setOnClickListener { switchTab(SectionTab.VOD) }
        binding.btnTabSeries.setOnClickListener { switchTab(SectionTab.SERIES) }
        binding.btnCategory.setOnClickListener { showCategoryDialog() }

        binding.playerView.setOnClickListener { if (!isScreenLocked && isPlayerOpen) setOsdVisible(!isOsdVisible) }
        binding.vlcVideoLayout.setOnClickListener { if (!isScreenLocked && isPlayerOpen) setOsdVisible(!isOsdVisible) }
        binding.playerOsdOverlay.setOnClickListener { if (!isScreenLocked && isPlayerOpen) setOsdVisible(false) }

        binding.btnOsdClose.setOnClickListener {
            cancelReconnect()
            setPlayerVisible(false)
        }
        binding.btnOsdPrevChannel.setOnClickListener {
            resetOsdAutoHide()
            stepChannel(-1)
        }
        binding.btnOsdNextChannel.setOnClickListener {
            resetOsdAutoHide()
            stepChannel(1)
        }
        binding.btnOsdPlayPause.setOnClickListener {
            resetOsdAutoHide()
            if (useVlc) vlcManager?.pause() else exoPlayer?.let { if (it.isPlaying) it.pause() else it.play() }
            updateOsdControlsState()
        }
        binding.btnOsdTracks.setOnClickListener { showAudioSubtitleTrackDialog() }
        binding.btnOsdAspect.setOnClickListener { applyResizeMode(resizeModeIndex + 1) }
        binding.btnOsdFullscreen.setOnClickListener { setPlayerFullscreen(!isPlayerFullscreen) }
        binding.btnOsdLock.setOnClickListener { setScreenLocked(true) }
        binding.btnUnlockScreen.setOnClickListener { setScreenLocked(false) }
        binding.btnOsdSettings.setOnClickListener { showPlayerSettingsDialog() }
    }

    private fun showM3uDialog() {
        val prefs = getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE)
        val input = EditText(this).apply {
            hint = "https://ornek-adres.com/liste.m3u8"
            setText(prefs.getString("last_m3u_url", ""))
        }
        AlertDialog.Builder(this)
            .setTitle("M3U / M3U8 URL Yükle")
            .setView(input)
            .setPositiveButton("Yükle") { _, _ ->
                val url = input.text.toString().trim()
                if (url.isNotEmpty()) loadM3uFromUrl(url)
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showXtreamDialog() {
        val prefs = getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 10)
        }
        val hostInput = EditText(this).apply {
            hint = "Host (örn: http://panel:8080)"
            setText(prefs.getString("xtream_host", ""))
        }
        val userInput = EditText(this).apply {
            hint = "Kullanıcı Adı"
            setText(prefs.getString("xtream_user", ""))
        }
        val passInput = EditText(this).apply {
            hint = "Şifre"
            setText(prefs.getString("xtream_pass", ""))
        }
        container.addView(hostInput)
        container.addView(userInput)
        container.addView(passInput)

        AlertDialog.Builder(this)
            .setTitle("Xtream Giriş")
            .setView(container)
            .setPositiveButton("Bağlan") { _, _ ->
                val cfg = XtreamConfig(
                    hostInput.text.toString().trim(),
                    userInput.text.toString().trim(),
                    passInput.text.toString().trim()
                )
                if (cfg.hostUrl.isNotEmpty() && cfg.username.isNotEmpty()) loadXtreamAllContent(cfg)
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun loadM3uFromUrl(m3uUrl: String, autoPlayFirst: Boolean = false) {
        getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE).edit()
            .putString("last_m3u_url", m3uUrl)
            .remove("xtream_host")
            .remove("xtream_user")
            .remove("xtream_pass")
            .apply()

        binding.tvCurrentChannel.text = "M3U listesi yükleniyor..."
        lifecycleScope.launch {
            try {
                val raw = withContext(Dispatchers.IO) { URL(m3uUrl).readText() }
                val parsed = withContext(Dispatchers.Default) { M3uParser.parse(raw) }
                if (parsed.isNotEmpty()) {
                    liveChannels.clear()
                    liveChannels.addAll(parsed)
                    vodItems.clear()
                    seriesItems.clear()
                    syncFavoritesState()
                    switchTab(SectionTab.LIVE)
                    binding.tvCurrentChannel.text = "Canlı kanal sayısı: ${liveChannels.size}"
                    if (autoPlayFirst) playChannel(liveChannels.first())
                } else {
                    binding.tvCurrentChannel.text = "M3U listesinde kanal bulunamadı."
                }
            } catch (e: Exception) {
                binding.tvCurrentChannel.text = "M3U hatası: ${e.message}"
            }
        }
    }

    fun loadXtreamAllContent(config: XtreamConfig, autoPlayFirst: Boolean = false) {
        saveXtreamPrefs(config)
        binding.tvCurrentChannel.text = "Xtream verileri çekiliyor..."
        lifecycleScope.launch {
            try {
                val liveDeferred = async { XtreamClient.fetchLiveChannels(config) }
                val vodDeferred = async { XtreamClient.fetchVodItems(config) }
                val seriesDeferred = async { XtreamClient.fetchSeriesItems(config) }

                liveChannels.clear()
                liveChannels.addAll(liveDeferred.await().getOrDefault(emptyList()))
                vodItems.clear()
                vodItems.addAll(vodDeferred.await().getOrDefault(emptyList()))
                seriesItems.clear()
                seriesItems.addAll(seriesDeferred.await().getOrDefault(emptyList()))

                syncFavoritesState()
                switchTab(SectionTab.LIVE)
                binding.tvCurrentChannel.text =
                    "Canlı: ${liveChannels.size} | Filmler: ${vodItems.size} | Diziler: ${seriesItems.size}"
                if (autoPlayFirst && liveChannels.isNotEmpty()) playChannel(liveChannels.first())
            } catch (e: Exception) {
                binding.tvCurrentChannel.text = "Xtream hatası: ${e.message}"
            }
        }
    }

    private fun startStreamInternal(streamUrl: String) {
        if (streamUrl.isBlank()) return
        syncPlayerVisibility()
        if (useVlc && vlcManager != null) {
            try { exoPlayer?.stop(); exoPlayer?.clearMediaItems() } catch (_: Throwable) {}
            vlcManager?.play(streamUrl)
        } else {
            try { vlcManager?.stop() } catch (_: Throwable) {}
            exoPlayer?.apply {
                stop()
                clearMediaItems()
                setMediaItem(MediaItem.fromUri(streamUrl))
                prepare()
                playWhenReady = true
            }
        }
    }

    private fun playChannel(channel: ChannelItem) {
        if (channel.streamUrl.isBlank()) return
        if (channel.streamUrl.contains("action=get_series_info")) {
            openSeriesEpisodes(channel)
            return
        }
        if (currentChannel != null && currentChannel?.streamUrl != channel.streamUrl) {
            previousChannel = currentChannel
        }
        cancelReconnect()
        stopAllPlayersCompletely()
        useVlc = shouldPreferVlcInitially(channel)
        markEpisodeWatched(channel.streamUrl)
        currentVideoWidth = 0
        currentVideoHeight = 0
        currentVideoFps = 0f
        currentVideoCodec = ""
        setPlayerVisible(true)
        currentChannel = channel
        categoryRowAdapter?.setActiveStreamUrl(channel.streamUrl)
        bottomStripAdapter?.setActiveStreamUrl(channel.streamUrl)
        val idx = visibleChannels.indexOfFirst { it.streamUrl == channel.streamUrl }
        if (idx >= 0) currentVisibleIndex = idx

        if (!isPlayerFullscreen) {
            setPlayerFullscreen(true)
        } else {
            updateBottomChannelStripVisibilityAndSelection()
        }

        val prefix = if (currentVisibleIndex >= 0) "#${currentVisibleIndex + 1} " else ""
        binding.tvCurrentChannel.text = "Oynatılıyor: $prefix${channel.name} (${channel.group})"
        updateOsdControlsState()
        updateOsdStreamStats()
        updateTimelineUi()
        persistSessionState()
        startStreamInternal(channel.streamUrl)
    }

    private fun stepChannel(delta: Int) {
        if (visibleChannels.isEmpty()) return
        val base = if (currentVisibleIndex in visibleChannels.indices) currentVisibleIndex else 0
        val next = (base + delta + visibleChannels.size) % visibleChannels.size
        currentVisibleIndex = next
        playChannel(visibleChannels[next])
    }

    private fun openSeriesEpisodes(seriesItem: ChannelItem) {
        binding.tvCurrentChannel.text = "Sezonlar yükleniyor: ${seriesItem.name}"
        lifecycleScope.launch {
            try {
                val groupedBySeason = withContext(Dispatchers.IO) {
                    val conn = (URL(seriesItem.streamUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10_000
                        readTimeout = 15_000
                    }
                    val jsonStr = conn.inputStream.bufferedReader().use { it.readText() }
                    conn.disconnect()

                    val prefs = getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE)
                    val host = prefs.getString("xtream_host", "").orEmpty().trim().removeSuffix("/")
                    val user = prefs.getString("xtream_user", "").orEmpty().trim()
                    val pass = prefs.getString("xtream_pass", "").orEmpty().trim()

                    val episodesObj = JSONObject(jsonStr).optJSONObject("episodes") ?: JSONObject()
                    val map = sortedMapOf<Int, MutableList<EpisodeOption>>()
                    val keys = episodesObj.keys()
                    while (keys.hasNext()) {
                        val sKey = keys.next()
                        val epArray = episodesObj.optJSONArray(sKey) ?: continue
                        val sNum = sKey.filter { it.isDigit() }.toIntOrNull() ?: 9999
                        for (i in 0 until epArray.length()) {
                            val epObj = epArray.optJSONObject(i) ?: continue
                            val epId = epObj.optString("id", "").trim()
                            if (epId.isEmpty()) continue
                            val ext = epObj.optString("container_extension", "mp4").ifBlank { "mp4" }
                            val epNum = epObj.optString("episode_num", "").filter { it.isDigit() }.toIntOrNull() ?: (i + 1)
                            val title = epObj.optString("title", "").trim().let {
                                if (it.isNotEmpty()) "$epNum. Bölüm - $it" else "$epNum. Bölüm"
                            }
                            map.getOrPut(sNum) { mutableListOf() }
                                .add(EpisodeOption(sNum, epNum, title, "$host/series/$user/$pass/$epId.$ext"))
                        }
                    }
                    map.values.forEach { it.sortBy { ep -> ep.episodeNumber } }
                    map
                }

                if (groupedBySeason.isEmpty()) {
                    binding.tvCurrentChannel.text = "Bu dizi için bölüm bulunamadı."
                    return@launch
                }

                val seasonNumbers = groupedBySeason.keys.toList()
                val seasonLabels = seasonNumbers.map { sNum ->
                    val list = groupedBySeason[sNum].orEmpty()
                    if (sNum == 9999) "Diğer Bölümler (${list.size})" else "$sNum. Sezon (${list.size} Bölüm)"
                }.toTypedArray()

                AlertDialog.Builder(this@MainActivity)
                    .setTitle("${seriesItem.name} — Sezon Seç")
                    .setItems(seasonLabels) { _, sIdx ->
                        val chosenEpisodes = groupedBySeason[seasonNumbers[sIdx]].orEmpty()
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle(seriesItem.name)
                            .setItems(chosenEpisodes.map { it.title }.toTypedArray()) { _, epIdx ->
                                val chosen = chosenEpisodes[epIdx]
                                playChannel(
                                    ChannelItem(
                                        name = "${seriesItem.name} • ${chosen.title}",
                                        streamUrl = chosen.streamUrl,
                                        group = seriesItem.group,
                                        posterUrl = seriesItem.posterUrl
                                    )
                                )
                            }
                            .setNegativeButton("Geri", null)
                            .show()
                    }
                    .setNegativeButton("Kapat", null)
                    .show()
            } catch (e: Exception) {
                binding.tvCurrentChannel.text = "Bölüm hatası: ${e.message}"
            }
        }
    }

    private fun setupCategoryRowsList() {
        binding.rvChannels.layoutManager = LinearLayoutManager(this)
        categoryRowAdapter = CategoryRowAdapter(
            rows = visibleCategoryRows,
            onItemClick = { channel -> playChannel(channel) },
            onFavoriteToggle = { channel ->
                channel.isFavorite = !channel.isFavorite
                if (channel.isFavorite) favorites.add(channel.streamUrl) else favorites.remove(channel.streamUrl)
                persistSessionState()
                if (onlyFavorites) refreshVisibleList()
            },
            onCategoryHeaderClick = { row ->
                applyCategoryFilter(if (activeCategory == row.title) null else row.title)
            }
        ).also {
            it.setActiveStreamUrl(currentChannel?.streamUrl)
            binding.rvChannels.adapter = it
        }
    }

    private fun setupBottomChannelStrip() {
        binding.rvBottomChannelStrip.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        bottomStripAdapter = BottomChannelStripAdapter(
            items = visibleChannels,
            onChannelSelected = { channel, position ->
                currentVisibleIndex = position
                isStripInteracting = false
                resetOsdAutoHide()
                playChannel(channel)
            }
        ).also {
            it.setActiveStreamUrl(currentChannel?.streamUrl)
            binding.rvBottomChannelStrip.adapter = it
        }

        binding.rvBottomChannelStrip.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    isStripInteracting = true
                    uiHandler.removeCallbacks(hideOsdRunnable)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isStripInteracting = false
                    resetOsdAutoHide()
                }
            }
            false
        }
    }

    private fun saveXtreamPrefs(config: XtreamConfig) {
        getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE).edit()
            .putString("xtream_host", config.hostUrl)
            .putString("xtream_user", config.username)
            .putString("xtream_pass", config.password)
            .remove("last_m3u_url")
            .apply()
    }

    private fun syncFavoritesState() {
        (liveChannels + vodItems + seriesItems).forEach { ch ->
            ch.isFavorite = ch.isFavorite || favorites.contains(ch.streamUrl)
            if (ch.isFavorite) favorites.add(ch.streamUrl)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> {
                stepChannel(1)
                true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                stepChannel(-1)
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onStop() {
        super.onStop()
        isStripInteracting = false
        cancelReconnect()
        uiHandler.removeCallbacksAndMessages(null)
        persistSessionState()
        stopAllPlayersCompletely()
    }

    override fun onDestroy() {
        super.onDestroy()
        localPlaylistServer?.stop()
        localPlaylistServer = null
        cancelReconnect()
        uiHandler.removeCallbacksAndMessages(null)
        exoPlayer?.release()
        exoPlayer = null
        vlcManager?.release()
        vlcManager = null
    }
}
