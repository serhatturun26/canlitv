package com.example.iptvplayer

import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val playerView = PlayerView(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        setContentView(playerView)

        val streamUrl = intent.getStringExtra("STREAM_URL") ?: return

        player = ExoPlayer.Builder(this).build().also { exo ->
            playerView.player = exo
            val itemBuilder = MediaItem.Builder().setUri(Uri.parse(streamUrl))
            if (streamUrl.contains(".m3u8", ignoreCase = true)) {
                itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            }
            exo.setMediaItem(itemBuilder.build())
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
