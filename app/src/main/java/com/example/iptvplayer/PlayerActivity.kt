package com.example.iptvplayer

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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
    private lateinit var btnChannels: Button
    private var activeIndex = 0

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

        activeIndex = channelNames.indexOf(initialTitle).takeIf { it >= 0 } ?: 0

        btnChannels = Button(this).apply {
            text = "☰ KANALLAR"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#CC222342"))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                topMargin = 20
                leftMargin = 20
            }
            setOnClickListener {
                openDrawer()
            }
        }

        channelDrawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F21A1B36"))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                620,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.START
            )
            setPadding(16, 18, 16, 18)
        }

        val drawerTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(4, 0, 4, 12)
        }

        val drawerHeader = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            text = "Kanal Listesi (${channelNames.size})"
            setTextColor(Color.parseColor("#E8D8B5"))
            textSize = 15f
        }

        val btnCloseDrawer = Button(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#393B63"))
            layoutParams = LinearLayout.LayoutParams(90, 80)
            setOnClickListener {
                closeDrawer()
            }
        }

        drawerTopBar.addView(drawerHeader)
        drawerTopBar.addView(btnCloseDrawer)

        val displayList = if (channelNames.isNotEmpty()) channelNames else listOf(initialTitle)
        val adapter = object : ArrayAdapter<String>(
            this@PlayerActivity,
            android.R.layout.simple_list_item_1,
            displayList
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getView(position, convertView, parent) as TextView
                view.textSize = 14f
                if (position == activeIndex) {
                    view.setTextColor(Color.parseColor("#1A1B36"))
                    view.setBackgroundColor(Color.parseColor("#E8D8B5"))
                } else {
                    view.setTextColor(Color.WHITE)
                    view.setBackgroundColor(Color.TRANSPARENT)
                }
                return view
            }
        }

        val listView = ListView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
            this.adapter = adapter
            setOnItemClickListener { _, _, position, _ ->
                if (position in channelUrls.indices) {
                    activeIndex = position
                    adapter.notifyDataSetChanged()
                    playStream(channelNames[position], channelUrls[position])
                    closeDrawer()
                }
            }
        }

        channelDrawer.addView(drawerTopBar)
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

    private fun openDrawer() {
        btnChannels.visibility = View.GONE
        channelDrawer.visibility = View.VISIBLE
    }

    private fun closeDrawer() {
        channelDrawer.visibility = View.GONE
        btnChannels.visibility = View.VISIBLE
        enableImmersiveFullScreen()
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
