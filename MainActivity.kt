package com.example.simpleottplayer

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.simpleottplayer.databinding.ActivityMainBinding

data class ChannelItem(
    val name: String,
    val streamUrl: String,
    val group: String,
    var isFavorite: Boolean = false
)

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var player: ExoPlayer? = null
    private val favorites = mutableSetOf<String>()

    // Test için örnek liste (Kendi yasal/kayıtlı akış URL'lerinle değiştirebilirsin)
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

        initPlayer()
        setupChannelList()

        // İlk kanalı başlat
        channels.firstOrNull()?.let { playChannel(it) }
    }

    private fun initPlayer() {
        player = ExoPlayer.Builder(this).build().also { exoPlayer ->
            binding.playerView.player = exoPlayer
        }
    }

    private fun playChannel(channel: ChannelItem) {
        binding.tvCurrentChannel.text = "${channel.name} (${channel.group})"
        val mediaItem = MediaItem.fromUri(channel.streamUrl)
        player?.apply {
            setMediaItem(mediaItem)
            prepare()
            playWhenReady = true
        }
    }

    private fun setupChannelList() {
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

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        player?.release()
        player = null
    }
}
