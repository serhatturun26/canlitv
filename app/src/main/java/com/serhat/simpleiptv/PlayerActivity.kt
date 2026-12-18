package com.serhat.simpleiptv

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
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
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

class PlayerActivity : AppCompatActivity() {

    companion object {
        var playlistUrls: List<String> = emptyList()
        var playlistTitles: List<String> = emptyList()
        var currentIndex: Int = 0
        var resumePositionMs: Long = 0L
        var onPlaybackProgress: ((index: Int, positionMs: Long) -> Unit)? = null
    }

    private enum class Engine {
        MEDIA3,
        VLC
    }

    private var currentEngine = Engine.MEDIA3
    private var triedTsFallbackForCurrentUrl = false
    private var appliedInitialResume = false
    private var isOverlayVisible = false

    private var player: ExoPlayer? = null
    private var libVlc: LibVLC? = null
    private var vlcPlayer: MediaPlayer? = null

    private lateinit var rootLayout: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var vlcVideoLayout: VLCVideoLayout
    private lateinit var btnPlayerBack: Button
    private lateinit var btnSwitchEngine: Button
    private lateinit var btnReconnect: Button
    private lateinit var recyclerChannels: RecyclerView
    private var channelAdapter: BottomChannelAdapter? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val hideOverlayRunnable = Runnable {
        if (!isFinishing && !isDestroyed) {
            hideControlsOverlay()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullScreen()
        setContentView(R.layout.activity_player)

        rootLayout = findViewById(R.id.rootPlayerLayout)
        playerView = findViewById(R.id.playerView)
        playerView.useController = true
        playerView.controllerShowTimeoutMs = 4000
        playerView.setShowNextButton(false)
        playerView.setShowPreviousButton(false)

        vlcVideoLayout = findViewById(R.id.vlcVideoLayout)
        btnPlayerBack = findViewById(R.id.btnPlayerBack)
        btnSwitchEngine = findViewById(R.id.btnSwitchEngine)
        btnReconnect = findViewById(R.id.btnReconnect)
        recyclerChannels = findViewById(R.id.recyclerPlayerChannels)

        setupTopButtonFocusStyles()
        updateEngineButtonLabel()

        btnPlayerBack.setOnClickListener {
            saveCurrentPosition()
            finish()
        }

        btnSwitchEngine.setOnClickListener {
            val target = if (currentEngine == Engine.MEDIA3) Engine.VLC else Engine.MEDIA3
            switchEngine(target)
            scheduleOverlayAutoHide()
        }

        btnReconnect.setOnClickListener {
            if (playlistUrls.isNotEmpty()) {
                playChannelAt(currentIndex, keepEngine = true, resumeMs = 0L)
            }
            scheduleOverlayAutoHide()
        }

        vlcVideoLayout.setOnClickListener {
            toggleOverlay()
        }

        val fallbackUrl = intent.getStringExtra("STREAM_URL") ?: ""
        if (playlistUrls.isEmpty() && fallbackUrl.isNotEmpty()) {
            playlistUrls = listOf(fallbackUrl)
            playlistTitles = listOf(intent.getStringExtra("STREAM_TITLE") ?: "Yayın")
            currentIndex = 0
        }

        setupBottomChannelList()

        playerView.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
            if (currentEngine == Engine.MEDIA3) {
                setOverlayVisibility(visibility == View.VISIBLE, syncMedia3Controller = false)
            }
        })

        initMedia3Player()
        initVlcPlayer()

