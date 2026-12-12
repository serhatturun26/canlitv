package com.example.simpleottplayer

import android.os.Bundle
import android.view.KeyEvent
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.simpleottplayer.databinding.ActivityMainBinding
import kotlinx.coroutines.launch

data class ChannelItem(
    val name: String,
    val streamUrl: String,
    val group: String,
    var isFavorite: Boolean = false
)

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var player: ExoPlayer? = null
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
        initPlayer()
        setupChannelList()

        channels.firstOrNull()?.let { playChannel(it) }
    }

    private fun initPlayer() {
        player = ExoPlayer.Builder(this).build().also { exoPlayer ->
            binding.playerView.player = exoPlayer
        }
    }

    private fun playChannel(channel: ChannelItem) {
        currentChannel = channel
        binding.tvCurrentChannel.text = "${channel.name} (${channel.group})"
        val mediaItem = MediaItem.fromUri(channel.streamUrl)
        player?.apply {
            setMediaItem(mediaItem)
            prepare()
            playWhenReady = true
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
                player?.let { exo ->
                    if (exo.isPlaying) exo.pause() else exo.play()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (binding.rvChannels.hasFocus()) {
                    super.onKeyDown(keyCode, event)
                } else {
                    player?.let { exo ->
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
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        dvrRecorder.stopRecording()
        player?.release()
        player = null
    }
}
