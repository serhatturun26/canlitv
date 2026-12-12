package com.example.simpleottplayer

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.simpleottplayer.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
        LIVE, VOD, SERIES, FAV
    }

    private lateinit var binding: ActivityMainBinding
    private var exoPlayer: ExoPlayer? = null
    private var vlcManager: VlcPlayerManager? = null
    private var useVlc = false
    private var isFullscreen = false

    private lateinit var dvrRecorder: DvrRecorder
    private val favorites = mutableSetOf<String>()
    private var currentChannel: ChannelItem? = null
    private var epgByChannel: Map<String, List<EpgProgram>> = emptyMap()

    private var activeTab = SectionTab.LIVE
    private var activeCategory: String? = null
    private var activeQuery = ""

    private val defaultChannels = listOf(
        ChannelItem(
            name = "Sample HLS Stream 1",
            streamUrl = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
            group = "Canlı TV"
        ),
        ChannelItem(
            name = "Sample HLS Stream 2",
            streamUrl = "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8",
            group = "Canlı TV"
        )
    )

    private val liveChannels = mutableListOf<ChannelItem>()
    private val vodItems = mutableListOf<ChannelItem>()
    private val seriesItems = mutableListOf<ChannelItem>()
    private val visibleChannels = mutableListOf<ChannelItem>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        dvrRecorder = DvrRecorder(this)
        initPlayers()
        setupButtons()
        setupChannelList()
        restoreSavedSessionOrDefaults(savedInstanceState)
    }

    private fun restoreSavedSessionOrDefaults(savedInstanceState: Bundle?) {
        val prefs = getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE)
        useVlc = prefs.getBoolean("use_vlc", false)
        updatePlayerButtonText()
        binding.playerView.visibility = if (useVlc) View.GONE else View.VISIBLE
        binding.vlcVideoLayout.visibility = if (useVlc) View.VISIBLE else View.GONE

        val savedFavs = prefs.getStringSet("favorites", emptySet()).orEmpty()
        favorites.clear()
        favorites.addAll(savedFavs)

        val savedStreamUrl = savedInstanceState?.getString("current_stream_url")
            ?: prefs.getString("current_stream_url", null)

        liveChannels.clear()
        liveChannels.addAll(defaultChannels.map { it.copy() })
        vodItems.clear()
        seriesItems.clear()
        syncFavoritesState()
        switchTab(SectionTab.LIVE)

        val initial = liveChannels.firstOrNull { it.streamUrl == savedStreamUrl } ?: liveChannels.firstOrNull()
        initial?.let { playChannel(it, persistSelection = false) }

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

        val lastEpgUrl = prefs.getString("last_epg_url", null)
        if (!lastEpgUrl.isNullOrBlank()) {
            loadEpgFromUrl(lastEpgUrl, savePrefs = false)
        }
    }

    private fun updatePlayerButtonText() {
        binding.btnSwitchPlayer.text = if (useVlc) "Player: VLC" else "Player: Exo"
    }

    private fun updateTabVisuals() {
        val tabs = listOf(
            SectionTab.LIVE to binding.btnTabLive,
            SectionTab.VOD to binding.btnTabVod,
            SectionTab.SERIES to binding.btnTabSeries,
            SectionTab.FAV to binding.btnTabFav
        )
        tabs.forEach { (tab, btn) ->
            val selected = (tab == activeTab)
            btn.setBackgroundResource(if (selected) R.drawable.bg_tab_active else R.drawable.bg_tab_idle)
            btn.setTextColor(if (selected) Color.WHITE else Color.parseColor("#8B949E"))
            btn.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        }
        binding.btnCategory.text = activeCategory?.let { "Kat: $it" } ?: "Kategori"
    }

    private fun getTabSourceList(tab: SectionTab): List<ChannelItem> = when (tab) {
        SectionTab.LIVE -> liveChannels
        SectionTab.VOD -> vodItems
        SectionTab.SERIES -> seriesItems
        SectionTab.FAV -> (liveChannels + vodItems + seriesItems).filter {
            it.isFavorite || favorites.contains(it.streamUrl)
        }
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
        val q = activeQuery.trim().lowercase(Locale.getDefault())
        val sourceList = getTabSourceList(activeTab)

        visibleChannels.clear()
        visibleChannels.addAll(
            sourceList.filter { ch ->
                val matchesCat = activeCategory == null || ch.group == activeCategory
                val matchesQuery = q.isEmpty() ||
                    ch.name.lowercase(Locale.getDefault()).contains(q) ||
                    ch.group.lowercase(Locale.getDefault()).contains(q)
                matchesCat && matchesQuery
            }
        )
        binding.rvChannels.adapter?.notifyDataSetChanged()
    }

    private fun showAddPlaylistDialog() {
        val options = arrayOf("M3U / M3U8 URL Ekle", "Xtream Codes Giriş")
        AlertDialog.Builder(this)
            .setTitle("Oynatma Listesi Ekle")
            .setItems(options) { _, which ->
                if (which == 0) showM3uDialog() else showXtreamDialog()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showMoreMenuDialog() {
        val dvrLabel = if (dvrRecorder.isCurrentlyRecording()) "DVR Kaydı Durdur" else "DVR Kayıt Başlat"
        val options = arrayOf(
            "EPG (XMLTV) URL Yükle",
            "Catchup (Geçmiş Yayınlar)",
            "Sıradaki Program Hatırlatıcısı",
            dvrLabel,
            "Yedek Al",
            "Yedek Geri Yükle"
        )
        AlertDialog.Builder(this)
            .setTitle("Seçenekler")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showEpgDialog()
                    1 -> showCatchupDialog()
                    2 -> scheduleNextProgramReminder()
                    3 -> toggleCurrentChannelRecording()
                    4 -> backupChannelsAndFavorites()
                    5 -> restoreChannelsAndFavorites()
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

    private fun showCatchupDialog() {
        val active = currentChannel
        if (active == null) {
            binding.tvEpgInfo.text = "Catchup için önce bir kanal seç."
            return
        }

        val now = System.currentTimeMillis()
        val pastPrograms = findProgramsForChannel(active)
            .filter { it.startTimeMillis in 1L until now }
            .sortedByDescending { it.startTimeMillis }
            .take(25)

        if (pastPrograms.isEmpty()) {
            binding.tvEpgInfo.text = "Catchup: Geçmiş EPG programı bulunamadı"
            return
        }

        val fmt = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
        val labels = pastPrograms.map { "${fmt.format(Date(it.startTimeMillis))} - ${it.title}" }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Geçmiş Yayınlar (Catchup)")
            .setItems(labels) { _, which ->
                val prog = pastPrograms[which]
                val durationMinutes = ((prog.stopTimeMillis - prog.startTimeMillis) / 60_000L)
                    .coerceAtLeast(1L)
                val catchupUrl = buildCatchupStreamUrl(
                    baseStreamUrl = active.streamUrl,
                    startMillis = prog.startTimeMillis,
                    durationMinutes = durationMinutes
                )
                playChannel(
                    ChannelItem(
                        name = "${active.name} [Catchup: ${prog.title}]",
                        streamUrl = catchupUrl,
                        group = active.group,
                        isFavorite = active.isFavorite
                    )
                )
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun buildCatchupStreamUrl(
        baseStreamUrl: String,
        startMillis: Long,
        durationMinutes: Long
    ): String {
        val prefs = getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE)
        val host = prefs.getString("xtream_host", null)?.trim()?.removeSuffix("/")
        val user = prefs.getString("xtream_user", null)?.trim()
        val pass = prefs.getString("xtream_pass", null)?.trim()

        val startSec = startMillis / 1000L
        val utcFmt = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        val formattedUtc = URLEncoder.encode(utcFmt.format(Date(startMillis)), "UTF-8")

        if (!host.isNullOrBlank() && !user.isNullOrBlank() && !pass.isNullOrBlank() &&
            baseStreamUrl.startsWith("$host/live/")
        ) {
            val streamFile = baseStreamUrl.substringAfterLast("/")
            val streamId = streamFile.substringBeforeLast(".", streamFile)
            val ext = if (streamFile.contains(".")) streamFile.substringAfterLast(".") else "ts"
            return "$host/timeshift/$user/$pass/$durationMinutes/$formattedUtc/$streamId.$ext"
        }

        val sep = if (baseStreamUrl.contains("?")) "&" else "?"
        return "${baseStreamUrl}${sep}utc=$startSec&duration=$durationMinutes"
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
        exoPlayer = ExoPlayer.Builder(this).build().also { exo ->
            binding.playerView.player = exo
        }

        vlcManager = VlcPlayerManager(this).also { vlc ->
            vlc.attachView(binding.vlcVideoLayout)
        }
    }

    private fun setupButtons() {
        binding.btnAddPlaylist.setOnClickListener { showAddPlaylistDialog() }
        binding.btnMoreMenu.setOnClickListener { showMoreMenuDialog() }
        binding.btnTabLive.setOnClickListener { switchTab(SectionTab.LIVE) }
        binding.btnTabVod.setOnClickListener { switchTab(SectionTab.VOD) }
        binding.btnTabSeries.setOnClickListener { switchTab(SectionTab.SERIES) }
        binding.btnTabFav.setOnClickListener { switchTab(SectionTab.FAV) }
        binding.btnCategory.setOnClickListener { showCategoryDialog() }
        binding.btnFilter.setOnClickListener { showSearchDialog() }
        binding.btnFullscreen.setOnClickListener { toggleFullscreen() }

        binding.btnSwitchPlayer.setOnClickListener {
            useVlc = !useVlc
            updatePlayerButtonText()
            binding.playerView.visibility = if (useVlc) View.GONE else View.VISIBLE
            binding.vlcVideoLayout.visibility = if (useVlc) View.VISIBLE else View.GONE
            persistSessionState()
            currentChannel?.let { playChannel(it, persistSelection = false) }
        }
    }

    private fun toggleFullscreen() {
        isFullscreen = !isFullscreen
        if (isFullscreen) {
            binding.topBar.visibility = View.GONE
            binding.infoCard.visibility = View.GONE
            binding.modeTabs.visibility = View.GONE
            binding.subToolbar.visibility = View.GONE
            binding.rvChannels.visibility = View.GONE
            binding.playerContainer.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            binding.btnFullscreen.text = "Küçült"
        } else {
            binding.topBar.visibility = View.VISIBLE
            binding.infoCard.visibility = View.VISIBLE
            binding.modeTabs.visibility = View.VISIBLE
            binding.subToolbar.visibility = View.VISIBLE
            binding.rvChannels.visibility = View.VISIBLE
            val heightPx = (220 * resources.displayMetrics.density).toInt()
            binding.playerContainer.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                heightPx
            )
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            binding.btnFullscreen.text = "Tam Ekran"
        }
    }

    private fun showSearchDialog() {
        val searchInput = EditText(this).apply {
            hint = "Aktif bölümde ara (boş = tümü)"
            setText(activeQuery)
        }

        AlertDialog.Builder(this)
            .setTitle("Ara")
            .setView(searchInput)
            .setPositiveButton("Ara") { _, _ ->
                activeQuery = searchInput.text.toString()
                refreshVisibleList()
            }
            .setNegativeButton("Temizle") { _, _ ->
                activeQuery = ""
                refreshVisibleList()
            }
            .show()
    }

    private fun showEpgDialog() {
        val prefs = getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE)
        val input = EditText(this).apply {
            hint = "https://ornek-adres.com/epg.xml"
            setText(prefs.getString("last_epg_url", ""))
        }

        AlertDialog.Builder(this)
            .setTitle("XMLTV / EPG URL Yükle")
            .setView(input)
            .setPositiveButton("Yükle") { _, _ ->
                val url = input.text.toString().trim()
                if (url.isNotEmpty()) {
                    loadEpgFromUrl(url)
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    fun loadEpgFromUrl(epgUrl: String, savePrefs: Boolean = true) {
        if (savePrefs) {
            getSharedPreferences("ott_session_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("last_epg_url", epgUrl)
                .apply()
        }

        binding.tvEpgInfo.text = "EPG yükleniyor..."
        lifecycleScope.launch {
            try {
                val xmlText = withContext(Dispatchers.IO) { URL(epgUrl).readText() }
                val parsed = withContext(Dispatchers.Default) { EpgParser.parseXmltv(xmlText) }
                epgByChannel = parsed
                updateEpgDisplay(currentChannel)
                if (parsed.isEmpty()) {
                    binding.tvEpgInfo.text = "EPG: Program verisi bulunamadı"
                }
            } catch (e: Exception) {
                binding.tvEpgInfo.text = "EPG hatası: ${e.message}"
            }
        }
    }

    private fun findProgramsForChannel(channel: ChannelItem?): List<EpgProgram> {
        if (channel == null || epgByChannel.isEmpty()) return emptyList()
        val exact = epgByChannel[channel.name]
        if (!exact.isNullOrEmpty()) return exact

        val lowerName = channel.name.lowercase(Locale.US)
        return epgByChannel.entries.firstOrNull { (key, list) ->
            list.isNotEmpty() && (
                key.lowercase(Locale.US).contains(lowerName) ||
                    lowerName.contains(key.lowercase(Locale.US))
                )
        }?.value.orEmpty()
    }

    private fun updateEpgDisplay(channel: ChannelItem?) {
        if (epgByChannel.isEmpty()) {
            binding.tvEpgInfo.text = "EPG: Yayın rehberi yüklenmedi"
            return
        }
        val programs = findProgramsForChannel(channel)
        if (programs.isEmpty()) {
            binding.tvEpgInfo.text = "EPG: Bu kanal için kayıt yok"
            return
        }

        val now = System.currentTimeMillis()
        val currentProg = EpgParser.getCurrentProgram(programs, now)
        val nextProg = programs.firstOrNull { it.startTimeMillis > now }
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

        val currentText = currentProg?.let {
            "Şimdi: ${it.title} (${timeFmt.format(Date(it.startTimeMillis))}-${timeFmt.format(Date(it.stopTimeMillis))})"
        } ?: "Şimdi: Yayın bilgisi yok"

        val nextText = nextProg?.let {
            " | Sıradaki: ${it.title} (${timeFmt.format(Date(it.startTimeMillis))})"
        } ?: ""

        binding.tvEpgInfo.text = "$currentText$nextText"
    }

    private fun scheduleNextProgramReminder() {
        val activeChannel = currentChannel
        if (activeChannel == null) {
            binding.tvEpgInfo.text = "Hatırlatıcı için önce bir kanal seç."
            return
        }

        val programs = findProgramsForChannel(activeChannel)
        val now = System.currentTimeMillis()
        val targetProgram = programs.firstOrNull { it.startTimeMillis > now }

        if (targetProgram == null) {
            val fallbackTime = now + 60_000L
            ReminderReceiver.scheduleReminder(
                context = this,
                channelName = activeChannel.name,
                programTitle = "Sıradaki Yayın Hatırlatıcısı",
                triggerAtMillis = fallbackTime
            )
            binding.tvEpgInfo.text = "Hatırlatıcı kuruldu: 1 dk sonra (${activeChannel.name})"
            return
        }

        ReminderReceiver.scheduleReminder(
            context = this,
            channelName = activeChannel.name,
            programTitle = targetProgram.title,
            triggerAtMillis = targetProgram.startTimeMillis
        )
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        binding.tvEpgInfo.text = "Hatırlatıcı: ${targetProgram.title} (${timeFmt.format(Date(targetProgram.startTimeMillis))})"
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
                    BackupManager.exportBackup(this@MainActivity, liveChannels, favorites)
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
                BackupManager.exportBackup(this@MainActivity, liveChannels + vodItems + seriesItems, favorites)
                switchTab(SectionTab.LIVE)

                val targetLive = liveChannels.firstOrNull { it.streamUrl == preferredStreamUrl } ?: liveChannels.firstOrNull()
                targetLive?.let { playChannel(it) }

                binding.tvCurrentChannel.text =
                    "Canlı: ${liveChannels.size} | Filmler: ${vodItems.size} | Diziler: ${seriesItems.size}"
            } catch (e: Exception) {
                binding.tvCurrentChannel.text = "Xtream bağlantı hatası: ${e.message}"
            }
        }
    }

    private fun playChannel(channel: ChannelItem, persistSelection: Boolean = true) {
        if (channel.streamUrl.contains("action=get_series_info")) {
            openSeriesEpisodes(channel)
            return
        }

        currentChannel = channel
        binding.tvCurrentChannel.text = "${channel.name} (${channel.group})"
        updateEpgDisplay(channel)
        if (persistSelection) {
            persistSessionState()
        }

        if (useVlc) {
            exoPlayer?.pause()
            vlcManager?.play(channel.streamUrl)
        } else {
            vlcManager?.pause()
            val mediaItem = MediaItem.fromUri(channel.streamUrl)
            exoPlayer?.apply {
                setMediaItem(mediaItem)
                prepare()
                playWhenReady = true
            }
        }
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
                BackupManager.exportBackup(this, liveChannels + vodItems + seriesItems, favorites)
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

    fun toggleCurrentChannelRecording() {
        if (dvrRecorder.isCurrentlyRecording()) {
            dvrRecorder.stopRecording()
            binding.tvCurrentChannel.text = "Kayıt durduruldu: ${dvrRecorder.activeFilePath.orEmpty()}"
            return
        }

        val active = currentChannel
        if (active == null) {
            binding.tvCurrentChannel.text = "Kaydedilecek aktif kanal seçili değil."
            return
        }

        dvrRecorder.startRecording(
            streamUrl = active.streamUrl,
            channelName = active.name,
            onStarted = { file ->
                runOnUiThread {
                    binding.tvCurrentChannel.text = "Kayıt başladı: ${file.name}"
                }
            },
            onError = { message ->
                runOnUiThread {
                    binding.tvCurrentChannel.text = message
                }
            },
            onStopped = { file ->
                runOnUiThread {
                    if (file != null) {
                        binding.tvCurrentChannel.text = "Kayıt tamamlandı: ${file.name}"
                    }
                }
            }
        )
    }

    fun backupChannelsAndFavorites() {
        BackupManager.exportBackup(this, liveChannels + vodItems + seriesItems, favorites)
            .onSuccess { file ->
                binding.tvCurrentChannel.text = "Yedek alındı: ${file.name}"
            }
            .onFailure { err ->
                binding.tvCurrentChannel.text = "Yedekleme hatası: ${err.message}"
            }
    }

    fun restoreChannelsAndFavorites() {
        BackupManager.importBackup(this)
            .onSuccess { restored ->
                favorites.clear()
                favorites.addAll(restored.favorites)
                if (restored.channels.isNotEmpty()) {
                    liveChannels.clear()
                    vodItems.clear()
                    seriesItems.clear()

                    restored.channels.forEach { ch ->
                        val g = ch.group.lowercase(Locale.getDefault())
                        when {
                            ch.streamUrl.contains("action=get_series_info") || g.contains("dizi") || g.contains("series") ->
                                seriesItems.add(ch)
                            g.startsWith("vod") || g.contains("film") || g.contains("movie") ->
                                vodItems.add(ch)
                            else ->
                                liveChannels.add(ch)
                        }
                    }
                }
                syncFavoritesState()
                switchTab(SectionTab.LIVE)
                visibleChannels.firstOrNull()?.let { playChannel(it) }
                binding.tvCurrentChannel.text = "Yedek geri yüklendi."
            }
            .onFailure { err ->
                binding.tvCurrentChannel.text = "Geri yükleme hatası: ${err.message}"
            }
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
        return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                exoPlayer?.let { exo ->
                    if (exo.isPlaying) exo.pause() else exo.play()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (binding.rvChannels.hasFocus()) {
                    super.onKeyDown(keyCode, event)
                } else {
                    exoPlayer?.let { exo ->
                        if (exo.isPlaying) exo.pause() else exo.play()
                    }
                    true
                }
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onStop() {
        super.onStop()
        persistSessionState()
        exoPlayer?.pause()
        vlcManager?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        dvrRecorder.stopRecording()
        exoPlayer?.release()
        exoPlayer = null
        vlcManager?.release()
        vlcManager = null
    }
}
