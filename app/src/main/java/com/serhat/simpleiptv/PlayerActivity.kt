package com.serhat.simpleiptv

import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class PlayerActivity : AppCompatActivity() {

    companion object {
        var playlistUrls: List<String> = emptyList()
        var playlistTitles: List<String> = emptyList()
        var currentIndex: Int = 0
    }

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var btnPlayerBack: Button
    private lateinit var recyclerChannels: RecyclerView
    private var channelAdapter: BottomChannelAdapter? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var errorSkipCount = 0
    private val maxAutoSkip = 5

    private val stallTimeoutRunnable = Runnable {
        val exo = player ?: return@Runnable
        if (exo.playbackState == Player.STATE_BUFFERING && playlistUrls.size > 1) {
            Toast.makeText(
                this,
                "Yayın yanıt vermiyor, sonraki kanala geçiliyor...",
                Toast.LENGTH_SHORT
            ).show()
            switchChannel(1, fromAutoSkip = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullScreen()
        setContentView(R.layout.activity_player)

        playerView = findViewById(R.id.playerView)
        playerView.controllerShowTimeoutMs = 4000
        btnPlayerBack = findViewById(R.id.btnPlayerBack)
        recyclerChannels = findViewById(R.id.recyclerPlayerChannels)

        btnPlayerBack.setOnClickListener {
            finish()
        }

        val fallbackUrl = intent.getStringExtra("STREAM_URL") ?: ""
        if (playlistUrls.isEmpty() && fallbackUrl.isNotEmpty()) {
            playlistUrls = listOf(fallbackUrl)
            playlistTitles = listOf(intent.getStringExtra("STREAM_TITLE") ?: "Yayın")
            currentIndex = 0
        }

        setupBottomChannelList()

        playerView.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
            val showOverlay = visibility == View.VISIBLE
            btnPlayerBack.visibility = if (showOverlay) View.VISIBLE else View.GONE
            recyclerChannels.visibility =
                if (showOverlay && playlistTitles.size > 1) View.VISIBLE else View.GONE
        })

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("IPTVSmartersPro")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12000)
            .setReadTimeoutMs(15000)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(this).setDataSourceFactory(httpDataSourceFactory)
            )
            .build()
            .also { exo ->
                playerView.player = exo
                exo.playWhenReady = true
                exo.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        mainHandler.removeCallbacks(stallTimeoutRunnable)
                        when (playbackState) {
                            Player.STATE_BUFFERING -> {
                                mainHandler.postDelayed(stallTimeoutRunnable, 12000L)
                            }
                            Player.STATE_READY -> {
                                errorSkipCount = 0
                            }
                            Player.STATE_ENDED -> {
                                if (playlistUrls.size > 1) {
                                    switchChannel(1, fromAutoSkip = true)
                                }
                            }
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        mainHandler.removeCallbacks(stallTimeoutRunnable)
                        val title = playlistTitles.getOrElse(currentIndex) { "Kanal" }
                        if (playlistUrls.size > 1 && errorSkipCount < maxAutoSkip) {
                            errorSkipCount++
                            Toast.makeText(
                                this@PlayerActivity,
                                "$title açılamadı (${error.errorCodeName}), sonraki deneniyor...",
                                Toast.LENGTH_SHORT
                            ).show()
                            mainHandler.postDelayed({
                                switchChannel(1, fromAutoSkip = true)
                            }, 600L)
                        } else {
                            errorSkipCount = 0
                            Toast.makeText(
                                this@PlayerActivity,
                                "$title açılamadı (${error.errorCodeName}). Başka kanal seçin.",
                                Toast.LENGTH_LONG
                            ).show()
                            playerView.showController()
                        }
                    }
                })
            }

        if (playlistUrls.isNotEmpty()) {
            currentIndex = currentIndex.coerceIn(0, playlistUrls.lastIndex)
            mainHandler.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    playChannelAt(currentIndex, resetSkipCounter = true)
                }
            }, 200L)
        }
    }

    private fun switchChannel(delta: Int, fromAutoSkip: Boolean) {
        if (playlistUrls.isEmpty()) return
        val nextIdx = (currentIndex + delta + playlistUrls.size) % playlistUrls.size
        playChannelAt(nextIdx, resetSkipCounter = !fromAutoSkip)
    }

    private fun playChannelAt(index: Int, resetSkipCounter: Boolean) {
        if (playlistUrls.isEmpty()) return
        val exo = player ?: return
        if (resetSkipCounter) {
            errorSkipCount = 0
        }
        mainHandler.removeCallbacks(stallTimeoutRunnable)

        currentIndex = index.coerceIn(0, playlistUrls.lastIndex)
        val url = playlistUrls[currentIndex]
        val title = playlistTitles.getOrElse(currentIndex) { "Yayın" }

        channelAdapter?.activeIndex = currentIndex
        channelAdapter?.notifyDataSetChanged()
        recyclerChannels.scrollToPosition(currentIndex)

        Toast.makeText(this, title, Toast.LENGTH_SHORT).show()

        exo.stop()
        exo.clearMediaItems()
        exo.setMediaItem(MediaItem.fromUri(url))
        exo.prepare()
        exo.playWhenReady = true
    }

    private fun setupBottomChannelList() {
        recyclerChannels.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)

        channelAdapter = BottomChannelAdapter(
            titles = playlistTitles,
            activeIndex = currentIndex,
            onSelect = { selectedIdx ->
                playChannelAt(selectedIdx, resetSkipCounter = true)
            }
        )
        recyclerChannels.adapter = channelAdapter
        recyclerChannels.scrollToPosition(currentIndex)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableFullScreen()
        }
    }

    private fun enableFullScreen() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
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

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP -> {
                switchChannel(1, fromAutoSkip = false)
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                switchChannel(-1, fromAutoSkip = false)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        super.onDestroy()
    }

    private class BottomChannelAdapter(
        private val titles: List<String>,
        var activeIndex: Int,
        private val onSelect: (Int) -> Unit
    ) : RecyclerView.Adapter<BottomChannelAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val tvTitle: TextView = v.findViewById(R.id.tvChannelPill)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_player_channel, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val isSelected = position == activeIndex
            holder.tvTitle.text = titles.getOrElse(position) { "Kanal ${position + 1}" }
            holder.tvTitle.setBackgroundColor(
                if (isSelected) Color.parseColor("#1976D2") else Color.parseColor("#CC1E2229")
            )
            holder.itemView.setOnClickListener { onSelect(position) }
        }

        override fun getItemCount(): Int = titles.size
    }
}
