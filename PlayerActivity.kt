package com.serhat.iptv

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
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
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var drawerContainer: LinearLayout
    private lateinit var rvDrawerChannels: RecyclerView
    private lateinit var tvNowPlaying: TextView
    private lateinit var btnFavoritePlayer: Button
    private lateinit var btnToggleDrawer: Button
    private lateinit var btnAspectRatio: Button
    private lateinit var btnBackPlayer: Button
    private lateinit var drawerAdapter: ChannelAdapter

    private var currentIndex = 0
    private var aspectModeIndex = 0
    private val resizeModes = listOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT to "ORAN: FIT",
        AspectRatioFrameLayout.RESIZE_MODE_FILL to "ORAN: FILL",
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "ORAN: ZOOM"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        playerView = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            useController = true
            setShowNextButton(true)
            setShowPreviousButton(true)
        }
        root.addView(playerView)

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#B3121212"))
            setPadding(12, 10, 12, 10)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        btnBackPlayer = Button(this).apply {
            text = "← GERİ"
            textSize = 12f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#2A2A2A"))
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { finish() }
        }
        topBar.addView(btnBackPlayer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 96))

        tvNowPlaying = TextView(this).apply {
            text = ""
            textSize = 14f
            setTextColor(Color.parseColor("#FFD600"))
            maxLines = 1
            setPadding(16, 0, 16, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        topBar.addView(tvNowPlaying)

        btnFavoritePlayer = Button(this).apply {
            text = "☆"
            textSize = 14f
            setTextColor(Color.parseColor("#FFD600"))
            setBackgroundColor(Color.parseColor("#262626"))
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { toggleCurrentFavorite() }
        }
        topBar.addView(
            btnFavoritePlayer,
            LinearLayout.LayoutParams(96, 96).apply {
                marginEnd = 10
            }
        )

        btnAspectRatio = Button(this).apply {
            text = resizeModes[0].second
            textSize = 11f
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.parseColor("#FFA000"))
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { cycleAspectRatio() }
        }
        topBar.addView(
            btnAspectRatio,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 96).apply {
                marginEnd = 10
            }
        )

        btnToggleDrawer = Button(this).apply {
            text = "☰ LİSTE"
            textSize = 12f
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.parseColor("#FFD600"))
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { toggleDrawer() }
        }
        topBar.addView(btnToggleDrawer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 96))

        root.addView(topBar)

        drawerContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#E6161616"))
            setPadding(12, 12, 12, 12)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                (resources.displayMetrics.widthPixels * 0.36f).toInt().coerceAtLeast(320),
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.END
            ).apply {
                topMargin = 116
            }
        }

        val tvDrawerHeader = TextView(this).apply {
            text = "KANALLAR / BÖLÜMLER"
            textSize = 14f
            setTextColor(Color.parseColor("#FFD600"))
            setPadding(8, 6, 8, 10)
        }
        drawerContainer.addView(tvDrawerHeader)

        rvDrawerChannels = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@PlayerActivity)
            isFocusable = true
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        drawerContainer.addView(rvDrawerChannels)
        root.addView(drawerContainer)

        setContentView(root)

        val list = ChannelStore.channels
        currentIndex = intent.getIntExtra("INDEX", ChannelStore.activeIndex)
            .coerceIn(0, (list.size - 1).coerceAtLeast(0))

        drawerAdapter = ChannelAdapter(list, currentIndex) { selected ->
            val targetIdx = list.indexOf(selected)
            if (targetIdx >= 0) {
                playAtIndex(targetIdx)
                setDrawerVisible(false)
            }
        }
        rvDrawerChannels.adapter = drawerAdapter

        initPlayer()
        if (list.isNotEmpty()) {
            playAtIndex(currentIndex)
        } else {
            Toast.makeText(this, "Oynatılacak yayın bulunamadı", Toast.LENGTH_SHORT).show()
            finish()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (drawerContainer.visibility == View.VISIBLE) {
                    setDrawerVisible(false)
                } else {
                    finish()
                }
            }
        })
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun initPlayer() {
        val exo = ExoPlayer.Builder(this).build().apply {
            playWhenReady = true
            addListener(object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    Toast.makeText(
                        this@PlayerActivity,
                        "Yayın hatası: ${error.errorCodeName}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            })
        }
        player = exo
        playerView.player = exo
    }

    private fun updateFavoriteButtonState(item: Channel) {
        val fav = FavoritesManager.isFavorite(this, item.streamUrl)
        btnFavoritePlayer.text = if (fav) "★" else "☆"
    }

    private fun toggleCurrentFavorite() {
        val item = ChannelStore.channels.getOrNull(currentIndex) ?: return
        val added = FavoritesManager.toggleFavorite(this, item.streamUrl)
        updateFavoriteButtonState(item)
        Toast.makeText(
            this,
            if (added) "Favorilere eklendi" else "Favorilerden çıkarıldı",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun playAtIndex(index: Int) {
        val list = ChannelStore.channels
        if (list.isEmpty()) return
        val safeIndex = index.coerceIn(0, list.lastIndex)
        currentIndex = safeIndex
        ChannelStore.activeIndex = safeIndex

        val item = list[safeIndex]
        tvNowPlaying.text = "${item.num}. ${item.name}"
        updateFavoriteButtonState(item)
        FavoritesManager.recordRecent(this, item)
        drawerAdapter.updateList(list, safeIndex)

        player?.apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(item.streamUrl)))
            prepare()
            play()
        }
    }

    private fun cycleAspectRatio() {
        aspectModeIndex = (aspectModeIndex + 1) % resizeModes.size
        val (mode, label) = resizeModes[aspectModeIndex]
        playerView.resizeMode = mode
        btnAspectRatio.text = label
        Toast.makeText(this, label, Toast.LENGTH_SHORT).show()
    }

    private fun toggleDrawer() {
        setDrawerVisible(drawerContainer.visibility != View.VISIBLE)
    }

    private fun setDrawerVisible(visible: Boolean) {
        drawerContainer.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible) {
            rvDrawerChannels.scrollToPosition(currentIndex)
            rvDrawerChannels.post {
                val targetHolder = rvDrawerChannels.findViewHolderForAdapterPosition(currentIndex)
                if (targetHolder != null) {
                    targetHolder.itemView.requestFocus()
                } else {
                    rvDrawerChannels.getChildAt(0)?.requestFocus()
                }
            }
        } else {
            playerView.requestFocus()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val drawerOpen = drawerContainer.visibility == View.VISIBLE
            when (event.keyCode) {
                KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_INFO,
                KeyEvent.KEYCODE_GUIDE -> {
                    toggleDrawer()
                    return true
                }
                KeyEvent.KEYCODE_BOOKMARK -> {
                    toggleCurrentFavorite()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> {
                    if (!drawerOpen && (currentFocus == null || currentFocus == playerView)) {
                        toggleDrawer()
                        return true
                    }
                }
                KeyEvent.KEYCODE_CHANNEL_UP,
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    if (ChannelStore.channels.isNotEmpty()) {
                        val nextIdx = (currentIndex + 1) % ChannelStore.channels.size
                        playAtIndex(nextIdx)
                        return true
                    }
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    if (ChannelStore.channels.isNotEmpty()) {
                        val prevIdx = if (currentIndex - 1 < 0) ChannelStore.channels.lastIndex else currentIndex - 1
                        playAtIndex(prevIdx)
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (!drawerOpen && currentFocus == playerView && ChannelStore.channels.isNotEmpty()) {
                        val nextIdx = (currentIndex + 1) % ChannelStore.channels.size
                        playAtIndex(nextIdx)
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (!drawerOpen && currentFocus == playerView && ChannelStore.channels.isNotEmpty()) {
                        val prevIdx = if (currentIndex - 1 < 0) ChannelStore.channels.lastIndex else currentIndex - 1
                        playAtIndex(prevIdx)
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        player?.release()
        player = null
    }
}
