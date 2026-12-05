package com.serhat.iptv

import android.os.Bundle
import android.view.KeyEvent
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private var channels: List<Channel> = emptyList()
    private var currentIndex = 0
    private var tvOverlayTitle: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            setContentView(R.layout.activity_player)

            channels = ChannelStore.channels
            currentIndex = intent.getIntExtra("INDEX", 0)
            tvOverlayTitle = findViewById(R.id.tvOverlayTitle)

            if (channels.isEmpty()) {
                Toast.makeText(this, "Kanal listesi bulunamadı", Toast.LENGTH_SHORT).show()
                finish()
                return
            }

            val exoPlayer = ExoPlayer.Builder(this).build().apply {
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        Toast.makeText(
                            this@PlayerActivity,
                            "Yayın hatası: ${error.errorCodeName}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                })
            }

            player = exoPlayer
            findViewById<PlayerView>(R.id.playerView)?.player = exoPlayer
            playChannel(currentIndex)
        } catch (e: Exception) {
            Toast.makeText(this, "Oynatıcı başlatılamadı: ${e.message}", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun playChannel(index: Int) {
        if (channels.isEmpty()) return
        try {
            currentIndex = ((index % channels.size) + channels.size) % channels.size
            val ch = channels[currentIndex]
            tvOverlayTitle?.text = "${currentIndex + 1}. ${ch.name}"

            val mediaItem = MediaItem.fromUri(ch.streamUrl)
            player?.setMediaItem(mediaItem)
            player?.prepare()
            player?.playWhenReady = true
        } catch (e: Exception) {
            Toast.makeText(this, "Kanal açılamadı: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                playChannel(currentIndex + 1)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                playChannel(currentIndex - 1)
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }
}
