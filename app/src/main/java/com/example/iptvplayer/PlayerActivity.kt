package com.example.iptvplayer

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val playerView = PlayerView(this).apply {
            setBackgroundColor(Color.BLACK)
            useController = true
        }
        setContentView(playerView)

        val title = intent.getStringExtra("TITLE") ?: "Yayın"
        val streamUrl = intent.getStringExtra("STREAM_URL")?.trim().orEmpty()

        if (streamUrl.isEmpty()) {
            Toast.makeText(this, "$title: Yayın linki boş", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(3000, 15000, 1500, 3000)
            .build()

        player = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .build()
            .also { exo ->
                playerView.player = exo

                val mediaItemBuilder = MediaItem.Builder().setUri(Uri.parse(streamUrl))
                if (streamUrl.contains(".m3u8", ignoreCase = true)) {
                    mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
                }

                exo.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        Toast.makeText(
                            this@PlayerActivity,
                            "Açılmadı (${error.errorCodeName}): ${error.message}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                })

                exo.setMediaItem(mediaItemBuilder.build())
                exo.prepare()
                exo.playWhenReady = true
            }
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }
}
