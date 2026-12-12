package com.example.simpleottplayer

import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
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

    private lateinit var binding: ActivityMainBinding
    private var exoPlayer: ExoPlayer? = null
    private var vlcManager: VlcPlayerManager? = null
    private var useVlc = false
    private var isFullscreen = false

    private lateinit var dvrRecorder: DvrRecorder
    private val favorites = mutableSetOf<String>()
    private var currentChannel: ChannelItem? = null
    private var epgByChannel: Map<String, List<EpgProgram>> = emptyMap()

    private val defaultChannels = listOf(
        ChannelItem(
            name = "Sample HLS Stream 1",
            streamUrl = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
            group = "Live TV"
        ),
        ChannelItem(
            name = "Sample HLS Stream 2",
            streamUrl = "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8",
            group = "VOD"
        )
    )

    private val allChannels = mutableListOf<ChannelItem>()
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
        binding.btnSwitchPlayer.text = if (useVlc) "Player: VLC" else "Player: Exo"
        binding.playerView.visibility = if (useVlc) View.GONE else View.VISIBLE
        binding.vlcVideoLayout.visibility = if (useVlc) View.VISIBLE else View.GONE

        val savedFavs = prefs.getStringSet("favorites", emptySet()).orEmpty()
        favorites.clear()
        favorites.addAll(savedFavs)

        val savedStreamUrl = savedInstanceState?.getString("current_stream_url")
            ?: prefs.getString("current_stream_url", null)

        val backupResult = BackupManager.importBackup(this)
        if (backupResult.isSuccess) {
            val restored = backupResult.getOrThrow()
            if (restored.channels.isNotEmpty()) {
                replaceAllChannels(restored.channels, restored.favorites)
                val target = allChannels.firstOrNull { it.streamUrl == savedStreamUrl } ?: allChannels.first()
                playChannel(target, persistSelection = false)
            }
        } else {
            val lastM3uUrl = prefs.getString("last_m3u_url", null)
            val xtreamHost = prefs.getString("xtream_host", null)
            val xtreamUser = prefs.getString("xtream_user", null)
            val xtreamPass = prefs.getString("xtream_pass", null)

            replaceAllChannels(defaultChannels.map { it.copy() }, favorites)
            val initial = allChannels.firstOrNull { it.streamUrl == savedStreamUrl } ?: allChannels.firstOrNull()
            initial?.let { playChannel(it, persistSelection = false) }

            if (!xtreamHost.isNullOrBlank() && !xtreamUser.isNullOrBlank()) {
                loadXtreamLiveChannels(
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
        }

        val lastEpgUrl = prefs.getString("last_epg_url", null)
        if (!lastEpgUrl.isNullOrBlank()) {
            loadEpgFromUrl(lastEpgUrl, savePrefs = false)
        }
    }

    private fun replaceAllChannels(newList: List<ChannelItem>, extraFavorites: Set<String> = emptySet()) {
        favorites.addAll(extraFavorites)
        allChannels.clear()
        allChannels.addAll(newList)
        syncFavoritesState()
        applyFilter(query = "", onlyFavorites = false)
    }

    private fun applyFilter(query: String, onlyFavorites: Boolean) {
        val q = query.trim().lowercase(Locale.getDefault())
        visibleChannels.clear()
        visibleChannels.addAll(
            allChannels.filter { ch ->
                val matchesFav = !onlyFavorites || ch.isFavorite || favorites.contains(ch.streamUrl)
                val matchesQuery = q.isEmpty() ||
                    ch.name.lowercase(Locale.getDefault()).contains(q) ||
                    ch.group.lowercase(Locale.getDefault()).contains(q)
                matchesFav && matchesQuery
            }
        )
        binding.rvChannels.adapter?.notifyDataSetChanged()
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
        binding.btnLoadM3u.setOnClickListener { showM3uDialog() }
        binding.btnLoadXtream.setOnClickListener { showXtreamDialog(mode = "live") }
        binding.btnLoadVod.setOnClickListener { showXtreamDialog(mode = "vod") }
        binding.btnLoadSeries.setOnClickListener { showXtreamDialog(mode = "series") }
        binding.btnFilter.setOnClickListener { showFilterDialog() }
        binding.btnLoadEpg.setOnClickListener { showEpgDialog() }
        binding.btnRemind.setOnClickListener { scheduleNextProgramReminder() }
        binding.btnFullscreen.setOnClickListener { toggleFullscreen() }

        binding.btnSwitchPlayer.setOnClickListener {
            useVlc = !useVlc
            binding.btnSwitchPlayer.text = if (useVlc) "Player: VLC" else "Player: Exo"
            binding.playerView.visibility = if (useVlc) View.GONE else View.VISIBLE
            binding.vlcVideoLayout.visibility = if (useVlc) View.VISIBLE else View.GONE
            persistSessionState()
            currentChannel?.let { playChannel(it, persistSelection = false) }
        }

        binding.btnDvr.setOnClickListener { toggleCurrentChannelRecording() }
        binding.btnBackup.setOnClickListener { backupChannelsAndFavorites() }
        binding.btnRestore.setOnClickListener { restoreChannelsAndFavorites() }
    }

    private fun toggleFullscreen() {
        isFullscreen = !isFullscreen
        if (isFullscreen) {
            binding.topInfoPanel.visibility = View.GONE
            binding.rvChannels.visibility = View.GONE
            binding.playerContainer.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            binding.btnFullscreen.text = "Küçült"
        } else {
            binding.topInfoPanel.visibility = View.VISIBLE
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

    private fun showFilterDialog() {
        val input = EditText(this).apply {
            hint = "Kanal / Film / Dizi adı ara (boş = tümü)"
        }
        AlertDialog.Builder(this)
            .setTitle("Liste Arama ve Favoriler")
            .setView(input)
            .setPositiveButton("Ara") { _, _ ->
                applyFilter(query = input.text.toString(), onlyFavorites = false)
            }
            .setNeutralButton("Sadece Favoriler") { _, _ ->
                applyFilter(query = input.text.toString(), onlyFavorites = true)
            }
            .setNegativeButton("Tümü") { _, _ ->
                applyFilter(query = "", onlyFavorites = false)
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

    private fun showXtreamDialog(mode: String) {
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

        val title = when (mode) {
            "vod" -> "Xtream VOD (Filmler)"
            "series" -> "Xtream Diziler"
            else -> "Xtream Canlı Kanallar"
        }

        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(container)
            .setPositiveButton("Bağlan") { _, _ ->
                val config = XtreamConfig(
                    hostUrl = hostInput.text.toString().trim(),
                    username = userInput.text.toString().trim(),
                    password = passInput.text.toString().trim()
                )
                if (config.hostUrl.isNotEmpty() && config.username.isNotEmpty()) {
                    when (mode) {
                        "vod" -> loadXtreamVod(config)
                        "series" -> loadXtreamSeries(config)
                        else -> loadXtreamLiveChannels(config)
                    }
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
                    replaceAllChannels(parsed)
                    BackupManager.exportBackup(this@MainActivity, allChannels, favorites)
                    val target = allChannels.firstOrNull { it.streamUrl == preferredStreamUrl } ?: allChannels.first()
                    playChannel(target)
                } else {
                    binding.tvCurrentChannel.text = "M3U listesinde kanal bulunamadı."
                }
            } catch (e: Exception) {
                binding.
