package com.serhat.iptv

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null
    private var channels: List<Channel> = emptyList()
    private var currentIndex = 0
    private var tvOverlayTitle: TextView? = null
    private var topOverlayBar: FrameLayout? = null
    private var channelDrawer: LinearLayout? = null
    private var rvDrawer: RecyclerView? = null
    private var drawerAdapter: ChannelAdapter? = null
    private var isFillScreen = false

    private val overlayHandler = Handler(Looper.getMainLooper())
    private val hideOverlayRunnable = Runnable {
        if (channelDrawer?.visibility != View.VISIBLE) {
            topOverlayBar?.visibility = View.GONE
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            setContentView(R.layout.activity_player)
            enableImmersiveMode()

            channels = ChannelStore.channels
            currentIndex = intent.getIntExtra("INDEX", 0)
            tvOverlayTitle = findViewById(R.id.tvOverlayTitle)
            topOverlayBar = findViewById(R.id.topOverlayBar)
            playerView = findViewById(R.id.playerView)
            channelDrawer = findViewById(R.id.channelDrawer)

            if (channels.isEmpty()) {
                Toast.makeText(this, "Kanal listesi bulunamadı", Toast.LENGTH_SHORT).show()
                finish()
                return
            }

            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(1000, 8000, 350, 800)
                .build()

            val exoPlayer = ExoPlayer.Builder(this)
                .setLoadControl(loadControl)
                .build()
                .apply {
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
            playerView?.player = exoPlayer

            setupControls()
            setupChannelDrawer()
            playChannel(currentIndex)

            onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (channelDrawer?.visibility == View.VISIBLE) {
                        closeChannelDrawer()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            })
        } catch (e: Exception) {
            Toast.makeText(this, "Oynatıcı başlatılamadı: ${e.message}", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun openChannelDrawer() {
        channelDrawer?.visibility = View.VISIBLE
        topOverlayBar?.visibility = View.VISIBLE
        overlayHandler.removeCallbacks(hideOverlayRunnable)
        drawerAdapter?.updateList(channels, currentIndex)
        rvDrawer?.scrollToPosition(currentIndex)
        rvDrawer?.post {
            rvDrawer?.findViewHolderForAdapterPosition(currentIndex)?.itemView?.requestFocus()
                ?: rvDrawer?.requestFocus()
        }
    }

    private fun closeChannelDrawer() {
        channelDrawer?.visibility = View.GONE
        scheduleOverlayHide()
    }

    private fun showOverlayTemporarily() {
        topOverlayBar?.visibility = View.VISIBLE
        scheduleOverlayHide()
    }

    private fun scheduleOverlayHide() {
        overlayHandler.removeCallbacks(hideOverlayRunnable)
        overlayHandler.postDelayed(hideOverlayRunnable, 4000L)
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun setupControls() {
        val btnBack = findViewById<Button>(R.id.btnBack)
        val btnChannelList = findViewById<Button>(R.id.btnChannelList)
        val btnAspectRatio = findViewById<Button>(R.id.btnAspectRatio)

        btnBack?.setOnClickListener {
            if (channelDrawer?.visibility == View.VISIBLE) {
                closeChannelDrawer()
            } else {
                finish()
            }
        }

        playerView?.setOnClickListener {
            if (channelDrawer?.visibility == View.VISIBLE) {
                closeChannelDrawer()
            } else if (topOverlayBar?.visibility == View.VISIBLE) {
                topOverlayBar?.visibility = View.GONE
                overlayHandler.removeCallbacks(hideOverlayRunnable)
            } else {
                showOverlayTemporarily()
            }
        }

        btnChannelList?.setOnClickListener {
            if (channelDrawer?.visibility == View.VISIBLE) {
                closeChannelDrawer()
            } else {
                openChannelDrawer()
            }
        }

        btnAspectRatio?.setOnClickListener {
            isFillScreen = !isFillScreen
            if (isFillScreen) {
                playerView?.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                btnAspectRatio.text = "ORAN: TAM DOLDUR"
            } else {
                playerView?.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                btnAspectRatio.text = "ORAN: SIĞDIR"
            }
            showOverlayTemporarily()
        }
    }

    private fun setupChannelDrawer() {
        rvDrawer = findViewById(R.id.rvDrawerChannels)
        val etSearch = findViewById<EditText>(R.id.etDrawerSearch)

        drawerAdapter = ChannelAdapter(channels, currentIndex) { selected ->
            val realIndex = channels.indexOf(selected)
            if (realIndex >= 0) {
                playChannel(realIndex)
            }
            closeChannelDrawer()
        }

        rvDrawer?.layoutManager = LinearLayoutManager(this)
        rvDrawer?.adapter = drawerAdapter

        etSearch?.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString()?.lowercase().orEmpty()
                val filtered = if (query.isEmpty()) {
                    channels
                } else {
                    channels.filter { it.name.lowercase().contains(query) }
                }
                drawerAdapter?.updateList(filtered, currentIndex)
            }

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
    }

    private fun playChannel(index: Int) {
        if (channels.isEmpty()) return
        try {
            currentIndex = ((index % channels.size) + channels.size) % channels.size
            ChannelStore.activeIndex = currentIndex
            val ch = channels[currentIndex]
            tvOverlayTitle?.text = "${currentIndex + 1}. ${ch.name}"
            drawerAdapter?.updateList(channels, currentIndex)

            val mediaItem = MediaItem.fromUri(ch.streamUrl)
            player?.setMediaItem(mediaItem)
            player?.prepare()
            player?.playWhenReady = true
            showOverlayTemporarily()
        } catch (e: Exception) {
            Toast.makeText(this, "Kanal açılamadı: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveMode()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val isDrawerOpen = channelDrawer?.visibility == View.VISIBLE

        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_BUTTON_SELECT,
                KeyEvent.KEYCODE_BUTTON_A -> {
                    if (!isDrawerOpen) {
                        openChannelDrawer()
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_CHANNEL_UP -> {
                    if (!isDrawerOpen) {
                        playChannel(currentIndex + 1)
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    if (!isDrawerOpen) {
                        playChannel(currentIndex - 1)
                        return true
                    }
                }
            }
        }

        return super.dispatchKeyEvent(event)
    }

    override fun onStop() {
        super.onStop()
        overlayHandler.removeCallbacks(hideOverlayRunnable)
        player?.release()
        player = null
    }
}
