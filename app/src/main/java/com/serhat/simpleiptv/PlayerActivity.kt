package com.serhat.simpleiptv

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

class PlayerActivity : AppCompatActivity() {

    companion object {
        var playlistUrls: List<String> = emptyList()
        var playlistTitles: List<String> = emptyList()
        var currentIndex: Int = 0
    }

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private var resizeModeIndex = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullScreen()
        setContentView(R.layout.activity_player)

        playerView = findViewById(R.id.playerView)

        val fallbackUrl = intent.getStringExtra("STREAM_URL") ?: ""
        if (playlistUrls.isEmpty() && fallbackUrl.isNotEmpty()) {
            playlistUrls = listOf(fallbackUrl)
            playlistTitles = listOf(intent.getStringExtra("STREAM_TITLE") ?: "Yayın")
            currentIndex = 0
        }

        val btnPrev = findViewById<Button>(R.id.btnPrevChannel)
        val btnNext = findViewById<Button>(R.id.btnNextChannel)
        val btnAspect = findViewById<Button>(R.id.btnAspectRatio)

        btnPrev.setOnClickListener { switchChannel(-1) }
        btnNext.setOnClickListener { switchChannel(1) }
        btnAspect.setOnClickListener { toggleAspectRatio(btnAspect) }

        player = ExoPlayer.Builder(this).build().also { exo ->
            playerView.player = exo
            exo.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    Toast.makeText(
                        this@PlayerActivity,
                        "Yayın açılamadı: ${error.errorCodeName}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            })
            playCurrentIndex()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableFullScreen()
        }
    }

    private fun enableFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
    }

    private fun toggleAspectRatio(btn: Button) {
        when (resizeModeIndex % 3) {
            0 -> {
                playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
                btn.text = "Tam Ekran"
            }
            1 -> {
                playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                btn.text = "Yakınlaştır"
            }
            else -> {
                playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                btn.text = "Sığdır"
            }
        }
        resizeModeIndex++
    }

    private fun switchChannel(delta: Int) {
        if (playlistUrls.isEmpty()) return
        currentIndex = (currentIndex + delta + playlistUrls.size) % playlistUrls.size
        playCurrentIndex()
    }

    private fun playCurrentIndex() {
        if (playlistUrls.isEmpty()) return
        val url = playlistUrls[currentIndex]
        val title = playlistTitles.getOrElse(currentIndex) { "Yayın" }
        Toast.makeText(this, title, Toast.LENGTH_SHORT).show()
        player?.setMediaItem(MediaItem.fromUri(url))
        player?.prepare()
        player?.playWhenReady = true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                switchChannel(1)
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_LEFT -> {
                switchChannel(-1)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }
}