        if (playlistUrls.isNotEmpty()) {
            currentIndex = currentIndex.coerceIn(0, playlistUrls.lastIndex)
            val initialResume = resumePositionMs
            resumePositionMs = 0L
            mainHandler.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    playChannelAt(currentIndex, keepEngine = true, resumeMs = initialResume)
                }
            }, 200L)
        }
    }

    private fun setupTopButtonFocusStyles() {
        val buttons = listOf(btnPlayerBack, btnSwitchEngine, btnReconnect)
        for (btn in buttons) {
            btn.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) {
                    v.scaleX = 1.12f
                    v.scaleY = 1.12f
                    v.translationZ = 16f
                    btn.setTextColor(Color.parseColor("#111111"))
                    scheduleOverlayAutoHide()
                } else {
                    v.scaleX = 1.0f
                    v.scaleY = 1.0f
                    v.translationZ = 0f
                    btn.setTextColor(Color.parseColor("#FFFFFF"))
                }
            }
        }
    }

    private fun isAnyTopButtonFocused(): Boolean =
        btnPlayerBack.hasFocus() || btnSwitchEngine.hasFocus() || btnReconnect.hasFocus()

    private fun scheduleOverlayAutoHide() {
        mainHandler.removeCallbacks(hideOverlayRunnable)
        mainHandler.postDelayed(hideOverlayRunnable, 4000L)
    }

    private fun setOverlayVisibility(visible: Boolean, syncMedia3Controller: Boolean) {
        isOverlayVisible = visible
        val vis = if (visible) View.VISIBLE else View.GONE
        btnPlayerBack.visibility = vis
        btnSwitchEngine.visibility = vis
        btnReconnect.visibility = vis
        recyclerChannels.visibility =
            if (visible && playlistTitles.size > 1) View.VISIBLE else View.GONE

        if (visible) {
            if (syncMedia3Controller && currentEngine == Engine.MEDIA3) {
                playerView.showController()
            }
            scheduleOverlayAutoHide()
        } else {
            mainHandler.removeCallbacks(hideOverlayRunnable)
            if (currentEngine == Engine.MEDIA3) {
                playerView.hideController()
            }
            rootLayout.clearFocus()
        }
    }

    private fun hideControlsOverlay() {
        setOverlayVisibility(visible = false, syncMedia3Controller = false)
    }

    private fun toggleOverlay() {
        if (isOverlayVisible) {
            hideControlsOverlay()
        } else {
            setOverlayVisibility(visible = true, syncMedia3Controller = true)
        }
    }

    private fun focusTopBar() {
        setOverlayVisibility(visible = true, syncMedia3Controller = true)
        recyclerChannels.post {
            if (!btnSwitchEngine.requestFocus()) {
                btnPlayerBack.requestFocus()
            }
        }
    }

    private fun saveCurrentPosition() {
        val exo = player ?: return
        val pos = exo.currentPosition.coerceAtLeast(0L)
        if (pos > 3000L) {
            onPlaybackProgress?.invoke(currentIndex, pos)
        }
    }

    private fun updateEngineButtonLabel() {
        btnSwitchEngine.text = when (currentEngine) {
            Engine.MEDIA3 -> "Motor: Media3 (VLC)"
            Engine.VLC -> "Motor: VLC (Media3)"
        }
    }

    private fun initMedia3Player() {
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(25000)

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
                        if (currentEngine != Engine.MEDIA3) return
                        if (playbackState == Player.STATE_READY && !appliedInitialResume) {
                            appliedInitialResume = true
                        }
                        if (playbackState == Player.STATE_ENDED) {
                            Toast.makeText(
                                this@PlayerActivity,
                                "Yayın sonlandı veya bağlantı kesildi.",
                                Toast.LENGTH_SHORT
                            ).show()
                            setOverlayVisibility(visible = true, syncMedia3Controller = true)
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        if (currentEngine != Engine.MEDIA3) return
                        val currentUrl = playlistUrls.getOrElse(currentIndex) { "" }
                        if (!triedTsFallbackForCurrentUrl && currentUrl.endsWith(".m3u8", ignoreCase = true)) {
                            triedTsFallbackForCurrentUrl = true
                            val tsUrl = currentUrl.dropLast(5) + ".ts"
                            Toast.makeText(
                                this@PlayerActivity,
                                ".m3u8 açılmadı, .ts akışı deneniyor...",
                                Toast.LENGTH_SHORT
                            ).show()
                            startMedia3Url(tsUrl, 0L)
                            return
                        }

                        val title = playlistTitles.getOrElse(currentIndex) { "Kanal" }
                        Toast.makeText(
                            this@PlayerActivity,
                            "$title (${error.errorCodeName}) açılamadı. VLC motoruna geçebilirsiniz.",
                            Toast.LENGTH_LONG
                        ).show()
                        setOverlayVisibility(visible = true, syncMedia3Controller = true)
                    }
                })
            }
    }

    private fun initVlcPlayer() {
        val options = arrayListOf(
            "--http-reconnect",
            "--network-caching=1500",
            "--live-caching=1500",
            "--http-user-agent=Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
        )
        val vlc = LibVLC(this, options)
        libVlc = vlc
        val mp = MediaPlayer(vlc)
        vlcPlayer = mp
        mp.attachViews(vlcVideoLayout, null, false, false)
        mp.setEventListener { event ->
            if (currentEngine != Engine.VLC) return@setEventListener
            when (event.type) {
                MediaPlayer.Event.EncounteredError -> {
                    mainHandler.post {
                        val title = playlistTitles.getOrElse(currentIndex) { "Kanal" }
                        Toast.makeText(
                            this@PlayerActivity,
                            "$title VLC ile de açılamadı.",
                            Toast.LENGTH_LONG
                        ).show()
                        setOverlayVisibility(visible = true, syncMedia3Controller = false)
                    }
                }
            }
        }
    }

    private fun switchEngine(target: Engine) {
        if (currentEngine == target) return
        currentEngine = target
        updateEngineButtonLabel()

        if (target == Engine.VLC) {
            player?.stop()
            playerView.hideController()
            playerView.visibility = View.GONE
            vlcVideoLayout.visibility = View.VISIBLE
        } else {
            vlcPlayer?.stop()
            vlcVideoLayout.visibility = View.GONE
            playerView.visibility = View.VISIBLE
        }

        if (playlistUrls.isNotEmpty()) {
            playChannelAt(currentIndex, keepEngine = true, resumeMs = 0L)
        }
        rootLayout.clearFocus()
    }

    private fun switchChannel(delta: Int) {
        if (playlistUrls.isEmpty()) return
        saveCurrentPosition()
        val nextIdx = (currentIndex + delta + playlistUrls.size) % playlistUrls.size
        playChannelAt(nextIdx, keepEngine = true, resumeMs = 0L)
    }

    private fun startMedia3Url(url: String, seekMs: Long) {
        val exo = player ?: return
        exo.stop()
        exo.clearMediaItems()
        exo.setMediaItem(MediaItem.fromUri(url))
        exo.prepare()
        if (seekMs > 0L) {
            exo.seekTo(seekMs)
        }
        exo.playWhenReady = true
    }

    private fun startVlcUrl(url: String) {
        val vlc = libVlc ?: return
        val mp = vlcPlayer ?: return
        mp.stop()
        val media = Media(vlc, Uri.parse(url)).apply {
            setHWDecoderEnabled(true, false)
            addOption(":network-caching=1500")
            addOption(":live-caching=1500")
        }
        mp.media = media
        media.release()
        mp.play()
    }

    private fun playChannelAt(index: Int, keepEngine: Boolean = true, resumeMs: Long = 0L) {
        if (playlistUrls.isEmpty()) return
        triedTsFallbackForCurrentUrl = false
        appliedInitialResume = resumeMs <= 0L

        currentIndex = index.coerceIn(0, playlistUrls.lastIndex)
        val url = playlistUrls[currentIndex]
        val title = playlistTitles.getOrElse(currentIndex) { "Yayın" }

        channelAdapter?.activeIndex = currentIndex
        channelAdapter?.notifyDataSetChanged()
        recyclerChannels.scrollToPosition(currentIndex)

        val engineTag = if (currentEngine == Engine.VLC) " [VLC]" else ""
        Toast.makeText(this, "$title$engineTag", Toast.LENGTH_SHORT).show()

        if (currentEngine == Engine.VLC) {
            player?.stop()
            playerView.visibility = View.GONE
            vlcVideoLayout.visibility = View.VISIBLE
            startVlcUrl(url)
            scheduleOverlayAutoHide()
        } else {
            vlcPlayer?.stop()
            vlcVideoLayout.visibility = View.GONE
            playerView.visibility = View.VISIBLE
            startMedia3Url(url, resumeMs)
        }
    }

    private fun setupBottomChannelList() {
        recyclerChannels.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)

        channelAdapter = BottomChannelAdapter(
            titles = playlistTitles,
            activeIndex = currentIndex,
            onSelect = { selectedIdx ->
                saveCurrentPosition()
                playChannelAt(selectedIdx, keepEngine = true, resumeMs = 0L)
                hideControlsOverlay()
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
        @Suppress("DEPRECATION")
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
            KeyEvent.KEYCODE_BACK -> {
                if (isOverlayVisible) {
                    hideControlsOverlay()
                    return true
                }
            }
            KeyEvent.KEYCODE_CHANNEL_UP -> {
                switchChannel(1)
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                switchChannel(-1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (!isAnyTopButtonFocused()) {
                    focusTopBar()
                    return true
                }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (isAnyTopButtonFocused() && playlistTitles.size > 1) {
                    setOverlayVisibility(visible = true, syncMedia3Controller = true)
                    recyclerChannels.requestFocus()
                    return true
                }
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!isAnyTopButtonFocused() && !recyclerChannels.hasFocus()) {
                    switchChannel(1)
                    return true
                }
                scheduleOverlayAutoHide()
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (!isAnyTopButtonFocused() && !recyclerChannels.hasFocus()) {
                    switchChannel(-1)
                    return true
                }
                scheduleOverlayAutoHide()
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (!isOverlayVisible) {
                    setOverlayVisibility(visible = true, syncMedia3Controller = true)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onPause() {
        saveCurrentPosition()
        mainHandler.removeCallbacks(hideOverlayRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        saveCurrentPosition()
        mainHandler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        vlcPlayer?.stop()
        vlcPlayer?.detachViews()
        vlcPlayer?.release()
        vlcPlayer = null
        libVlc?.release()
        libVlc = null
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
            holder.itemView.isFocusable = true
            holder.itemView.isFocusableInTouchMode = true
            holder.tvTitle.setBackgroundColor(
                if (isSelected) Color.parseColor("#1976D2") else Color.parseColor("#CC1E2229")
            )
            holder.itemView.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) {
                    v.scaleX = 1.08f
                    v.scaleY = 1.08f
                    holder.tvTitle.setBackgroundColor(Color.parseColor("#FFD700"))
                    holder.tvTitle.setTextColor(Color.parseColor("#111111"))
                } else {
                    v.scaleX = 1.0f
                    v.scaleY = 1.0f
                    holder.tvTitle.setBackgroundColor(
                        if (position == activeIndex) Color.parseColor("#1976D2") else Color.parseColor("#CC1E2229")
                    )
                    holder.tvTitle.setTextColor(Color.parseColor("#FFFFFF"))
                }
            }
            holder.itemView.setOnClickListener { onSelect(position) }
        }

        override fun getItemCount(): Int = titles.size
    }
}
