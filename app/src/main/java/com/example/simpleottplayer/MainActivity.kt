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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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
    var isFavorite: Boolean = false
)

data class EpisodeOption(
    val title: String,
    val streamUrl: String
)

class MainActivity : AppCompatActivity() {

    private enum class SectionTab {
        LIVE, VOD, SERIES
    }

    private lateinit var binding: ActivityMainBinding
    private var exoPlayer: ExoPlayer? = null
    private var vlcManager: VlcPlayerManager? = null
    private var useVlc = false

    private val favorites = mutableSetOf<String>()
    private var currentChannel: ChannelItem? = null
    private var currentVisibleIndex: Int = -1

    private var activeTab = SectionTab.LIVE
    private var activeCategory: String? = null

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

            keepScreenAwake(true)
            setupButtons()
            setupChannelList()
            setupBackNavigation()
            initPlayers()
            applyOrientationLayout(resources.configuration.orientation)
            switchTab(SectionTab.LIVE)
            binding.tvCurrentChannel.text = "Uygulama hazır — '+ Liste' ile M3U veya Xtream ekleyin"

            restoreSavedSession(savedInstanceState)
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

    private fun focusMenuArea() {
        binding.rvChannels.post {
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
                if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
                    binding.modeTabs.visibility == View.GONE
                ) {
                    showMenusOverlayInLandscape(true)
                    binding.btnTabLive.requestFocus()
                    return
                }

                if (activeCategory != null) {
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

    private fun showMenusOverlayInLandscape(show: Boolean) {
        val vis = if (show) View.VISIBLE else View.GONE
        binding.topBar.visibility = vis
        binding.infoCard.visibility = vis
        binding.modeTabs.visibility = vis
        binding.rvChannels.visibility = vis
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
        applyOrientationLayout(newConfig.orientation)
        focusMenuArea()
    }

    private fun applyOrientationLayout(orientation: Int) {
        val isLandscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        if (isLandscape) {
            binding.topBar.visibility = View.GONE
            binding.infoCard.visibility = View.GONE
            binding.modeTabs.visibility = View.GONE
            binding.rvChannels.visibility = View.GONE
            binding.playerContainer.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        } else {
            binding.topBar.visibility = View.VISIBLE
            binding.infoCard.visibility = View.VISIBLE
            binding.modeTabs.visibility = View.VISIBLE
            binding.rvChannels.visibility = View.VISIBLE
            val heightPx = (220 * resources.displayMetrics.density).toInt()
            binding.playerContainer.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                heightPx
            )
        }
    }

    private fun restoreSavedSession(savedInstanceState: Bundle?) {
        try {
            val prefs = getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE)
            useVlc = prefs.getBoolean("use_vlc", false)
            if (useVlc && vlcManager == null) {
                useVlc = false
            }
            syncPlayerVisibility()

            val savedFavs = prefs.getStringSet("favorites", emptySet()).orEmpty()
            favorites.clear()
            favorites.addAll(savedFavs)

            val savedStreamUrl = savedInstanceState?.getString("current_stream_url")
                ?: prefs.getString("current_stream_url", null)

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
                    preferredStreamUrl = savedStreamUrl
                )
            } else if (!lastM3uUrl.isNullOrBlank()) {
                loadM3uFromUrl(lastM3uUrl, preferredStreamUrl = savedStreamUrl)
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
            btn.setBackgroundResource(if (selected) R.drawable.bg_tab_active else R.drawable.bg_tab_idle)
            btn.setTextColor(if (selected) Color.WHITE else Color.parseColor("#8B949E"))
            btn.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        }

        val catSelected = activeCategory != null
        binding.btnCategory.setBackgroundResource(if (catSelected) R.drawable.bg_tab_active else R.drawable.bg_tab_idle)
        binding.btnCategory.setTextColor(if (catSelected) Color.WHITE else Color.parseColor("#C9D1D9"))
        binding.btnCategory.text = activeCategory?.let { "Kat: $it" } ?: "Kategori"

