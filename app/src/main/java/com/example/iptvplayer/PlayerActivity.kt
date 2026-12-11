package com.example.iptvplayer

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var channelDrawer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullScreen()

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        playerView = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            useController = true
        }

        val channelNames = intent.getStringArrayListExtra("CHANNEL_NAMES") ?: arrayListOf()
        val channelUrls = intent.getStringArrayListExtra("CHANNEL_URLS") ?: arrayListOf()
        val initialTitle = intent.getStringExtra("TITLE") ?: "Yayın"
        val initialUrl = intent.getStringExtra("STREAM_URL")?.trim().orEmpty()

        val btnChannels = Button(this).apply {
            text = "☰ Kanallar"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#99222342"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                topMargin = 24
                leftMargin = 24
            }
            setOnClickListener {
                channelDrawer.visibility =
                    if (channelDrawer.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }

        channelDrawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#E61A1B36"))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                540,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.START
            )
            setPadding(16, 20, 16, 20)
        }

        val drawerHeader = TextView(this).apply {
            text = "Kanal Listesi (${channelNames.size})"
            setTextColor(Color.parseColor("#E8D8B5"))
            textSize = 16f
            setPadding(8, 8, 8, 12)
        }

        val listView = ListView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
            val displayList = if (channelNames.isNotEmpty()) channelNames else listOf(initialTitle)
            adapter = ArrayAdapter(
                this@PlayerActivity,
                android.R.layout.simple_list_item_1,
                displayList
            )
            setOnItemClickListener { _, _, position, _ ->
                if (position in channelUrls.indices) {
                    playStream(channelNames[position], channelUrls[position])
                    channelDrawer.visibility = View.GONE
                }
            }
        }

        channelDrawer.addView(drawerHeader)
        channelDrawer.addView(listView)

        root.addView(playerView)
        root.addView(btnChannels)
        root.addView(channelDrawer)
        setContentView(root)

        if (initialUrl.isEmpty()) {
            Toast.makeText(this, "$initialTitle: Yayın linki boş", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        playStream(initialTitle, initialUrl)
    }

    private fun playStream(title: String, streamUrl: String) {
        player?.release()
        player = null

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
                            "$title açılamadı (${error.errorCodeName})",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                })

                exo.setMediaItem(mediaItemBuilder.build())
                exo.prepare()
                exo.playWhenReady = true
            }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveFullScreen()
    }

    private fun enableImmersiveFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        ViewCompat.requestApplyInsets(window.decorView)
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }
}
