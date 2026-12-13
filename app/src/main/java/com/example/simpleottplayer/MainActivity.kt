package com.example.simpleottplayer

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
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

class MainActivity : AppCompatActivity() {

    private enum class SectionTab {
        LIVE, VOD, SERIES
    }

    private lateinit var binding: ActivityMainBinding
    private var channelAdapter: ChannelAdapter? = null
    private var exoPlayer: ExoPlayer? = null
    private var vlcManager: VlcPlayerManager? = null
    private var useVlc = false

    private var highBufferMode = false
    private var resizeModeIndex = 0
    private val resizeModes = listOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT to "Sığdır (Fit)",
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Doldur / Kırp (Zoom)",
        AspectRatioFrameLayout.RESIZE_MODE_FILL to "Tam Yay (Fill)"
    )

    private var originalPlayerHeight: Int = ViewGroup.LayoutParams.WRAP_CONTENT
    private var isPlayerFullscreen = false

    private val favorites = mutableSetOf<String>()
    private var currentChannel: ChannelItem? = null
    private var currentVisibleIndex: Int = -1
    private var isPlayerOpen = false

    private var reconnectAttempts = 0
    private val maxExoReconnectAttempts = 2
    private val bufferingTimeoutMs = 9_000L
    private val reconnectHandler = Handler(Looper.getMainLooper())

    private val reconnectRunnable = Runnable {
        val target = currentChannel ?: return@Runnable
        if (!isPlayerOpen) return@Runnable

        if (!useVlc && reconnectAttempts >= maxExoReconnectAttempts && vlcManager != null) {
            useVlc = true
            reconnectAttempts = 0
            syncPlayerVisibility()
            binding.tvCurrentChannel.text = "Exo başarısız — VLC'ye geçiliyor: ${target.name}"
            startStreamInternal(target.streamUrl)
            return@Runnable
        }

        reconnectAttempts += 1
        val engineTag = if (useVlc) "VLC" else "Exo"
        binding.tvCurrentChannel.text =
            "Yeniden bağlanılıyor [$engineTag $reconnectAttempts]: ${target.name}"
        startStreamInternal(target.streamUrl)
    }

    private val bufferingWatchdogRunnable = Runnable {
        val exo = exoPlayer ?: return@Runnable
        val target = currentChannel ?: return@Runnable
        if (!isPlayerOpen || useVlc) return@Runnable
        if (exo.playbackState == Player.STATE_BUFFERING) {
            binding.tvCurrentChannel.text = "Tamponlama uzadı, akış yenileniyor: ${target.name}"
            scheduleReconnect()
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
        val targetIndex = channelNumber - 1
        if (targetIndex in visibleChannels.indices) {
            currentVisibleIndex = targetIndex
            binding.rvChannels.scrollToPosition(targetIndex)
            playChannel(visibleChannels[targetIndex])
        } else {
            binding.tvCurrentChannel.text = "Kanal #$channelNumber bulunamadı"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            binding = ActivityMainBinding.inflate(layoutInflater)
            setContentView(binding.root)

            originalPlayerHeight = binding.playerContainer.layoutParams.height
            keepScreenAwake(true)
            setupButtons()
            setupChannelList()
            setupBackNavigation()
            initPlayers()
            setPlayerVisible(false)
            switchTab(SectionTab.LIVE)
            binding.tvCurrentChannel.text = "Uygulama hazır — '+ Liste' ile M3U veya Xtream ekleyin"

            restoreSavedSession()
            focusMenuArea()
        } catch (e: Throwable) {
            setContentView(
                android.widget.TextView(this).apply {
                    setBackgroundColor(Color.BLACK)
                    setTextColor(Color.WHITE)
                    setPadding(32, 32, 32, 32)
                    textSize = 14f
                    text = "Başlatma hatası:\n${e.javaClass.simpleName}: ${e.message}"
                }
            )
        }
    }

    private fun setPlayerFullscreen(fullscreen: Boolean) {
        if (!isPlayerOpen && fullscreen) return
        isPlayerFullscreen = fullscreen

        val chromeVisibility = if (fullscreen) View.GONE else View.VISIBLE
        binding.btnAddPlaylist.visibility = chromeVisibility
        binding.tvActiveSection.visibility = chromeVisibility
        binding.btnTabLive.visibility = chromeVisibility
        binding.btnTabVod.visibility = chromeVisibility
        binding.btnTabSeries.visibility = chromeVisibility
        binding.btnCategory.visibility = chromeVisibility
        binding.rvChannels.visibility = chromeVisibility

        val lp = binding.playerContainer.layoutParams
        lp.height = if (fullscreen) {
            ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            originalPlayerHeight
        }
        binding.playerContainer.layoutParams = lp
        binding.playerContainer.requestLayout()

        val stateText = if (fullscreen) "Tam Ekran Açıldı (Menü: Ayarlar | Geri: Küçült)" else "Normal Ekran"
        binding.tvCurrentChannel.text = stateText
    }

    private fun applyResizeMode(index: Int) {
        resizeModeIndex = (index + resizeModes.size) % resizeModes.size
        val (mode, label) = resizeModes[resizeModeIndex]
        binding.playerView.resizeMode = mode
        persistSessionState()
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
        val engineStatus = if (useVlc) "VLC Player" else "ExoPlayer"
        val bufferStatus = if (highBufferMode) "Yüksek (30s/90s)" else "Dengeli (15s/50s)"
        val ratioStatus = resizeModes[resizeModeIndex].second
        val screenStatus = if (isPlayerFullscreen) "Tam Ekran (Küçült)" else "Normal Ekran (Büyüt)"

        val options = arrayOf(
            "Ekran Modu: $screenStatus",
            "Oynatıcı Motoru: Şu an $engineStatus (Değiştir)",
            "Tampon Süresi: Şu an $bufferStatus (Değiştir)",
            "Görüntü Oranı: Şu an $ratioStatus (Değiştir)",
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
                    1 -> {
                        if (!useVlc && vlcManager == null) {
                            binding.tvCurrentChannel.text = "VLC başlatılamadı; ExoPlayer aktif."
                            return@setItems
                        }
                        useVlc = !useVlc
                        persistSessionState()
                        syncPlayerVisibility()
                        currentChannel?.let {
                            if (isPlayerOpen) {
                                playChannel(it, persistSelection = false)
                            } else {
                                binding.tvCurrentChannel.text =
                                    "Oynatıcı: ${if (useVlc) "VLC Player" else "ExoPlayer"}"
                            }
                        }
                    }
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
                    3 -> {
                        applyResizeMode(resizeModeIndex + 1)
                    }
                    4 -> {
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
        if (currentChannel == null || !isPlayerOpen) return

        if (useVlc) {
            if (reconnectAttempts >= 1) {
                val ch = currentChannel
                binding.tvCurrentChannel.text =
                    "Bağlantı koptu (${ch?.name ?: "Yayın"}) — Tekrar seçin"
                return
            }
        } else if (reconnectAttempts >= maxExoReconnectAttempts && vlcManager == null) {
            val ch = currentChannel
            binding.tvCurrentChannel.text =
                "Bağlantı koptu (${ch?.name ?: "Yayın"}) — Tekrar seçin"
            return
        }

        reconnectHandler.removeCallbacks(reconnectRunnable)
        reconnectHandler.postDelayed(reconnectRunnable, 1500L)
    }

    private fun cancelReconnect() {
        stopBufferingWatchdog()
        reconnectHandler.removeCallbacks(reconnectRunnable)
        reconnectAttempts = 0
    }

    private fun setPlayerVisible(visible: Boolean) {
        isPlayerOpen = visible
        binding.playerContainer.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible) {
            syncPlayerVisibility()
        } else {
            if (isPlayerFullscreen) {
                setPlayerFullscreen(false)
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

            if (stuckInPlayer && event.keyCode in listOf(
                    KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_DPAD_RIGHT
                )
            ) {
                focusMenuArea()
                return true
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
                binding.btnTabLive.requestFocus()
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isPlayerFullscreen) {
                    setPlayerFullscreen(false)
                    focusMenuArea()
                    return
                }

                if (isPlayerOpen) {
                    cancelReconnect()
                    exoPlayer?.stop()
                    vlcManager?.pause()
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
                    binding.btnCategory.requestFocus()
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
    }

    private fun restoreSavedSession() {
        try {
            val prefs = getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE)
            useVlc = prefs.getBoolean("use_vlc", false)
            if (useVlc && vlcManager == null) {
                useVlc = false
            }

            highBufferMode = prefs.getBoolean("high_buffer_mode", false)
            resizeModeIndex = prefs.getInt("resize_mode_index", 0).coerceIn(0, resizeModes.lastIndex)
            binding.playerView.resizeMode = resizeModes[resizeModeIndex].first
            if (highBufferMode) {
                rebuildExoPlayerWithCurrentSettings()
            }

            val savedFavs = prefs.getStringSet("favorites", emptySet()).orEmpty()
            favorites.clear()
            favorites.addAll(savedFavs)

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
            else -> "Kategori"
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
        }.ifEmpty { listOf("Tümü") }.joinToString(" • ")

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
    }

    private fun refreshVisibleList() {
        val sourceList = getTabSourceList(activeTab)
        val q = searchQuery.trim()
        visibleChannels.clear()
        visibleChannels.addAll(
            sourceList.filter { ch ->
                val catMatch = activeCategory == null || ch.group == activeCategory
                val favMatch = !onlyFavorites || ch.isFavorite || favorites.contains(ch.streamUrl)
                val queryMatch = q.isEmpty() ||
                    ch.name.contains(q, ignoreCase = true) ||
                    ch.group.contains(q, ignoreCase = true)
                catMatch && favMatch && queryMatch
            }
        )
        currentVisibleIndex = currentChannel?.let { cur ->
            visibleChannels.indexOfFirst { it.streamUrl == cur.streamUrl }
        } ?: -1
        channelAdapter?.setActiveStreamUrl(currentChannel?.streamUrl)
        channelAdapter?.notifyDataSetChanged()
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
                    "\"$searchQuery\" için ${visibleChannels.size} sonuç bulundu"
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
        val options = arrayOf("M3U / M3U8 URL Ekle", "Xtream Codes Giriş")
        AlertDialog.Builder(this)
            .setTitle("Liste Ekle")
            .setItems(options) { _, which ->
                if (which == 0) showM3uDialog() else showXtreamDialog()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showRemoteQuickMenuDialog() {
        val fullscreenLabel = if (isPlayerFullscreen) "Normal Ekrana Dön (Küçült)" else "Player'ı Tam Ekran Yap (Büyüt)"
        val playerLabel = if (useVlc) "Player Değiştir (Şu an: VLC -> Exo)" else "Player Değiştir (Şu an: Exo -> VLC)"
        val favFilterLabel = if (onlyFavorites) "Tüm Kanalları Göster (Favori filtresi açık)" else "Sadece Favorileri Göster"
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
            "Player Ayarları (Motor / Tampon / Oran)",
            "İçerik Ara",
            favFilterLabel,
            "Kategori Seç",
            "Liste Ekle (M3U / Xtream)",
            playerLabel,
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
                    1 -> showPlayerSettingsDialog()
                    2 -> showSearchDialog()
                    3 -> {
                        onlyFavorites = !onlyFavorites
                        updateTabVisuals()
                        refreshVisibleList()
                    }
                    4 -> showCategoryDialog()
                    5 -> showAddPlaylistDialog()
                    6 -> {
                        if (!useVlc && vlcManager == null) {
                            binding.tvCurrentChannel.text = "VLC başlatılamadı; ExoPlayer aktif."
                            return@setItems
                        }
                        useVlc = !useVlc
                        persistSessionState()
                        if (isPlayerOpen) {
                            currentChannel?.let { playChannel(it, persistSelection = false) }
                        }
                    }
                    7 -> {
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

        val items = arrayOf("Tüm Kategoriler", "★ Favorilerim") + groups.toTypedArray()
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
            .putBoolean("use_vlc", useVlc)
            .putBoolean("high_buffer_mode", highBufferMode)
            .putInt("resize_mode_index", resizeModeIndex)
            .putStringSet("favorites", favorites.toSet())
            .putString("current_stream_url", currentChannel?.streamUrl)
            .apply()
    }

    private fun initExoPlayerOnly() {
        try {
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

            exoPlayer = ExoPlayer.Builder(this)
                .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
                .setLoadControl(loadControl)
                .build()
                .also { exo ->
                    binding.playerView.player = exo
                    binding.playerView.resizeMode = resizeModes[resizeModeIndex].first
                    binding.playerView.keepScreenOn = true
                    exo.addListener(object : Player.Listener {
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
                                    currentChannel?.let {
                                        val prefix = if (currentVisibleIndex >= 0) "#${currentVisibleIndex + 1} " else ""
                                        val modeSuffix = if (useVlc) " [VLC]" else ""
                                        binding.tvCurrentChannel.text = "$prefix${it.name} (${it.group})$modeSuffix"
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
                            scheduleReconnect()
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
        binding.btnAddPlaylist.setOnClickListener { showAddPlaylistDialog() }
        binding.btnTabLive.setOnClickListener { switchTab(SectionTab.LIVE) }
        binding.btnTabVod.setOnClickListener { switchTab(SectionTab.VOD) }
        binding.btnTabSeries.setOnClickListener { switchTab(SectionTab.SERIES) }
        binding.btnCategory.setOnClickListener { showCategoryDialog() }
        binding.playerView.setOnClickListener {
            if (isPlayerOpen) {
                setPlayerFullscreen(!isPlayerFullscreen)
            }
        }
        binding.vlcVideoLayout.setOnClickListener {
            if (isPlayerOpen) {
                setPlayerFullscreen(!isPlayerFullscreen)
            }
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
        if (useVlc && vlcManager != null) {
            exoPlayer?.stop()
            vlcManager?.play(streamUrl)
        } else {
            vlcManager?.pause()
            val mediaItem = MediaItem.fromUri(streamUrl)
            exoPlayer?.apply {
                stop()
                clearMediaItems()
                setMediaItem(mediaItem)
                prepare()
                playWhenReady = true
            }
        }
    }

    private fun playChannel(channel: ChannelItem, persistSelection: Boolean = true) {
        if (channel.streamUrl.isBlank()) {
            binding.tvCurrentChannel.text = "Geçersiz akış URL'si: ${channel.name}"
            return
        }

        if (channel.streamUrl.contains("action=get_series_info")) {
            openSeriesEpisodes(channel)
            return
        }

        cancelReconnect()
        keepScreenAwake(true)
        setPlayerVisible(true)
        currentChannel = channel
        channelAdapter?.setActiveStreamUrl(channel.streamUrl)
        val idx = visibleChannels.indexOfFirst { it.streamUrl == channel.streamUrl }
        if (idx >= 0) currentVisibleIndex = idx

        val prefix = if (currentVisibleIndex >= 0) "#${currentVisibleIndex + 1} " else ""
        val modeSuffix = if (useVlc) " [VLC]" else ""
        binding.tvCurrentChannel.text = "Bağlanıyor: $prefix${channel.name} (${channel.group})$modeSuffix"
        if (persistSelection) {
            persistSessionState()
        }

        startStreamInternal(channel.streamUrl)
    }

    private fun stepChannel(delta: Int) {
        if (visibleChannels.isEmpty()) return
        val baseIndex = if (currentVisibleIndex in visibleChannels.indices) currentVisibleIndex else 0
        val nextIndex = (baseIndex + delta + visibleChannels.size) % visibleChannels.size
        currentVisibleIndex = nextIndex
        binding.rvChannels.scrollToPosition(nextIndex)
        playChannel(visibleChannels[nextIndex])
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
        if (useVlc) return
        exoPlayer?.let { exo ->
            val target = (exo.currentPosition + deltaMs).coerceAtLeast(0L)
            exo.seekTo(target)
        }
    }

    private fun appendDigitKey(digit: Int) {
        if (visibleChannels.isEmpty()) return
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
                    val count = groupedBySeason[sNum]?.size ?: 0
                    if (sNum == 9999) "Diğer Bölümler ($count)" else "$sNum. Sezon ($count Bölüm)"
                }.toTypedArray()

                AlertDialog.Builder(this@MainActivity)
                    .setTitle("${seriesItem.name} — Sezon Seç")
                    .setItems(seasonLabels) { _, seasonIdx ->
                        val chosenSeason = seasonNumbers[seasonIdx]
                        val seasonEpisodes = groupedBySeason[chosenSeason].orEmpty()
                        val episodeLabels = seasonEpisodes.map { it.title }.toTypedArray()
                        val seasonTitle = if (chosenSeason == 9999) "Diğer" else "$chosenSeason. Sezon"

                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("${seriesItem.name} — $seasonTitle")
                            .setItems(episodeLabels) { _, epIdx ->
                                val chosen = seasonEpisodes[epIdx]
                                playChannel(
                                    ChannelItem(
                                        name = "${seriesItem.name} • $seasonTitle • ${chosen.title}",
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
            onClick = { channel -> playChannel(channel) },
            onFavoriteToggle = { channel ->
                channel.isFavorite = !channel.isFavorite
                if (channel.isFavorite) {
                    favorites.add(channel.streamUrl)
                } else {
                    favorites.remove(channel.streamUrl)
                }
                persistSessionState()
            }
        ).also { adapter ->
            adapter.setActiveStreamUrl(currentChannel?.streamUrl)
            binding.rvChannels.adapter = adapter
        }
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
                stepChannel(1)
                true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                stepChannel(-1)
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!binding.rvChannels.hasFocus() && currentFocus !is android.widget.Button) {
                    stepChannel(1)
                    true
                } else {
                    super.onKeyDown(keyCode, event)
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (!binding.rvChannels.hasFocus() && currentFocus !is android.widget.Button) {
                    stepChannel(-1)
                    true
                } else {
                    super.onKeyDown(keyCode, event)
                }
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                togglePlayPause()
                true
            }
            KeyEvent.KEYCODE_MEDIA_STOP -> {
                cancelReconnect()
                exoPlayer?.stop()
                vlcManager?.pause()
                setPlayerVisible(false)
                true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                seekByMillis(10_000L)
                true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                seekByMillis(-10_000L)
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (binding.rvChannels.hasFocus() || currentFocus is android.widget.Button) {
                    super.onKeyDown(keyCode, event)
                } else {
                    togglePlayPause()
                    true
                }
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onStop() {
        super.onStop()
        cancelReconnect()
        numberInputHandler.removeCallbacks(submitNumberRunnable)
        persistSessionState()
        exoPlayer?.pause()
        vlcManager?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        cancelReconnect()
        numberInputHandler.removeCallbacks(submitNumberRunnable)
        keepScreenAwake(false)
        exoPlayer?.release()
        exoPlayer = null
        vlcManager?.release()
        vlcManager = null
    }
}