        val tabLabel = when (activeTab) {
            SectionTab.LIVE -> "Canlı TV (${liveChannels.size})"
            SectionTab.VOD -> "Filmler (${vodItems.size})"
            SectionTab.SERIES -> "Diziler (${seriesItems.size})"
        }
        val catLabel = activeCategory ?: "Tümü"
        binding.tvActiveSection.text = "Bölüm: $tabLabel  |  Kategori: $catLabel"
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
        }
        updateTabVisuals()
        refreshVisibleList()
    }

    private fun refreshVisibleList() {
        val sourceList = getTabSourceList(activeTab)
        visibleChannels.clear()
        visibleChannels.addAll(
            sourceList.filter { ch ->
                activeCategory == null || ch.group == activeCategory
            }
        )
        currentVisibleIndex = currentChannel?.let { cur ->
            visibleChannels.indexOfFirst { it.streamUrl == cur.streamUrl }
        } ?: -1
        binding.rvChannels.adapter?.notifyDataSetChanged()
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
        val playerLabel = if (useVlc) "Player Değiştir (Şu an: VLC -> Exo)" else "Player Değiştir (Şu an: Exo -> VLC)"
        val active = currentChannel
        val favLabel = if (active == null) {
            "Favori İşlemi (Yayın seçili değil)"
        } else if (active.isFavorite || favorites.contains(active.streamUrl)) {
            "Favorilerden Çıkar (${active.name})"
        } else {
            "Favorilere Ekle (${active.name})"
        }

        val options = arrayOf(
            "Liste Ekle (M3U / Xtream)",
            "Kategori Seç",
            playerLabel,
            favLabel
        )

        AlertDialog.Builder(this)
            .setTitle("Kumanda Hızlı Menü")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showAddPlaylistDialog()
                    1 -> showCategoryDialog()
                    2 -> {
                        if (!useVlc && vlcManager == null) {
                            binding.tvCurrentChannel.text = "VLC başlatılamadı; ExoPlayer aktif."
                            return@setItems
                        }
                        useVlc = !useVlc
                        syncPlayerVisibility()
                        persistSessionState()
                        currentChannel?.let { playChannel(it, persistSelection = false) }
                    }
                    3 -> {
                        val target = currentChannel ?: return@setItems
                        target.isFavorite = !target.isFavorite
                        if (target.isFavorite) {
                            favorites.add(target.streamUrl)
                        } else {
                            favorites.remove(target.streamUrl)
                        }
                        persistSessionState()
                        binding.rvChannels.adapter?.notifyDataSetChanged()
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

        val items = arrayOf("Tüm Kategoriler") + groups.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Kategori Seç")
            .setItems(items) { _, which ->
                activeCategory = if (which == 0) null else groups[which - 1]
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
            .putStringSet("favorites", favorites.toSet())
            .putString("current_stream_url", currentChannel?.streamUrl)
            .apply()
    }

    private fun initPlayers() {
        try {
            val httpFactory = DefaultHttpDataSource.Factory()
                .setUserAgent("IPTVProPlayer/1.0 (Android TV)")
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(12_000)
                .setReadTimeoutMs(15_000)

            exoPlayer = ExoPlayer.Builder(this)
                .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
                .build()
                .also { exo ->
                    binding.playerView.player = exo
                    binding.playerView.keepScreenOn = true
                    exo.addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            when (playbackState) {
                                Player.STATE_BUFFERING -> {
                                    currentChannel?.let {
                                        binding.tvCurrentChannel.text = "Bağlanıyor: ${it.name}..."
                                    }
                                }
                                Player.STATE_READY -> {
                                    currentChannel?.let {
                                        val prefix = if (currentVisibleIndex >= 0) "#${currentVisibleIndex + 1} " else ""
                                        binding.tvCurrentChannel.text = "$prefix${it.name} (${it.group})"
                                    }
                                }
                                Player.STATE_ENDED -> {
                                    currentChannel?.let {
                                        binding.tvCurrentChannel.text = "Yayın sona erdi: ${it.name}"
                                    }
                                }
                                Player.STATE_IDLE -> Unit
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            val ch = currentChannel
                            val namePart = ch?.name ?: "Yayın"
                            binding.tvCurrentChannel.text =
                                "Oynatma hatası ($namePart): ${error.errorCodeName}"
                        }
                    })
                }
        } catch (e: Throwable) {
            binding.tvCurrentChannel.text = "ExoPlayer başlatma hatası: ${e.message}"
        }

        try {
            vlcManager = VlcPlayerManager(this).also { vlc ->
                vlc.attachView(binding.vlcVideoLayout)
            }
            binding.vlcVideoLayout.keepScreenOn = true
        } catch (_: Throwable) {
            vlcManager = null
            useVlc = false
            syncPlayerVisibility()
        }
    }

    private fun setupButtons() {
        binding.btnAddPlaylist.setOnClickListener { showAddPlaylistDialog() }
        binding.btnTabLive.setOnClickListener { switchTab(SectionTab.LIVE) }
        binding.btnTabVod.setOnClickListener { switchTab(SectionTab.VOD) }
        binding.btnTabSeries.setOnClickListener { switchTab(SectionTab.SERIES) }
        binding.btnCategory.setOnClickListener { showCategoryDialog() }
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

    private fun loadM3uFromUrl(m3uUrl: String, preferredStreamUrl: String? = null) {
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
                    val target = liveChannels.firstOrNull { it.streamUrl == preferredStreamUrl } ?: liveChannels.first()
                    playChannel(target)
                } else {
                    binding.tvCurrentChannel.text = "M3U listesinde kanal bulunamadı."
                }
            } catch (e: Exception) {
                binding.tvCurrentChannel.text = "M3U yükleme hatası: ${e.message}"
            }
        }
    }

    fun loadXtreamAllContent(config: XtreamConfig, preferredStreamUrl: String? = null) {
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

                val targetLive = liveChannels.firstOrNull { it.streamUrl == preferredStreamUrl } ?: liveChannels.firstOrNull()
                targetLive?.let { playChannel(it) }

                if (targetLive == null) {
                    binding.tvCurrentChannel.text =
                        "Canlı: ${liveChannels.size} | Filmler: ${vodItems.size} | Diziler: ${seriesItems.size}"
                }
            } catch (e: Exception) {
                binding.tvCurrentChannel.text = "Xtream bağlantı hatası: ${e.message}"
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

        keepScreenAwake(true)
        syncPlayerVisibility()
        currentChannel = channel
        val idx = visibleChannels.indexOfFirst { it.streamUrl == channel.streamUrl }
        if (idx >= 0) currentVisibleIndex = idx

        val prefix = if (currentVisibleIndex >= 0) "#${currentVisibleIndex + 1} " else ""
        binding.tvCurrentChannel.text = "Bağlanıyor: $prefix${channel.name} (${channel.group})"
        if (persistSelection) {
            persistSessionState()
        }

        if (useVlc && vlcManager != null) {
            exoPlayer?.stop()
            vlcManager?.play(channel.streamUrl)
        } else {
            vlcManager?.pause()
            val mediaItem = MediaItem.fromUri(channel.streamUrl)
            exoPlayer?.apply {
                stop()
                clearMediaItems()
                setMediaItem(mediaItem)
                prepare()
                playWhenReady = true
            }
        }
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
        binding.tvCurrentChannel.text = "Bölümler yükleniyor: ${seriesItem.name}"
        lifecycleScope.launch {
            try {
                val episodes = withContext(Dispatchers.IO) {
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
                    val result = mutableListOf<EpisodeOption>()

                    val seasonKeys = episodesObj.keys()
                    while (seasonKeys.hasNext()) {
                        val seasonKey = seasonKeys.next()
                        val epArray = episodesObj.optJSONArray(seasonKey) ?: continue
                        for (i in 0 until epArray.length()) {
                            val epObj = epArray.optJSONObject(i) ?: continue
                            val epId = epObj.optString("id", "").trim()
                            if (epId.isEmpty()) continue
                            val ext = epObj.optString("container_extension", "mp4").ifBlank { "mp4" }
                            val epTitle = epObj.optString("title", "Bölüm ${i + 1}").ifBlank { "Bölüm ${i + 1}" }
                            val epUrl = "$host/series/$user/$pass/$epId.$ext"
                            result.add(EpisodeOption("S$seasonKey - $epTitle", epUrl))
                        }
                    }
                    result
                }

                if (episodes.isEmpty()) {
                    binding.tvCurrentChannel.text = "Bu dizi için bölüm bulunamadı."
                    return@launch
                }

                val labels = episodes.map { it.title }.toTypedArray()
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(seriesItem.name)
                    .setItems(labels) { _, which ->
                        val chosen = episodes[which]
                        playChannel(
                            ChannelItem(
                                name = "${seriesItem.name} (${chosen.title})",
                                streamUrl = chosen.streamUrl,
                                group = seriesItem.group
                            )
                        )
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
        binding.rvChannels.adapter = ChannelAdapter(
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
        )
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
                if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
                    binding.modeTabs.visibility == View.GONE
                ) {
                    showMenusOverlayInLandscape(true)
                    binding.btnTabLive.requestFocus()
                } else {
                    showRemoteQuickMenuDialog()
                }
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
                exoPlayer?.stop()
                vlcManager?.pause()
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
        numberInputHandler.removeCallbacks(submitNumberRunnable)
        persistSessionState()
        exoPlayer?.pause()
        vlcManager?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        numberInputHandler.removeCallbacks(submitNumberRunnable)
        keepScreenAwake(false)
        exoPlayer?.release()
        exoPlayer = null
        vlcManager?.release()
        vlcManager = null
    }
}
