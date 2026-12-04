package com.serhat.iptv

import android.os.Bundle
import android.view.KeyEvent
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private lateinit var urls: ArrayList<String>
    private lateinit var names: ArrayList<String>
    private var currentIndex = 0
    private lateinit var tvOverlayTitle: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            setContentView(R.layout.activity_player)

            urls = intent.getStringArrayListExtra("URLS") ?: arrayListOf()
            names = intent.getStringArrayListExtra("NAMES") ?: arrayListOf()
            currentIndex = intent.getIntExtra("INDEX", 0)
            tvOverlayTitle = findViewById(R.id.tvOverlayTitle)

            if (urls.isEmpty()) {
                Toast.makeText(this, "Yayın listesi boş", Toast.LENGTH_SHORT).show()
                finish()
                return
            }

            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(1500, 10000, 500, 1000)
                .build()

            player = ExoPlayer.Builder(this)
                .setLoadControl(loadControl)
                .build()

            findViewById<PlayerView>(R.id.playerView).player = player
            playChannel(currentIndex)
        } catch (e: Exception) {
            Toast.makeText(this, "Oynatıcı hatası: ${e.message}", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun playChannel(index: Int) {
        if (urls.isEmpty()) return
        currentIndex = ((index % urls.size) + urls.size) % urls.size
        val title = names.getOrNull(currentIndex) ?: "Kanal ${currentIndex + 1}"
        tvOverlayTitle.text = "${currentIndex + 1}. $title"

        val mediaItem = MediaItem.fromUri(urls[currentIndex])
        player?.setMediaItem(mediaItem)
        player?.prepare()
        player?.playWhenReady = true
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
