package com.example.simpleottplayer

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
import java.net.URL

data class ChannelItem(
    val name: String,
    val streamUrl: String,
    val group: String,
    var isFavorite: Boolean = false
)

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var exoPlayer: ExoPlayer? = null
    private var vlcManager: VlcPlayerManager? = null
    private var useVlc = false

    private lateinit var dvrRecorder: DvrRecorder
    private val favorites = mutableSetOf<String>()
    private var currentChannel: ChannelItem? = null

    private val channels = mutableListOf(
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        dvrRecorder = DvrRecorder(this)
        initPlayers()
        setupButtons()
        setupChannelList()

        channels.firstOrNull()?.let { playChannel(it) }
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
        binding.btnLoadXtream.setOnClickListener { showXtreamDialog() }

        binding.btnSwitchPlayer.setOnClickListener {
            useVlc = !useVlc
            binding.btnSwitchPlayer.text = if (useVlc) "Player: VLC" else "Player: Exo"
            binding.playerView.visibility = if (useVlc) View.GONE else View.VISIBLE
            binding.vlcVideoLayout.visibility = if (useVlc) View.VISIBLE else View.GONE
            currentChannel?.let { playChannel(it) }
        }

        binding.btnDvr.setOnClickListener { toggleCurrentChannelRecording() }
        binding.btnBackup.setOnClickListener { backupChannelsAndFavorites() }
        binding.btnRestore.setOnClickListener { restoreChannelsAndFavorites() }
    }

    private fun showM3uDialog() {
        val input = EditText(this).apply {
            hint = "https://ornek-adres.com/liste.m3u8"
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
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 10)
        }
        val hostInput = EditText(this).apply { hint = "Host (örn: http://panel:8080)" }
        val userInput = EditText(this).apply { hint = "Kullanıcı Adı" }
        val passInput = EditText(this).apply { hint = "Şifre" }

        container.addView(hostInput)
        container.addView(userInput)
        container.addView(passInput)

        AlertDialog.Builder(this)
            .setTitle("Xtream Codes Giriş")
            .setView(container)
            .setPositiveButton("Bağlan") { _, _ ->
                val config = XtreamConfig(
                    hostUrl = hostInput.text.toString().trim(),
                    username = userInput.text.toString().trim(),
                    password = passInput.text.toString().trim()
                )
                if (config.hostUrl.isNotEmpty() && config.username.isNotEmpty()) {
                    loadXtreamLiveChannels(config)
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun loadM3uFromUrl(m3uUrl: String) {
        binding.tvCurrentChannel.text = "M3U listesi yükleniyor..."
        lifecycleScope.launch {
            try {
                val rawText = withContext(Dispatchers.IO) { URL(m3uUrl).readText() }
                val parsed = withContext(Dispatchers.Default) { M3uParser.parse(rawText) }
                if (parsed.isNotEmpty()) {
                    channels.clear()
                    channels.addAll(parsed)
                    syncFavoritesState()
                    binding.rvChannels.adapter?.notifyDataSetChanged()
                    playChannel(channels.first())
                } else {
                    binding.tvCurrentChannel.text = "M3U listesinde kanal bulunamadı."
                }
            } catch (e: Exception) {
                binding.tvCurrentChannel.text = "M3U yükleme hatası: ${e.message}"
            }
        }
    }

    private fun playChannel(channel: ChannelItem) {
        currentChannel = channel
        binding.tvCurrentChannel.text = "${channel.name} (${channel.group})"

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

    private fun setupChannelList() {
        binding.rvChannels.isFocusable = true
        binding.rvChannels.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        binding.rvChannels.layoutManager = LinearLayoutManager(this)
        binding.rvChannels.adapter = ChannelAdapter(
            items = channels,
            onClick = { channel -> playChannel(channel) },
            onFavoriteToggle = { channel ->
                channel.isFavorite = !channel.isFavorite
                if (channel.isFavorite) {
                    favorites.add(channel.streamUrl)
                } else {
                    favorites.remove(channel.streamUrl)
                }
            }
        )
    }

    fun loadXtreamLiveChannels(config: XtreamConfig) {
        binding.tvCurrentChannel.text = "Xtream kanalları çekiliyor..."
        lifecycleScope.launch {
            XtreamClient.fetchLiveChannels(config)
                .onSuccess { fetched ->
                    if (fetched.isNotEmpty()) {
                        channels.clear()
                        channels.addAll(fetched)
                        syncFavoritesState()
                        binding.rvChannels.adapter?.notifyDataSetChanged()
                        playChannel(channels.first())
                    } else {
                        binding.tvCurrentChannel.text = "Xtream kanal listesi boş geldi."
                    }
                }
                .onFailure { err ->
                    binding.tvCurrentChannel.text = "Xtream bağlantı hatası: ${err.message}"
                }
        }
    }

    fun toggleCurrentChannelRecording() {
        if (dvrRecorder.isCurrentlyRecording()) {
            dvrRecorder.stopRecording()
            binding.btnDvr.text = "DVR Kayıt"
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
                    binding.btnDvr.text = "Kaydı Durdur"
                    binding.tvCurrentChannel.text = "Kayıt başladı: ${file.name}"
                }
            },
            onError = { message ->
                runOnUiThread {
                    binding.btnDvr.text = "DVR Kayıt"
                    binding.tvCurrentChannel.text = message
                }
            },
            onStopped = { file ->
                runOnUiThread {
                    binding.btnDvr.text = "DVR Kayıt"
                    if (file != null) {
                        binding.tvCurrentChannel.text = "Kayıt tamamlandı: ${file.name}"
                    }
                }
            }
        )
    }

    fun backupChannelsAndFavorites() {
        BackupManager.exportBackup(this, channels, favorites)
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
                    channels.clear()
                    channels.addAll(restored.channels)
                }
                syncFavoritesState()
                binding.rvChannels.adapter?.notifyDataSetChanged()
                channels.firstOrNull()?.let { playChannel(it) }
                binding.tvCurrentChannel.text = "Yedek geri yüklendi (${channels.size} kanal)."
            }
            .onFailure { err ->
                binding.tvCurrentChannel.text = "Geri yükleme hatası: ${err.message}"
            }
    }

    private fun syncFavoritesState() {
        channels.forEach { ch ->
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
