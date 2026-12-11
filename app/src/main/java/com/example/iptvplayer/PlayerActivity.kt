package com.example.iptvplayer

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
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
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var channelDrawer: LinearLayout
    private lateinit var listView: ListView
    private lateinit var btnChannels: Button

    private var channelNames: ArrayList<String> = arrayListOf()
    private var channelUrls: ArrayList<String> = arrayListOf()
    private var contentType = "live"
    private var activeIndex = 0
    private var lastToggleTime = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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
            useController = false
            isClickable = true
            isFocusable = true
            setOnClickListener {
                toggleDrawerDebounced()
            }
        }

        contentType = intent.getStringExtra("CONTENT_TYPE") ?: "live"
        channelNames = intent.getStringArrayListExtra("CHANNEL_NAMES") ?: arrayListOf()
        channelUrls = intent.getStringArrayListExtra("CHANNEL_URLS") ?: arrayListOf()
        val initialTitle = intent.getStringExtra("TITLE") ?: "Yayın"
        val initialUrl = intent.getStringExtra("STREAM_URL")?.trim().orEmpty()

        if (channelNames.isEmpty() && initialUrl.isNotEmpty()) {
            channelNames.add(initialTitle)
            channelUrls.add(initialUrl)
        }

        activeIndex = channelNames.indexOf(initialTitle).takeIf { it >= 0 } ?: 0

        val isLive = contentType == "live"
        val toggleButtonLabel = if (isLive) "☰ KANALLAR" else "☰ LİSTE"
        val drawerTitleLabel = if (isLive) {
            "Kanal Listesi (${channelNames.size})"
        } else {
            "İçerik Listesi (${channelNames.size})"
        }

        btnChannels = Button(this).apply {
            text = toggleButtonLabel
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#CC222342"))
            isFocusable = false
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
            setBackgroundColor(Color.parseColor("#F51A1B36"))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                640,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.START
            )
            setPadding(18, 18, 18, 18)
            isClickable = true
        }

        val drawerTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(4, 0, 4, 12)
        }

        val drawerHeader = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            text = drawerTitleLabel
            setTextColor(Color.parseColor("#E8D8B5"))
            textSize = 15f
        }

        val btnCloseDrawer = Button(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#393B63"))
            layoutParams = LinearLayout.LayoutParams(92, 80)
            setOnClickListener {
                closeDrawer()
            }
        }

        drawerTopBar.addView(drawerHeader)
        drawerTopBar.addView(btnCloseDrawer)

        val adapter = object : ArrayAdapter<String>(
            this@PlayerActivity,
            android.R.layout.simple_list_item_1,
            channelNames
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

        listView = ListView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
            this.adapter = adapter
            choiceMode = ListView.CHOICE_MODE_SINGLE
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

    private fun toggleDrawerDebounced() {
        val now = System.currentTimeMillis()
        if (now - lastToggleTime < 220L) return
        lastToggleTime = now

        if (channelDrawer.visibility == View.VISIBLE) {
            closeDrawer()
        } else {
            openDrawer()
        }
    }

    private fun openDrawer() {
        btnChannels.visibility = View.GONE
        channelDrawer.visibility = View.VISIBLE
        listView.requestFocus()
        listView.setSelection(activeIndex)
    }

    private fun closeDrawer() {
        channelDrawer.visibility = View.GONE
        btnChannels.visibility = View.VISIBLE
        playerView.requestFocus()
        enableImmersiveFullScreen()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (channelDrawer.visibility != View.VISIBLE) {
                        openDrawer()
                        return true
                    }
                }
                KeyEvent.KEYCODE_BACK -> {
                    if (channelDrawer.visibility == View.VISIBLE) {
                        closeDrawer()
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun playStream(title: String, streamUrl: String) {
        player?.release()
        player = null

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("IPTVSmartersPro")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)

        val renderersFactory = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)

        val trackSelector = DefaultTrackSelector(this).apply {
            setParameters(
                buildUponParameters()
                    .setMaxVideoSizeSd()
                    .clearVideoSizeConstraints()
                    .setPreferredAudioLanguage("tur")
            )
        }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                2_500,
                20_000,
                1_000,
                2_500
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val mediaSourceFactory = DefaultMediaSourceFactory(httpDataSourceFactory)

        player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .build()
            .also { exo ->
                playerView.player = exo
                exo.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT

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

    override fun onDestroy() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }
}
