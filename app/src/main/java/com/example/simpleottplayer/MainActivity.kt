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
import android.view.GestureDetector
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
import androidx.recyclerview.widget.RecyclerView
import com.example.simpleottplayer.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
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

    private companion object {
        const val CATEGORY_NAV_PREFIX = "__CAT_NAV__:"
        const val BACK_TO_CATEGORIES_TOKEN = "__BACK_TO_CATEGORIES__"
    }

    private lateinit var binding: ActivityMainBinding
    private var channelAdapter: ChannelAdapter? = null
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
    private val reconnectHandler = Handler(Looper.getMainLooper())

    private val hideOsdRunnable = Runnable {
        if (isPlayerOpen && !isScreenLocked && !isUserScrubbing && !isStripInteracting && !binding.rvBottomChannelStrip.hasFocus()) {
            setOsdVisible(false)
        }
    }

    private val hideDoubleTapFeedbackRunnable = Runnable {
        binding.tvDoubleTapFeedback.visibility = View.GONE
    }

    private val statsRefreshRunnable = object : Runnable {
        override fun run() {
            if (isPlayerOpen) {
                updateOsdStreamStats()
                updateTimelineUi()
                reconnectHandler.postDelayed(this, 1_000L)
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
            if (vlcManager != null) {
                switchToVlcAutomatically(target)
            } else {
                scheduleReconnect()
            }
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

    private val numberInputHandler = Handler(Looper.getMainLooper())
    private val numberInputBuffer = StringBuilder()
    private val submitNumberRunnable = Runnable {
        val typed = numberInputBuffer.toString()
        numberInputBuffer.clear()
        val channelNumber = typed.toIntOrNull() ?: return@Runnable
        val playableList = playableItemsInCurrentContext()
        val targetIndex = channelNumber - 1
        if (targetIndex in playableList.indices) {
            val chosen = playableList[targetIndex]
            val idxInVisible = visibleChannels.indexOfFirst { it.streamUrl == chosen.streamUrl }
            if (idxInVisible >= 0) {
                currentVisibleIndex = idxInVisible
                binding.rvChannels.scrollToPosition(idxInVisible)
            }
            playChannel(chosen)
        } else {
            binding.tvCurrentChannel.text = "Kanal #$channelNumber bulunamadı"
        }
    }

    private lateinit var playerGestureDetector: GestureDetector

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            binding = ActivityMainBinding.inflate(layoutInflater)
            setContentView(binding.root)

            originalRootPadding = binding.root.paddingLeft
            setupWindowInsets()
            originalPlayerHeight = binding.playerContainer.layoutParams.height
            keepScreenAwake(true)
            setupGestureDetector()
            setupButtons()
            setupSeekBar()
            setupChannelList()
            setupBottomChannelStrip()
            setupBackNavigation()
            initPlayers()
            startLocalPairingServer()
            setPlayerVisible(false)
            switchTab(SectionTab.LIVE)
            binding.tvCurrentChannel.text = "Uygulama hazır — M3U8, Xtream veya QR Eşle kullanın"

            restoreSavedSession()
            focusMenuArea()
        } catch (e: Throwable) {
            setContentView(
                TextView(this).apply {
                    setBackgroundColor(Color.BLACK)
                    setTextColor(Color.WHITE)
                    setPadding(32, 32, 32, 32)
                    textSize = 14f
                    text = "Başlatma hatası:\n${e.javaClass.simpleName}: ${e.message}"
                }
            )
        }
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

    private fun isCategoryCard(item: ChannelItem): Boolean =
        item.streamUrl.startsWith(CATEGORY_NAV_PREFIX)

    private fun isBackToCategoriesCard(item: ChannelItem): Boolean =
        item.streamUrl == BACK_TO_CATEGORIES_TOKEN

    private fun isNavigationCard(item: ChannelItem): Boolean =
        isCategoryCard(item) || isBackToCategoriesCard(item)

    private fun playableItemsInCurrentContext(): List<ChannelItem> {
        val base = getTabSourceList(activeTab)
        val q = searchQuery.trim()
        return base.filter { ch ->
            val catMatch = activeCategory == null || ch.group == activeCategory
            val favMatch = !onlyFavorites || ch.isFavorite || favorites.contains(ch.streamUrl)
            val queryMatch = q.isEmpty() ||
                ch.name.contains(q, ignoreCase = true) ||
                ch.group.contains(q, ignoreCase = true)
            catMatch && favMatch && queryMatch
        }
    }

    private fun isShowingCategoriesOverview(): Boolean =
        activeCategory == null && !onlyFavorites && searchQuery.isBlank()

    private fun isSeekSupportedInCurrentContent(): Boolean {
        if (activeTab == SectionTab.VOD || activeTab == SectionTab.SERIES) return true
        val exo = exoPlayer ?: return false
        return exo.duration > 0L && exo.duration != C.TIME_UNSET && !exo.isCurrentMediaItemLive
    }

    private fun trySeekVlcByMillis(deltaMs: Long): Boolean {
        val vlc = vlcManager ?: return false
        return try {
            val mediaPlayerField = vlc.javaClass.declaredFields.firstOrNull {
                it.type.name.contains("MediaPlayer")
            }?.apply { isAccessible = true }
            val mp = mediaPlayerField?.get(vlc) ?: return false
            val getTime = mp.javaClass.getMethod("getTime")
            val setTime = mp.javaClass.getMethod("setTime", Long::class.javaPrimitiveType)
            val currentTime = (getTime.invoke(mp) as? Long) ?: return false
            val targetTime = (currentTime + deltaMs).coerceAtLeast(0L)
            setTime.invoke(mp, targetTime)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun switchToVlcAutomatically(target: ChannelItem) {
        if (vlcManager == null) return
        useVlc = true
        reconnectAttempts = 0
        stopBufferingWatchdog()
        syncPlayerVisibility()
        updateOsdControlsState()
        updateTimelineUi()
        val prefix = if (currentVisibleIndex >= 0) "#${currentVisibleIndex + 1} " else ""
        binding.tvCurrentChannel.text = "$prefix${target.name} (${target.group})"
        startStreamInternal(target.streamUrl)
    }

    private fun shouldPreferVlcInitially(channel: ChannelItem): Boolean {
        if (vlcManager == null) return false
        val text = "${channel.name} ${channel.streamUrl}".lowercase(Locale.ROOT)
        val extraCodecKeywords = listOf(
            "ac3", "eac3", "ec-3", "dd+", "dolby", "dts", "truehd", "mlp",
            "mpeg2", "mp2", ".avi", ".mkv", ".flv", ".wmv", ".vob", ".divx", "rtsp://"
        )
        return extraCodecKeywords.any { text.contains(it) }
    }

    private fun hasUnsupportedAudioOrVideoTrack(tracks: Tracks): Boolean {
        var hasAudioGroup = false
        var hasSupportedAudio = false
        var hasVideoGroup = false
        var hasSupportedVideo = false

        for (group in tracks.groups) {
            if (group.type == C.TRACK_TYPE_AUDIO) {
                hasAudioGroup = true
                for (i in 0 until group.length) {
                    if (group.isTrackSupported(i)) {
                        hasSupportedAudio = true
                        break
                    }
                }
            } else if (group.type == C.TRACK_TYPE_VIDEO) {
                hasVideoGroup = true
                for (i in 0 until group.length) {
                    if (group.isTrackSupported(i)) {
                        hasSupportedVideo = true
                        break
                    }
                }
            }
        }

        val audioBroken = hasAudioGroup && !hasSupportedAudio
        val videoBroken = hasVideoGroup && !hasSupportedVideo
        return audioBroken || videoBroken
    }

    private fun startLocalPairingServer() {
        localPlaylistServer?.stop()
        localPlaylistServer = LocalPlaylistServer(
            port = 8787,
            token = pairToken,
            onPayloadReceived = { payload ->
                runOnUiThread {
                    handleIncomingRemotePayload(payload)
                }
            }
        ).also { it.start() }
    }

    private fun handleIncomingRemotePayload(payload: IncomingPlaylistPayload) {
        when (payload) {
            is IncomingPlaylistPayload.M3uUrl -> {
                binding.tvCurrentChannel.text = "Telefondan M3U8 alındı, yükleniyor..."
                loadM3uFromUrl(payload.url, autoPlayFirst = false)
            }
            is IncomingPlaylistPayload.M3uRaw -> {
                binding.tvCurrentChannel.text = "Telefondan M3U listesi alındı, işleniyor..."
                lifecycleScope.launch {
                    val parsed = withContext(Dispatchers.Default) { M3uParser.parse(payload.content) }
                    if (parsed.isNotEmpty()) {
                        liveChannels.clear()
                        liveChannels.addAll(parsed)
                        vodItems.clear()
                        seriesItems.clear()
                        syncFavoritesState()
                        switchTab(SectionTab.LIVE)
                        binding.tvCurrentChannel.text = "QR/Telefon ile ${liveChannels.size} kanal yüklendi"
                    } else {
                        binding.tvCurrentChannel.text = "Gelen M3U metninde kanal bulunamadı."
                    }
                }
            }
            is IncomingPlaylistPayload.Xtream -> {
                binding.tvCurrentChannel.text = "Telefondan Xtream bilgisi alındı, bağlanılıyor..."
                loadXtreamAllContent(
                    XtreamConfig(
                        hostUrl = payload.host,
                        username = payload.username,
                        password = payload.password
                    ),
                    autoPlayFirst = false
                )
            }
        }
    }

    private fun showQrPairingDialog() {
        val server = localPlaylistServer ?: LocalPlaylistServer(
            port = 8787,
            token = pairToken,
            onPayloadReceived = { payload -> runOnUiThread { handleIncomingRemotePayload(payload) } }
        ).also {
            it.start()
            localPlaylistServer = it
        }

        val pairUrl = server.getDevicePairUrl()
        if (pairUrl == null) {
            binding.tvCurrentChannel.text = "Yerel Wi-Fi/Modem IP adresi bulunamadı. Aynı modeme bağlı olun."
            return
        }

        val qrBitmap = try {
            QrCodeGenerator.createBitmap(pairUrl, 640)
        } catch (_: Throwable) {
            null
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 24, 36, 16)
            gravity = android.view.Gravity.CENTER_HORIZONTAL
        }

        if (qrBitmap != null) {
            val ivQr = ImageView(this).apply {
                setBackgroundColor(Color.WHITE)
                setPadding(16, 16, 16, 16)
                setImageBitmap(qrBitmap)
                layoutParams = LinearLayout.LayoutParams(480, 480)
            }
            container.addView(ivQr)
        }

        val tvInfo = TextView(this).apply {
            setPadding(0, 16, 0, 0)
            setTextColor(Color.WHITE)
            textSize = 13f
            text = "1. Telefonunuz aynı modeme/Wi-Fi'ye bağlı olsun.\n" +
                "2. QR kodu okutun veya tarayıcıdan şu adresi açın:\n$pairUrl"
        }
        container.addView(tvInfo)

        AlertDialog.Builder(this)
            .setTitle("QR ile Telefondan Liste Gönder")
            .setView(container)
            .setNeutralButton("Adresi Paylaş") { _, _ ->
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, pairUrl)
                }
                startActivity(Intent.createChooser(sendIntent, "Eşleşme Adresini Gönder"))
            }
            .setPositiveButton("Kapat", null)
            .show()
    }

    private fun setupWindowInsets() {
        val baseTopPadding = binding.topBar.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            if (isPlayerFullscreen) {
                binding.root.setPadding(0, 0, 0, 0)
                binding.topBar.setPadding(0, 0, 0, 0)
            } else {
                binding.root.setPadding(
                    originalRootPadding,
                    originalRootPadding,
                    originalRootPadding,
                    sysBars.bottom + originalRootPadding
                )
                binding.topBar.setPadding(
                    binding.topBar.paddingLeft,
                    sysBars.top + baseTopPadding,
                    binding.topBar.paddingRight,
                    binding.topBar.paddingBottom
                )
            }
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun applySystemBarsVisibility(fullscreen: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (fullscreen) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun setupGestureDetector() {
        playerGestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (!isScreenLocked && isPlayerOpen) {
                    setOsdVisible(!isOsdVisible)
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isScreenLocked || !isPlayerOpen) return false
                if (!isSeekSupportedInCurrentContent()) return false
                val width = binding.playerContainer.width.coerceAtLeast(1)
                val isRightSide = e.x >= width * 0.5f
                if (isRightSide) {
                    seekByMillis(10_000L)
                    showDoubleTapBadge("⏩ +10 sn")
                } else {
                    seekByMillis(-10_000L)
                    showDoubleTapBadge("⏪ -10 sn")
                }
                resetOsdAutoHide()
                return true
            }
        })
    }

    private fun showDoubleTapBadge(label: String) {
        binding.tvDoubleTapFeedback.text = label
        binding.tvDoubleTapFeedback.visibility = View.VISIBLE
        reconnectHandler.removeCallbacks(hideDoubleTapFeedbackRunnable)
        reconnectHandler.postDelayed(hideDoubleTapFeedbackRunnable, 750L)
    }

    private fun formatDurationMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    private fun updateTimelineUi() {
        val exo = exoPlayer
        val isVodOrSeries = activeTab == SectionTab.VOD || activeTab == SectionTab.SERIES

        if (useVlc) {
            binding.sbPlaybackPosition.isEnabled = isVodOrSeries
            binding.tvElapsedTime.text = if (isVodOrSeries) "VİDEO" else "CANLI"
            binding.tvTotalDuration.text = if (isVodOrSeries) "SÜRE" else "● CANLI"
            if (!isUserScrubbing) {
                binding.sbPlaybackPosition.progress = 500
                binding.sbPlaybackPosition.secondaryProgress = 500
            }
            return
        }

        if (exo == null) {
            binding.tvElapsedTime.text = "00:00"
            binding.tvTotalDuration.text = if (isVodOrSeries) "00:00" else "● CANLI"
            binding.sbPlaybackPosition.isEnabled = false
            return
        }

        val duration = exo.duration
        val hasKnownDuration = duration > 0L && duration != C.TIME_UNSET && !exo.isCurrentMediaItemLive

        if (hasKnownDuration) {
            val pos = exo.currentPosition.coerceIn(0L, duration)
            val buf = exo.bufferedPosition.coerceIn(pos, duration)
            binding.sbPlaybackPosition.isEnabled = true
            binding.tvElapsedTime.text = formatDurationMs(pos)
            binding.tvTotalDuration.text = formatDurationMs(duration)
            if (!isUserScrubbing) {
                val pct = ((pos.toDouble() / duration.toDouble()) * 1000.0).toInt().coerceIn(0, 1000)
                val bufPct = ((buf.toDouble() / duration.toDouble()) * 1000.0).toInt().coerceIn(pct, 1000)
                binding.sbPlaybackPosition.progress = pct
                binding.sbPlaybackPosition.secondaryProgress = bufPct
            }
        } else if (isVodOrSeries) {
            binding.sbPlaybackPosition.isEnabled = true
            binding.tvElapsedTime.text = formatDurationMs(exo.currentPosition)
            binding.tvTotalDuration.text = "YÜKLENİYOR"
            if (!isUserScrubbing) {
                binding.sbPlaybackPosition.progress = 500
                binding.sbPlaybackPosition.secondaryProgress = 500
            }
        } else {
            binding.sbPlaybackPosition.isEnabled = false
            binding.tvElapsedTime.text = formatDurationMs(exo.currentPosition)
            binding.tvTotalDuration.text = "● CANLI"
            binding.sbPlaybackPosition.progress = 1000
            binding.sbPlaybackPosition.secondaryProgress = 1000
        }
    }

    private fun setupSeekBar() {
        binding.sbPlaybackPosition.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val duration = exoPlayer?.duration ?: 0L
                if (!useVlc && duration > 0L && duration != C.TIME_UNSET) {
                    val targetMs = ((progress / 1000.0) * duration).toLong().coerceIn(0L, duration)
                    binding.tvElapsedTime.text = formatDurationMs(targetMs)
                }
                resetOsdAutoHide()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isUserScrubbing = true
                reconnectHandler.removeCallbacks(hideOsdRunnable)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isUserScrubbing = false
                val progress = seekBar?.progress ?: 500
                val exo = exoPlayer
                val duration = exo?.duration ?: 0L

                if (!useVlc && exo != null) {
                    if (duration > 0L && duration != C.TIME_UNSET) {
                        val targetMs = ((progress / 1000.0) * duration).toLong().coerceIn(0L, duration)
                        exo.seekTo(targetMs)
                    } else if (activeTab == SectionTab.VOD || activeTab == SectionTab.SERIES) {
                        val deltaMs = ((progress - 500) / 50.0 * 10_000L).toLong()
                        seekByMillis(deltaMs)
                    }
                } else if (useVlc && (activeTab == SectionTab.VOD || activeTab == SectionTab.SERIES)) {
                    val deltaMs = ((progress - 500) / 50.0 * 10_000L).toLong()
                    trySeekVlcByMillis(deltaMs)
                }
                updateTimelineUi()
                resetOsdAutoHide()
            }
        })
    }

    private fun updateBottomChannelStripVisibilityAndSelection() {
        val stripSource = playableItemsInCurrentContext()
        val showStrip = isPlayerOpen && isPlayerFullscreen && isOsdVisible && !isScreenLocked &&
            activeTab == SectionTab.LIVE && stripSource.isNotEmpty()

        binding.rvBottomChannelStrip.visibility = if (showStrip) View.VISIBLE else View.GONE
        if (showStrip) {
            bottomStripAdapter?.setActiveStreamUrl(currentChannel?.streamUrl)
            bottomStripAdapter?.notifyDataSetChanged()
            val stripIdx = currentChannel?.let { cur ->
                stripSource.indexOfFirst { it.streamUrl == cur.streamUrl }
            } ?: currentVisibleIndex
            if (stripIdx in stripSource.indices) {
                binding.rvBottomChannelStrip.scrollToPosition(stripIdx)
            }
        }
    }

    private fun setOsdVisible(visible: Boolean) {
        if (isScreenLocked && visible) return
        isOsdVisible = visible
        binding.playerOsdOverlay.visibility = if (visible) View.VISIBLE else View.GONE
        updateBottomChannelStripVisibilityAndSelection()
        reconnectHandler.removeCallbacks(hideOsdRunnable)
        if (visible && isPlayerOpen) {
            updateOsdControlsState()
            updateOsdStreamStats()
            updateTimelineUi()
            if (!isStripInteracting) {
                reconnectHandler.postDelayed(hideOsdRunnable, osdAutoHideMs)
            }
        }
    }

    private fun resetOsdAutoHide() {
        reconnectHandler.removeCallbacks(hideOsdRunnable)
        if (isOsdVisible && isPlayerOpen && !isScreenLocked && !isUserScrubbing && !isStripInteracting) {
            reconnectHandler.postDelayed(hideOsdRunnable, osdAutoHideMs)
        }
    }

    private fun setScreenLocked(locked: Boolean) {
        isScreenLocked = locked
        if (locked) {
            isStripInteracting = false
            setOsdVisible(false)
            binding.btnUnlockScreen.visibility = View.VISIBLE
            binding.btnUnlockScreen.requestFocus()
        } else {
            binding.btnUnlockScreen.visibility = View.GONE
            setOsdVisible(true)
        }
    }

    private fun updateOsdControlsState() {
        val ch = currentChannel
        val prefix = if (currentVisibleIndex >= 0) "#${currentVisibleIndex + 1} " else ""
        binding.tvOsdTitle.text = ch?.let { "$prefix${it.name}  •  ${it.group}" } ?: "Yayın Seçilmedi"

        binding.btnOsdFullscreen.text = if (isPlayerFullscreen) "🗗" else "⛶"
        binding.btnOsdAspect.text = "📐 ${resizeModes[resizeModeIndex].second}"
        binding.btnOsdEngine.visibility = View.GONE

        val isPlayingNow = if (useVlc) {
            isPlayerOpen
        } else {
            exoPlayer?.isPlaying == true || exoPlayer?.playWhenReady == true
        }
        binding.btnOsdPlayPause.text = if (isPlayingNow) "⏸" else "▶"
    }

    private fun updateOsdStreamStats() {
        if (useVlc) {
            binding.tvOsdStreamInfo.text = "HD • Otomatik Kodek"
            return
        }

        val exo = exoPlayer ?: return
        val resPart = if (currentVideoWidth > 0 && currentVideoHeight > 0) {
            val badge = when {
                currentVideoHeight >= 2160 -> "4K"
                currentVideoHeight >= 1080 -> "1080p"
                currentVideoHeight >= 720 -> "720p"
                else -> "SD"
            }
            "${currentVideoWidth}x${currentVideoHeight} $badge"
        } else {
            "Yayın"
        }

        val fpsPart = if (currentVideoFps > 1f) {
            String.format(Locale.US, " • %.0ffps", currentVideoFps)
        } else {
            ""
        }

        val codecPart = if (currentVideoCodec.isNotBlank()) " • $currentVideoCodec" else ""
        val bufferedSec = ((exo.bufferedPosition - exo.currentPosition).coerceAtLeast(0L)) / 1000L
        val bufferPart = " • ${bufferedSec}s"

        binding.tvOsdStreamInfo.text = "$resPart$fpsPart$codecPart$bufferPart"
    }

    private fun showAudioSubtitleTrackDialog() {
        resetOsdAutoHide()
        if (useVlc) {
            binding.tvCurrentChannel.text = "Otomatik ses/altyazı aktif."
            return
        }
        val exo = exoPlayer ?: return
        val tracks: Tracks = exo.currentTracks
        val choices = mutableListOf<TrackChoice>()

        choices.add(
            TrackChoice(
                label = "🚫 Altyazıyı Kapat",
                trackType = C.TRACK_TYPE_TEXT,
                group = null,
                trackIndex = -1,
                isDisableOption = true
            )
        )

        for (groupInfo in tracks.groups) {
            val type = groupInfo.type
            if (type != C.TRACK_TYPE_AUDIO && type != C.TRACK_TYPE_TEXT) continue
            val typeTag = if (type == C.TRACK_TYPE_AUDIO) "🔊 Ses" else "💬 Altyazı"

            for (i in 0 until groupInfo.length) {
                if (!groupInfo.isTrackSupported(i)) continue
                val format: Format = groupInfo.getTrackFormat(i)
                val lang = format.language?.uppercase(Locale.getDefault()) ?: "Bilinmeyen"
                val labelText = format.label?.takeIf { it.isNotBlank() } ?: lang
                val channelsInfo = if (type == C.TRACK_TYPE_AUDIO && format.channelCount > 0) {
                    " (${format.channelCount}ch)"
                } else {
                    ""
                }
                val activeMark = if (groupInfo.isTrackSelected(i)) " ✓" else ""
                choices.add(
                    TrackChoice(
                        label = "$typeTag: $labelText$channelsInfo$activeMark",
                        trackType = type,
                        group = groupInfo.mediaTrackGroup,
                        trackIndex = i
                    )
                )
            }
        }

        if (choices.size <= 1) {
            binding.tvCurrentChannel.text = "Bu yayında ek ses veya altyazı kanalı bulunamadı."
            return
        }

        val labels = choices.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Ses Dili ve Altyazı Seç")
            .setItems(labels) { _, which ->
                val picked = choices[which]
                val builder = exo.trackSelectionParameters.buildUpon()
                if (picked.isDisableOption) {
                    builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                } else if (picked.group != null) {
                    builder.setTrackTypeDisabled(picked.trackType, false)
                    builder.setOverrideForType(
                        TrackSelectionOverride(picked.group, listOf(picked.trackIndex))
                    )
                }
                exo.trackSelectionParameters = builder.build()
                binding.tvCurrentChannel.text = "Seçildi: ${picked.label}"
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun openInExternalPlayer() {
        val ch = currentChannel ?: return
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(ch.streamUrl), "video/*")
                putExtra("title", ch.name)
            }
            startActivity(Intent.createChooser(intent, "Harici Oynatıcı Seç"))
        } catch (e: Exception) {
            binding.tvCurrentChannel.text = "Harici oynatıcı bulunamadı: ${e.message}"
        }
    }

    private fun setPlayerFullscreen(fullscreen: Boolean) {
        if (!isPlayerOpen && fullscreen) return
        isPlayerFullscreen = fullscreen

        if (fullscreen) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }

        val chromeVisibility = if (fullscreen) View.GONE else View.VISIBLE
        binding.topBar.visibility = chromeVisibility
        binding.infoCard.visibility = chromeVisibility
        binding.modeTabs.visibility = chromeVisibility
        binding.rvChannels.visibility = chromeVisibility

        val lp = binding.playerContainer.layoutParams as LinearLayout.LayoutParams
        if (fullscreen) {
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT
            lp.topMargin = 0
        } else {
            lp.height = originalPlayerHeight
            lp.topMargin = (8 * resources.displayMetrics.density).toInt()
        }
        binding.playerContainer.layoutParams = lp
        binding.playerContainer.requestLayout()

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
        updateOsdControlsState()
        resetOsdAutoHide()
        binding.tvCurrentChannel.text = "Görüntü Oranı: $label"
    }

    private fun rebuildExoPlayerWithCurrentSettings() {
        val currentUrl = currentChannel?.streamUrl
        val wasPlaying = exoPlayer?.playWhenReady == true
        exoPlayer?.release()
        exoPlayer = null
        initExoPlayerOnly()
        if (isPlayerOpen && !currentUrl.isNullOrBlank() && !useVlc) {
            val mediaItem = MediaItem.fromUri(currentUrl)
            exoPlayer?.apply {
                setMediaItem(mediaItem)
                prepare()
                playWhenReady = wasPlaying
            }
        }
    }

    private fun showPlayerSettingsDialog() {
        resetOsdAutoHide()
        val bufferStatus = if (highBufferMode) "Yüksek (30s/90s)" else "Dengeli (15s/50s)"
        val ratioStatus = resizeModes[resizeModeIndex].second
        val screenStatus = if (isPlayerFullscreen) "Tam Ekran (Küçült)" else "Normal Ekran (Büyüt)"

        val options = arrayOf(
            "Ekran Modu: $screenStatus",
            "Ses Dili / Altyazı Seç",
            "Tampon Süresi: Şu an $bufferStatus (Değiştir)",
            "Görüntü Oranı: Şu an $ratioStatus (Değiştir)",
            "Harici Oynatıcıda Aç (MX / VLC)",
            "Akışı Şimdi Yenile"
        )

        AlertDialog.Builder(this)
            .setTitle("Player Ayarları")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        if (!isPlayerOpen && currentChannel != null) {
                            playChannel(currentChannel!!)
                        }
                        if (isPlayerOpen) {
                            setPlayerFullscreen(!isPlayerFullscreen)
                        } else {
                            binding.tvCurrentChannel.text = "Önce bir kanal veya yayın başlatın."
                        }
                    }
                    1 -> showAudioSubtitleTrackDialog()
                    2 -> {
                        highBufferMode = !highBufferMode
                        persistSessionState()
                        rebuildExoPlayerWithCurrentSettings()
                        binding.tvCurrentChannel.text = if (highBufferMode) {
                            "Tampon Modu: Yüksek Tampon (30s / 90s)"
                        } else {
                            "Tampon Modu: Dengeli (15s / 50s)"
                        }
                    }
                    3 -> applyResizeMode(resizeModeIndex + 1)
                    4 -> openInExternalPlayer()
                    5 -> {
                        val active = currentChannel
                        if (active != null) {
                            playChannel(active, persistSelection = false)
                        } else {
                            binding.tvCurrentChannel.text = "Yenilenecek aktif yayın yok."
                        }
                    }
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun startBufferingWatchdog() {
        reconnectHandler.removeCallbacks(bufferingWatchdogRunnable)
        if (!useVlc && isPlayerOpen && currentChannel != null) {
            reconnectHandler.postDelayed(bufferingWatchdogRunnable, bufferingTimeoutMs)
        }
    }

    private fun stopBufferingWatchdog() {
        reconnectHandler.removeCallbacks(bufferingWatchdogRunnable)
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
            binding.tvCurrentChannel.text =
                "Bağlantı koptu (${target.name}) — Tekrar seçin"
            return
        }

        reconnectHandler.removeCallbacks(reconnectRunnable)
        reconnectHandler.postDelayed(reconnectRunnable, 800L)
    }

    private fun cancelReconnect() {
        stopBufferingWatchdog()
        reconnectHandler.removeCallbacks(reconnectRunnable)
        reconnectAttempts = 0
    }

    private fun setPlayerVisible(visible: Boolean) {
        isPlayerOpen = visible
        binding.playerContainer.visibility = if (visible) View.VISIBLE else View.GONE
        reconnectHandler.removeCallbacks(statsRefreshRunnable)
        if (visible) {
            syncPlayerVisibility()
            setOsdVisible(true)
            updateTimelineUi()
            reconnectHandler.post(statsRefreshRunnable)
        } else {
            stopAllPlayersCompletely()
            currentChannel = null
            currentVisibleIndex = -1
            channelAdapter?.setActiveStreamUrl(null)
            bottomStripAdapter?.setActiveStreamUrl(null)
            isScreenLocked = false
            isStripInteracting = false
            binding.btnUnlockScreen.visibility = View.GONE
            binding.tvDoubleTapFeedback.visibility = View.GONE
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

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val focus = currentFocus
            val stuckInPlayer = focus == null ||
                focus == binding.playerView ||
                focus == binding.vlcVideoLayout ||
                focus == binding.playerContainer

            if (stuckInPlayer && !isOsdVisible && event.keyCode in listOf(
                    KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_DPAD_RIGHT
                )
            ) {
                if (isPlayerFullscreen) {
                    setOsdVisible(true)
                    if (binding.rvBottomChannelStrip.visibility == View.VISIBLE) {
                        binding.rvBottomChannelStrip.requestFocus()
                    } else {
                        binding.btnOsdPlayPause.requestFocus()
                    }
                } else {
                    focusMenuArea()
                }
                return true
            }
            if (isOsdVisible) {
                resetOsdAutoHide()
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun focusMenuArea() {
        binding.root.post {
            if (isPlayerFullscreen) return@post
            if (visibleChannels.isNotEmpty()) {
                binding.rvChannels.requestFocus()
            } else {
                binding.btnQrPair.requestFocus()
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isScreenLocked) {
                    binding.btnUnlockScreen.requestFocus()
                    return
                }

                if (isPlayerFullscreen) {
                    stopAllPlayersCompletely()
                    setPlayerFullscreen(false)
                    setPlayerVisible(false)
                    focusMenuArea()
                    return
                }

                if (isPlayerOpen) {
                    cancelReconnect()
                    setPlayerVisible(false)
                    focusMenuArea()
                    return
                }

                if (searchQuery.isNotBlank() || onlyFavorites || activeCategory != null) {
                    searchQuery = ""
                    onlyFavorites = false
                    activeCategory = null
                    updateTabVisuals()
                    refreshVisibleList()
                    focusMenuArea()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun keepScreenAwake(awake: Boolean) {
        try {
            if (awake) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            binding.playerView.keepScreenOn = awake
            binding.vlcVideoLayout.keepScreenOn = awake
        } catch (_: Throwable) {
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isPlayerFullscreen) {
            applySystemBarsVisibility(true)
            updateBottomChannelStripVisibilityAndSelection()
        }
    }

    private fun restoreSavedSession() {
        try {
            val prefs = getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE)
            useVlc = false

            highBufferMode = prefs.getBoolean("high_buffer_mode", false)
            resizeModeIndex = prefs.getInt("resize_mode_index", 0).coerceIn(0, resizeModes.lastIndex)
            binding.playerView.resizeMode = resizeModes[resizeModeIndex].first
            if (highBufferMode) {
                rebuildExoPlayerWithCurrentSettings()
            }

            val savedFavs = prefs.getStringSet("favorites", emptySet()).orEmpty()
            favorites.clear()
            favorites.addAll(savedFavs)

            val savedWatched = prefs.getStringSet("watched_episodes", emptySet()).orEmpty()
            watchedEpisodes.clear()
            watchedEpisodes.addAll(savedWatched)

            val xtreamHost = prefs.getString("xtream_host", null)
            val xtreamUser = prefs.getString("xtream_user", null)
            val xtreamPass = prefs.getString("xtream_pass", null)
            val lastM3uUrl = prefs.getString("last_m3u_url", null)

            if (!xtreamHost.isNullOrBlank() && !xtreamUser.isNullOrBlank()) {
                loadXtreamAllContent(
                    XtreamConfig(
                        hostUrl = xtreamHost,
                        username = xtreamUser,
                        password = xtreamPass.orEmpty()
                    ),
                    autoPlayFirst = false
                )
            } else if (!lastM3uUrl.isNullOrBlank()) {
                loadM3uFromUrl(lastM3uUrl, autoPlayFirst = false)
            }
        } catch (e: Throwable) {
            binding.tvCurrentChannel.text = "Oturum geri yükleme uyarısı: ${e.message}"
        }
    }

    private fun syncPlayerVisibility() {
        binding.playerView.visibility = if (useVlc) View.GONE else View.VISIBLE
        binding.vlcVideoLayout.visibility = if (useVlc) View.VISIBLE else View.GONE
        if (useVlc) {
            try {
                vlcManager?.attachView(binding.vlcVideoLayout)
            } catch (_: Throwable) {
            }
        }
    }

    private fun updateTabVisuals() {
        val tabs = listOf(
            SectionTab.LIVE to binding.btnTabLive,
            SectionTab.VOD to binding.btnTabVod,
            SectionTab.SERIES to binding.btnTabSeries
        )
        tabs.forEach { (tab, btn) ->
            val selected = (tab == activeTab)
            btn.isSelected = selected
            btn.setTextColor(if (selected) Color.WHITE else Color.parseColor("#8B949E"))
            btn.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        }

        val hasFilter = activeCategory != null || onlyFavorites || searchQuery.isNotBlank()
        binding.btnCategory.isSelected = hasFilter
        binding.btnCategory.setTextColor(if (hasFilter) Color.WHITE else Color.parseColor("#C9D1D9"))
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
        val viewStage = if (isShowingCategoriesOverview()) "Kategoriler" else "İçerikler"
        val filterSummary = buildList {
            if (onlyFavorites) add("Favoriler")
            if (activeCategory != null) add(activeCategory)
            if (searchQuery.isNotBlank()) add("\"$searchQuery\"")
        }.ifEmpty { listOf(viewStage) }.joinToString(" • ")

        binding.tvActiveSection.text = "Bölüm: $tabLabel  |  Görünüm: $filterSummary"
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
    }

    private fun selectCategory(categoryName: String) {
        activeCategory = categoryName
        onlyFavorites = false
        updateTabVisuals()
        refreshVisibleList()
        binding.rvChannels.scrollToPosition(0)
        binding.tvCurrentChannel.text = "$categoryName kategorisi açıldı (${playableItemsInCurrentContext().size} içerik)"
    }

    private fun clearCategoryToOverview() {
        activeCategory = null
        onlyFavorites = false
        searchQuery = ""
        updateTabVisuals()
        refreshVisibleList()
        binding.rvChannels.scrollToPosition(0)
    }

    private fun refreshVisibleList() {
        val sourceList = getTabSourceList(activeTab)
        visibleChannels.clear()

        if (isShowingCategoriesOverview()) {
            val unitLabel = when (activeTab) {
                SectionTab.LIVE -> "kanal"
                SectionTab.VOD -> "film"
                SectionTab.SERIES -> "dizi"
            }
            val grouped = linkedMapOf<String, MutableList<ChannelItem>>()
            sourceList.forEach { item ->
                val cat = item.group.trim().ifEmpty {
                    when (activeTab) {
                        SectionTab.LIVE -> "Canlı TV"
                        SectionTab.VOD -> "Filmler"
                        SectionTab.SERIES -> "Diziler"
                    }
                }
                grouped.getOrPut(cat) { mutableListOf() }.add(item)
            }
            grouped.forEach { (catName, items) ->
                visibleChannels.add(
                    ChannelItem(
                        name = "📁 $catName",
                        streamUrl = "$CATEGORY_NAV_PREFIX$catName",
                        group = "${items.size} $unitLabel",
                        posterUrl = items.firstOrNull { !it.posterUrl.isNullOrBlank() }?.posterUrl
                    )
                )
            }
        } else {
            if (activeCategory != null) {
                visibleChannels.add(
                    ChannelItem(
                        name = "← Kategorilere Dön",
                        streamUrl = BACK_TO_CATEGORIES_TOKEN,
                        group = activeCategory.orEmpty()
                    )
                )
            }
            visibleChannels.addAll(playableItemsInCurrentContext())
        }

        currentVisibleIndex = currentChannel?.let { cur ->
            visibleChannels.indexOfFirst { !isNavigationCard(it) && it.streamUrl == cur.streamUrl }
        } ?: -1
        channelAdapter?.setActiveStreamUrl(currentChannel?.streamUrl)
        channelAdapter?.notifyDataSetChanged()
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
                binding.tvCurrentChannel.text = if (searchQuery.isBlank()) {
                    "Arama temizlendi"
                } else {
                    "\"$searchQuery\" için ${playableItemsInCurrentContext().size} sonuç bulundu"
                }
            }
            .setNeutralButton("Temizle") { _, _ ->
                searchQuery = ""
                updateTabVisuals()
                refreshVisibleList()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showAddPlaylistDialog() {
        val options = arrayOf("QR Kod ile Telefondan Gönder", "M3U / M3U8 URL Ekle", "Xtream Codes Giriş")
        AlertDialog.Builder(this)
            .setTitle("Liste Ekle")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showQrPairingDialog()
                    1 -> showM3uDialog()
                    else -> showXtreamDialog()
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showRemoteQuickMenuDialog() {
        val fullscreenLabel = if (isPlayerFullscreen) "Normal Ekrana Dön (Küçült)" else "Player'ı Tam Ekran Yap (Büyüt)"
        val prevLabel = previousChannel?.let { "Son Kanala Dön (${it.name})" } ?: "Son Kanala Dön"
        val favFilterLabel = if (onlyFavorites) "Kategorilere Dön (Favori filtresi açık)" else "Sadece Favorileri Göster"
        val active = currentChannel
        val favLabel = if (active == null) {
            "Favori İşlemi (Yayın seçili değil)"
        } else if (active.isFavorite || favorites.contains(active.streamUrl)) {
            "Favorilerden Çıkar (${active.name})"
        } else {
            "Favorilere Ekle (${active.name})"
        }

        val options = arrayOf(
            fullscreenLabel,
            "QR Kod ile Telefondan Liste Gönder",
            "Player Ayarları (Ses / Altyazı / Tampon)",
            prevLabel,
            "İçerik Ara",
            favFilterLabel,
            "Kategori Seç",
            "Liste Ekle (M3U / Xtream)",
            favLabel
        )

        AlertDialog.Builder(this)
            .setTitle("Kumanda Hızlı Menü")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        if (!isPlayerOpen && currentChannel != null) {
                            playChannel(currentChannel!!)
                        }
                        if (isPlayerOpen) {
                            setPlayerFullscreen(!isPlayerFullscreen)
                        } else {
                            binding.tvCurrentChannel.text = "Önce bir kanal veya yayın başlatın."
                        }
                    }
                    1 -> showQrPairingDialog()
                    2 -> showPlayerSettingsDialog()
                    3 -> {
                        previousChannel?.let { playChannel(it) }
                    }
                    4 -> showSearchDialog()
                    5 -> {
                        onlyFavorites = !onlyFavorites
                        updateTabVisuals()
                        refreshVisibleList()
                    }
                    6 -> showCategoryDialog()
                    7 -> showAddPlaylistDialog()
                    8 -> {
                        val target = currentChannel ?: return@setItems
                        target.isFavorite = !target.isFavorite
                        if (target.isFavorite) {
                            favorites.add(target.streamUrl)
                        } else {
                            favorites.remove(target.streamUrl)
                        }
                        persistSessionState()
                        refreshVisibleList()
                    }
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showCategoryDialog() {
        val groups = getTabSourceList(activeTab)
            .map { it.group }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()

        if (groups.isEmpty()) {
            binding.tvCurrentChannel.text = "Bu bölümde kategori bulunamadı."
            return
        }

        val items = arrayOf("📁 Tüm Kategoriler (Görünümü)", "★ Favorilerim") + groups.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Kategori / Favori Seç")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        activeCategory = null
                        onlyFavorites = false
                    }
                    1 -> {
                        activeCategory = null
                        onlyFavorites = true
                    }
                    else -> {
                        activeCategory = groups[which - 2]
                        onlyFavorites = false
                    }
                }
                updateTabVisuals()
                refreshVisibleList()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("current_stream_url", currentChannel?.streamUrl)
        persistSessionState()
    }

    private fun persistSessionState() {
        val prefs = getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("high_buffer_mode", highBufferMode)
            .putInt("resize_mode_index", resizeModeIndex)
            .putStringSet("favorites", favorites.toSet())
            .putStringSet("watched_episodes", watchedEpisodes.toSet())
            .putString("current_stream_url", currentChannel?.streamUrl)
            .apply()
    }

    private fun markEpisodeWatched(episodeUrl: String, watched: Boolean = true) {
        if (episodeUrl.isBlank()) return
        if (watched) watchedEpisodes.add(episodeUrl) else watchedEpisodes.remove(episodeUrl)
        persistSessionState()
    }

    private fun initExoPlayerOnly() {
        try {
            val renderersFactory = DefaultRenderersFactory(this)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
                .setEnableDecoderFallback(true)

            val httpFactory = DefaultHttpDataSource.Factory()
                .setUserAgent("IPTVProPlayer/1.0 (Android TV)")
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(25_000)

            val loadControl = if (highBufferMode) {
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        30_000,
                        90_000,
                        3_500,
                        6_000
                    )
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build()
            } else {
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        15_000,
                        50_000,
                        2_500,
                        5_000
                    )
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build()
            }

            exoPlayer = ExoPlayer.Builder(this, renderersFactory)
                .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
                .setLoadControl(loadControl)
                .build()
                .also { exo ->
                    binding.playerView.player = exo
                    binding.playerView.resizeMode = resizeModes[resizeModeIndex].first
                    binding.playerView.keepScreenOn = true
                    exo.addListener(object : Player.Listener {
                        override fun onVideoSizeChanged(videoSize: VideoSize) {
                            currentVideoWidth = videoSize.width
                            currentVideoHeight = videoSize.height
                            updateOsdStreamStats()
                        }

                        override fun onTracksChanged(tracks: Tracks) {
                            val target = currentChannel
                            if (!useVlc && target != null && vlcManager != null && hasUnsupportedAudioOrVideoTrack(tracks)) {
                                exo.stop()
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
                                Player.STATE_BUFFERING -> {
                                    currentChannel?.let {
                                        binding.tvCurrentChannel.text = "Tamponlanıyor: ${it.name}..."
                                    }
                                    startBufferingWatchdog()
                                }
                                Player.STATE_READY -> {
                                    stopBufferingWatchdog()
                                    reconnectAttempts = 0
                                    updateOsdControlsState()
                                    updateOsdStreamStats()
                                    updateTimelineUi()
                                    currentChannel?.let { ch ->
                                        markEpisodeWatched(ch.streamUrl, true)
                                        val prefix = if (currentVisibleIndex >= 0) "#${currentVisibleIndex + 1} " else ""
                                        binding.tvCurrentChannel.text = "$prefix${ch.name} (${ch.group})"
                                    }
                                }
                                Player.STATE_ENDED -> {
                                    stopBufferingWatchdog()
                                    scheduleReconnect()
                                }
                                Player.STATE_IDLE -> {
                                    stopBufferingWatchdog()
                                }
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
        } catch (e: Throwable) {
            binding.tvCurrentChannel.text = "ExoPlayer başlatma hatası: ${e.message}"
        }
    }

    private fun initPlayers() {
        initExoPlayerOnly()

        try {
            vlcManager = VlcPlayerManager(this).also { vlc ->
                vlc.attachView(binding.vlcVideoLayout)
            }
            binding.vlcVideoLayout.keepScreenOn = true
        } catch (_: Throwable) {
            vlcManager = null
            useVlc = false
        }
    }

    private fun setupButtons() {
        binding.btnQrPair.setOnClickListener { showQrPairingDialog() }
        binding.btnLoadM3u.setOnClickListener { showM3uDialog() }
        binding.btnLoadXtream.setOnClickListener { showXtreamDialog() }
        binding.btnTabLive.setOnClickListener { switchTab(SectionTab.LIVE) }
        binding.btnTabVod.setOnClickListener { switchTab(SectionTab.VOD) }
        binding.btnTabSeries.setOnClickListener { switchTab(SectionTab.SERIES) }
        binding.btnCategory.setOnClickListener {
            if (activeCategory != null) {
                clearCategoryToOverview()
            } else {
                showCategoryDialog()
            }
        }

        val gestureTouchListener = View.OnTouchListener { _, event ->
            playerGestureDetector.onTouchEvent(event)
            true
        }
        binding.playerView.setOnTouchListener(gestureTouchListener)
        binding.vlcVideoLayout.setOnTouchListener(gestureTouchListener)
        binding.playerOsdOverlay.setOnClickListener {
            setOsdVisible(false)
        }

        binding.btnOsdFullscreen.setOnClickListener {
            setPlayerFullscreen(!isPlayerFullscreen)
        }
        binding.btnOsdClose.setOnClickListener {
            cancelReconnect()
            setPlayerVisible(false)
            focusMenuArea()
        }
        binding.btnOsdPrevChannel.setOnClickListener {
            resetOsdAutoHide()
            if (activeTab == SectionTab.VOD || activeTab == SectionTab.SERIES) {
                seekByMillis(-10_000L)
                showDoubleTapBadge("⏪ -10 sn")
            } else {
                stepChannel(-1)
            }
        }
        binding.btnOsdNextChannel.setOnClickListener {
            resetOsdAutoHide()
            if (activeTab == SectionTab.VOD || activeTab == SectionTab.SERIES) {
                seekByMillis(10_000L)
                showDoubleTapBadge("⏩ +10 sn")
            } else {
                stepChannel(1)
            }
        }
        binding.btnOsdPlayPause.setOnClickListener {
            resetOsdAutoHide()
            togglePlayPause()
            updateOsdControlsState()
        }
        binding.btnOsdTracks.setOnClickListener {
            showAudioSubtitleTrackDialog()
        }
        binding.btnOsdAspect.setOnClickListener {
            applyResizeMode(resizeModeIndex + 1)
        }
        binding.btnOsdEngine.visibility = View.GONE
        binding.btnOsdLock.setOnClickListener {
            setScreenLocked(true)
        }
        binding.btnUnlockScreen.setOnClickListener {
            setScreenLocked(false)
        }
        binding.btnOsdSettings.setOnClickListener {
            showPlayerSettingsDialog()
        }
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
                if (url.isNotEmpty()) {
                    loadM3uFromUrl(url)
                }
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
                val config = XtreamConfig(
                    hostUrl = hostInput.text.toString().trim(),
                    username = userInput.text.toString().trim(),
                    password = passInput.text.toString().trim()
                )
                if (config.hostUrl.isNotEmpty() && config.username.isNotEmpty()) {
                    loadXtreamAllContent(config)
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun loadM3uFromUrl(m3uUrl: String, autoPlayFirst: Boolean = false) {
        getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("last_m3u_url", m3uUrl)
            .remove("xtream_host")
            .remove("xtream_user")
            .remove("xtream_pass")
            .apply()

        binding.tvCurrentChannel.text = "M3U listesi yükleniyor..."
        lifecycleScope.launch {
            try {
                val rawText = withContext(Dispatchers.IO) { URL(m3uUrl).readText() }
                val parsed = withContext(Dispatchers.Default) { M3uParser.parse(rawText) }
                if (parsed.isNotEmpty()) {
                    liveChannels.clear()
                    liveChannels.addAll(parsed)
                    vodItems.clear()
                    seriesItems.clear()
                    syncFavoritesState()
                    switchTab(SectionTab.LIVE)
                    binding.tvCurrentChannel.text = "Canlı kanal sayısı: ${liveChannels.size}"
                    if (autoPlayFirst) {
                        playChannel(liveChannels.first())
                    }
                } else {
                    binding.tvCurrentChannel.text = "M3U listesinde kanal bulunamadı."
                }
            } catch (e: Exception) {
                binding.tvCurrentChannel.text = "M3U yükleme hatası: ${e.message}"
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

                val liveList = liveDeferred.await().getOrDefault(emptyList())
                val vodList = vodDeferred.await().getOrDefault(emptyList())
                val seriesList = seriesDeferred.await().getOrDefault(emptyList())

                liveChannels.clear()
                liveChannels.addAll(liveList)

                vodItems.clear()
                vodItems.addAll(vodList)

                seriesItems.clear()
                seriesItems.addAll(seriesList)

                syncFavoritesState()
                switchTab(SectionTab.LIVE)

                if (autoPlayFirst && liveChannels.isNotEmpty()) {
                    playChannel(liveChannels.first())
                } else {
                    binding.tvCurrentChannel.text =
                        "Canlı: ${liveChannels.size} | Filmler: ${vodItems.size} | Diziler: ${seriesItems.size}"
                }
            } catch (e: Exception) {
                binding.tvCurrentChannel.text = "Xtream bağlantı hatası: ${e.message}"
            }
        }
    }

    private fun startStreamInternal(streamUrl: String) {
        stopAllPlayersCompletely()
        syncPlayerVisibility()

        if (useVlc && vlcManager != null) {
            vlcManager?.play(streamUrl)
        } else {
            val mediaItem = MediaItem.fromUri(streamUrl)
            exoPlayer?.apply {
                setMediaItem(mediaItem)
                prepare()
                playWhenReady = true
            }
        }
    }

    private fun onListItemClicked(item: ChannelItem) {
        if (isBackToCategoriesCard(item)) {
            clearCategoryToOverview()
            return
        }
        if (isCategoryCard(item)) {
            val catName = item.streamUrl.removePrefix(CATEGORY_NAV_PREFIX)
            selectCategory(catName)
            return
        }
        playChannel(item)
    }

    private fun playChannel(
        channel: ChannelItem,
        persistSelection: Boolean = true
    ) {
        if (isNavigationCard(channel)) {
            onListItemClicked(channel)
            return
        }

        if (channel.streamUrl.isBlank()) {
            binding.tvCurrentChannel.text = "Geçersiz akış URL'si: ${channel.name}"
            return
        }

        if (channel.streamUrl.contains("action=get_series_info")) {
            openSeriesEpisodes(channel)
            return
        }

        if (currentChannel != null && currentChannel?.streamUrl != channel.streamUrl) {
            previousChannel = currentChannel
        }

        stopAllPlayersCompletely()
        useVlc = shouldPreferVlcInitially(channel)

        markEpisodeWatched(channel.streamUrl, true)

        currentVideoWidth = 0
        currentVideoHeight = 0
        currentVideoFps = 0f
        currentVideoCodec = ""

        cancelReconnect()
        keepScreenAwake(true)
        setPlayerVisible(true)
        currentChannel = channel
        channelAdapter?.setActiveStreamUrl(channel.streamUrl)
        bottomStripAdapter?.setActiveStreamUrl(channel.streamUrl)
        val playable = playableItemsInCurrentContext()
        val idx = playable.indexOfFirst { it.streamUrl == channel.streamUrl }
        if (idx >= 0) currentVisibleIndex = idx

        if (activeTab == SectionTab.LIVE && !isPlayerFullscreen) {
            setPlayerFullscreen(true)
        } else {
            updateBottomChannelStripVisibilityAndSelection()
        }

        val prefix = if (currentVisibleIndex >= 0) "#${currentVisibleIndex + 1} " else ""
        binding.tvCurrentChannel.text = "Bağlanıyor: $prefix${channel.name} (${channel.group})"
        updateOsdControlsState()
        updateOsdStreamStats()
        updateTimelineUi()

        if (persistSelection) {
            persistSessionState()
        }

        startStreamInternal(channel.streamUrl)
    }

    private fun stepChannel(delta: Int) {
        val list = playableItemsInCurrentContext()
        if (list.isEmpty()) return
        val currentIdx = currentChannel?.let { cur ->
            list.indexOfFirst { it.streamUrl == cur.streamUrl }
        } ?: -1
        val baseIndex = if (currentIdx in list.indices) currentIdx else 0
        val nextIndex = (baseIndex + delta + list.size) % list.size
        currentVisibleIndex = nextIndex
        binding.rvChannels.scrollToPosition(nextIndex)
        binding.rvBottomChannelStrip.scrollToPosition(nextIndex)
        playChannel(list[nextIndex])
    }

    private fun togglePlayPause() {
        if (useVlc) {
            vlcManager?.pause()
        } else {
            exoPlayer?.let { exo ->
                if (exo.isPlaying) exo.pause() else exo.play()
            }
        }
    }

    private fun seekByMillis(deltaMs: Long) {
        if (useVlc) {
            trySeekVlcByMillis(deltaMs)
            return
        }
        exoPlayer?.let { exo ->
            val duration = exo.duration
            val target = if (duration > 0L && duration != C.TIME_UNSET) {
                (exo.currentPosition + deltaMs).coerceIn(0L, duration)
            } else {
                (exo.currentPosition + deltaMs).coerceAtLeast(0L)
            }
            exo.seekTo(target)
            updateTimelineUi()
        }
    }

    private fun appendDigitKey(digit: Int) {
        if (playableItemsInCurrentContext().isEmpty()) return
        if (numberInputBuffer.length >= 4) {
            numberInputBuffer.clear()
        }
        numberInputBuffer.append(digit)
        binding.tvCurrentChannel.text = "Kanal Numarası: $numberInputBuffer"
        numberInputHandler.removeCallbacks(submitNumberRunnable)
        numberInputHandler.postDelayed(submitNumberRunnable, 1100L)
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

                    val root = JSONObject(jsonStr)
                    val episodesObj = root.optJSONObject("episodes") ?: JSONObject()
                    val map = sortedMapOf<Int, MutableList<EpisodeOption>>()

                    val seasonKeys = episodesObj.keys()
                    while (seasonKeys.hasNext()) {
                        val seasonKey = seasonKeys.next()
                        val epArray = episodesObj.optJSONArray(seasonKey) ?: continue
                        val seasonNum = seasonKey.filter { it.isDigit() }.toIntOrNull() ?: 9999

                        for (i in 0 until epArray.length()) {
                            val epObj = epArray.optJSONObject(i) ?: continue
                            val epId = epObj.optString("id", "").trim()
                            if (epId.isEmpty()) continue
                            val ext = epObj.optString("container_extension", "mp4").ifBlank { "mp4" }
                            val epNum = epObj.optString("episode_num", "")
                                .filter { it.isDigit() }
                                .toIntOrNull() ?: (i + 1)
                            val rawTitle = epObj.optString("title", "").trim()
                            val cleanTitle = if (rawTitle.isNotEmpty()) {
                                "$epNum. Bölüm - $rawTitle"
                            } else {
                                "$epNum. Bölüm"
                            }
                            val epUrl = "$host/series/$user/$pass/$epId.$ext"
                            map.getOrPut(seasonNum) { mutableListOf() }
                                .add(EpisodeOption(seasonNum, epNum, cleanTitle, epUrl))
                        }
                    }

                    map.values.forEach { epList ->
                        epList.sortBy { it.episodeNumber }
                    }
                    map
                }

                if (groupedBySeason.isEmpty()) {
                    binding.tvCurrentChannel.text = "Bu dizi için sezon veya bölüm bulunamadı."
                    return@launch
                }

                val seasonNumbers = groupedBySeason.keys.toList()
                val seasonLabels = seasonNumbers.map { sNum ->
                    val list = groupedBySeason[sNum].orEmpty()
                    val watchedCount = list.count { watchedEpisodes.contains(it.streamUrl) }
                    val base = if (sNum == 9999) "Diğer Bölümler (${list.size})" else "$sNum. Sezon (${list.size} Bölüm)"
                    "$base  [$watchedCount/${list.size} İzlenen]"
                }.toTypedArray()

                AlertDialog.Builder(this@MainActivity)
                    .setTitle("${seriesItem.name} — Sezon Seç")
                    .setItems(seasonLabels) { _, seasonIdx ->
                        val chosenSeason = seasonNumbers[seasonIdx]
                        val seasonEpisodes = groupedBySeason[chosenSeason].orEmpty()
                        val episodeLabels = seasonEpisodes.map { ep ->
                            val isWatched = watchedEpisodes.contains(ep.streamUrl)
                            if (isWatched) "✓ [İzlendi] ${ep.title}" else "○ ${ep.title}"
                        }.toTypedArray()
                        val seasonTitle = if (chosenSeason == 9999) "Diğer" else "$chosenSeason. Sezon"

                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("${seriesItem.name} — $seasonTitle")
                            .setItems(episodeLabels) { _, epIdx ->
                                val chosen = seasonEpisodes[epIdx]
                                val alreadyWatched = watchedEpisodes.contains(chosen.streamUrl)
                                AlertDialog.Builder(this@MainActivity)
                                    .setTitle(chosen.title)
                                    .setMessage(
                                        if (alreadyWatched) {
                                            "Bu bölüm izlendi olarak işaretli."
                                        } else {
                                            "Bu bölümü izlemek istiyor musunuz?"
                                        }
                                    )
                                    .setPositiveButton("İzle") { _, _ ->
                                        markEpisodeWatched(chosen.streamUrl, true)
                                        playChannel(
                                            ChannelItem(
                                                name = "${seriesItem.name} • $seasonTitle • ${chosen.title}",
                                                streamUrl = chosen.streamUrl,
                                                group = seriesItem.group,
                                                posterUrl = seriesItem.posterUrl
                                            )
                                        )
                                    }
                                    .setNeutralButton(
                                        if (alreadyWatched) "İzlenmedi Yap" else "İzlendi İşaretle"
                                    ) { _, _ ->
                                        markEpisodeWatched(chosen.streamUrl, !alreadyWatched)
                                        binding.tvCurrentChannel.text = if (!alreadyWatched) {
                                            "İzlendi işaretlendi: ${chosen.title}"
                                        } else {
                                            "İzlenmedi işaretlendi: ${chosen.title}"
                                        }
                                    }
                                    .setNegativeButton("İptal", null)
                                    .show()
                            }
                            .setNegativeButton("Geri", null)
                            .show()
                    }
                    .setNegativeButton("Kapat", null)
                    .show()
            } catch (e: Exception) {
                binding.tvCurrentChannel.text = "Dizi bölümleri hatası: ${e.message}"
            }
        }
    }

    private fun setupChannelList() {
        binding.rvChannels.isFocusable = true
        binding.rvChannels.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        binding.rvChannels.layoutManager = LinearLayoutManager(this)
        channelAdapter = ChannelAdapter(
            items = visibleChannels,
            onClick = { item -> onListItemClicked(item) },
            onFavoriteToggle = { item ->
                if (isNavigationCard(item)) return@ChannelAdapter
                item.isFavorite = !item.isFavorite
                if (item.isFavorite) {
                    favorites.add(item.streamUrl)
                } else {
                    favorites.remove(item.streamUrl)
                }
                persistSessionState()
            }
        ).also { adapter ->
            adapter.setActiveStreamUrl(currentChannel?.streamUrl)
            binding.rvChannels.adapter = adapter
        }
    }

    private fun setupBottomChannelStrip() {
        binding.rvBottomChannelStrip.isFocusable = true
        binding.rvBottomChannelStrip.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        binding.rvBottomChannelStrip.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        bottomStripAdapter = BottomChannelStripAdapter(
            items = visibleChannels,
            onChannelSelected = { channel, position ->
                if (isNavigationCard(channel)) {
                    onListItemClicked(channel)
                    return@BottomChannelStripAdapter
                }
                currentVisibleIndex = position
                isStripInteracting = false
                resetOsdAutoHide()
                playChannel(channel)
            }
        ).also { adapter ->
            adapter.setActiveStreamUrl(currentChannel?.streamUrl)
            binding.rvBottomChannelStrip.adapter = adapter
        }

        binding.rvBottomChannelStrip.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    isStripInteracting = true
                    reconnectHandler.removeCallbacks(hideOsdRunnable)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isStripInteracting = false
                    resetOsdAutoHide()
                }
            }
            false
        }

        binding.rvBottomChannelStrip.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING || newState == RecyclerView.SCROLL_STATE_SETTLING) {
                    isStripInteracting = true
                    reconnectHandler.removeCallbacks(hideOsdRunnable)
                } else {
                    isStripInteracting = false
                    resetOsdAutoHide()
                }
            }

            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dx != 0 || dy != 0) {
                    resetOsdAutoHide()
                }
            }
        })
    }

    private fun saveXtreamPrefs(config: XtreamConfig) {
        getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("xtream_host", config.hostUrl)
            .putString("xtream_user", config.username)
            .putString("xtream_pass", config.password)
            .remove("last_m3u_url")
            .apply()
    }

    private fun syncFavoritesState() {
        (liveChannels + vodItems + seriesItems).forEach { ch ->
            ch.isFavorite = ch.isFavorite || favorites.contains(ch.streamUrl)
            if (ch.isFavorite) {
                favorites.add(ch.streamUrl)
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) {
            appendDigitKey(keyCode - KeyEvent.KEYCODE_0)
            return true
        }
        if (keyCode in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9) {
            appendDigitKey(keyCode - KeyEvent.KEYCODE_NUMPAD_0)
            return true
        }

        return when (keyCode) {
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_SETTINGS -> {
                showRemoteQuickMenuDialog()
                true
            }
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (activeTab == SectionTab.VOD || activeTab == SectionTab.SERIES) {
                    seekByMillis(10_000L)
                    showDoubleTapBadge("⏩ +10 sn")
                } else {
                    stepChannel(1)
                }
                true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (activeTab == SectionTab.VOD || activeTab == SectionTab.SERIES) {
                    seekByMillis(-10_000L)
                    showDoubleTapBadge("⏪ -10 sn")
                } else {
                    stepChannel(-1)
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (isPlayerOpen && !binding.rvChannels.hasFocus() && !binding.rvBottomChannelStrip.hasFocus() && currentFocus !is android.widget.Button) {
                    if (activeTab == SectionTab.VOD || activeTab == SectionTab.SERIES) {
                        seekByMillis(10_000L)
                        showDoubleTapBadge("⏩ +10 sn")
                    } else {
                        stepChannel(1)
                    }
                    true
                } else {
                    super.onKeyDown(keyCode, event)
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (isPlayerOpen && !binding.rvChannels.hasFocus() && !binding.rvBottomChannelStrip.hasFocus() && currentFocus !is android.widget.Button) {
                    if (activeTab == SectionTab.VOD || activeTab == SectionTab.SERIES) {
                        seekByMillis(-10_000L)
                        showDoubleTapBadge("⏪ -10 sn")
                    } else {
                        stepChannel(-1)
                    }
                    true
                } else {
                    super.onKeyDown(keyCode, event)
                }
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                togglePlayPause()
                updateOsdControlsState()
                true
            }
            KeyEvent.KEYCODE_MEDIA_STOP -> {
                cancelReconnect()
                setPlayerVisible(false)
                true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                seekByMillis(10_000L)
                showDoubleTapBadge("⏩ +10 sn")
                true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                seekByMillis(-10_000L)
                showDoubleTapBadge("⏪ -10 sn")
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (binding.rvChannels.hasFocus() || binding.rvBottomChannelStrip.hasFocus() || currentFocus is android.widget.Button) {
                    super.onKeyDown(keyCode, event)
                } else {
                    if (isPlayerOpen && !isOsdVisible && !isScreenLocked) {
                        setOsdVisible(true)
                        if (binding.rvBottomChannelStrip.visibility == View.VISIBLE) {
                            binding.rvBottomChannelStrip.requestFocus()
                        } else {
                            binding.btnOsdPlayPause.requestFocus()
                        }
                    } else {
                        togglePlayPause()
                        updateOsdControlsState()
                    }
                    true
                }
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onStop() {
        super.onStop()
        isStripInteracting = false
        cancelReconnect()
        reconnectHandler.removeCallbacks(hideOsdRunnable)
        reconnectHandler.removeCallbacks(hideDoubleTapFeedbackRunnable)
        reconnectHandler.removeCallbacks(statsRefreshRunnable)
        numberInputHandler.removeCallbacks(submitNumberRunnable)
        persistSessionState()
        stopAllPlayersCompletely()
    }

    override fun onDestroy() {
        super.onDestroy()
        localPlaylistServer?.stop()
        localPlaylistServer = null
        cancelReconnect()
        reconnectHandler.removeCallbacks(hideOsdRunnable)
        reconnectHandler.removeCallbacks(hideDoubleTapFeedbackRunnable)
        reconnectHandler.removeCallbacks(statsRefreshRunnable)
        numberInputHandler.removeCallbacks(submitNumberRunnable)
        keepScreenAwake(false)
        exoPlayer?.release()
        exoPlayer = null
        vlcManager?.release()
        vlcManager = null
    }
}
