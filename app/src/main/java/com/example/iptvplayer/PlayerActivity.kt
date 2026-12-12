package com.example.iptvplayer

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import android.widget.ProgressBar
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class EpgEntry(
    val title: String,
    val slotText: String,
    val durationText: String
)

class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private lateinit var rootContainer: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var tvOverlayPanel: LinearLayout
    private lateinit var previewHost: FrameLayout
    private lateinit var infoCard: LinearLayout
    private lateinit var epgPane: LinearLayout

    private lateinit var tvClock: TextView
    private lateinit var tvChannelTitle: TextView
    private lateinit var tvNowProgram: TextView
    private lateinit var tvNextProgram: TextView
    private lateinit var tvStartTime: TextView
    private lateinit var tvEndTime: TextView
    private lateinit var tvElapsed: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnPlayPause: Button
    private lateinit var btnFullToggle: Button
    private lateinit var btnTabLive: Button
    private lateinit var btnTabArchive: Button
    private lateinit var epgListView: ListView

    private var channelNames: ArrayList<String> = arrayListOf()
    private var channelUrls: ArrayList<String> = arrayListOf()
    private var contentType = "live"
    private var activeIndex = 0
    private var isTvOverlayVisible = false
    private var isArchiveTab = false
    private var lastToggleTime = 0L
    private val favorites = mutableSetOf<String>()

    private val uiHandler = Handler(Looper.getMainLooper())
    private val clockTicker = object : Runnable {
        override fun run() {
            val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
            tvClock.text = sdf.format(Date())
            if (player?.isPlaying == true) {
                val posSec = ((player?.currentPosition ?: 0L) / 1000L).coerceAtLeast(0L)
                val hh = posSec / 3600L
                val mm = (posSec % 3600L) / 60L
                val ss = posSec % 60L
                tvElapsed.text = String.format(Locale.getDefault(), "%02d:%02d:%02d", hh, mm, ss)
                val progress = ((posSec % 900L) * 100L / 900L).toInt().coerceIn(5, 95)
                progressBar.progress = progress
            }
            uiHandler.postDelayed(this, 1000L)
        }
    }

    private val isLiveContent: Boolean
        get() = contentType == "live"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableImmersiveFullScreen()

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

        rootContainer = FrameLayout(this).apply {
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
            isClickable = isLiveContent
            isFocusable = true
            if (isLiveContent) {
                setOnClickListener { toggleTvOverlayDebounced() }
            }
        }

        buildTvOverlay(initialTitle)

        rootContainer.addView(playerView)
        rootContainer.addView(tvOverlayPanel)
        setContentView(rootContainer)

        if (initialUrl.isEmpty()) {
            Toast.makeText(this, "$initialTitle: Yayın linki boş", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        playStream(initialTitle, initialUrl)
    }

    private fun buildTvOverlay(initialTitle: String) {
        tvOverlayPanel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#222342"))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val leftPane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.05f)
            setBackgroundColor(Color.parseColor("#181931"))
        }

        previewHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1.0f
            )
            setBackgroundColor(Color.BLACK)
        }

        tvClock = TextView(this).apply {
            text = "02:24"
            setTextColor(Color.WHITE)
            textSize = 14f
            setBackgroundColor(Color.parseColor("#88000000"))
            setPadding(14, 6, 14, 6)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                topMargin = 10
                leftMargin = 10
            }
        }

        btnFullToggle = Button(this).apply {
            text = "⛶ Tam Ekran"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#CC393B63"))
            textSize = 12f
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                topMargin = 10
                rightMargin = 10
            }
            setOnClickListener { hideTvOverlay() }
        }

        previewHost.addView(tvClock)
        previewHost.addView(btnFullToggle)

        infoCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#35385E"))
            setPadding(16, 12, 16, 12)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        tvChannelTitle = TextView(this).apply {
            text = initialTitle
            setTextColor(Color.WHITE)
            textSize = 15f
        }

        tvNowProgram = TextView(this).apply {
            text = "Canlı Yayın"
            setTextColor(Color.parseColor("#E8D8B5"))
            textSize = 13f
            setPadding(0, 4, 0, 2)
        }

        tvNextProgram = TextView(this).apply {
            text = "Sonraki Program"
            setTextColor(Color.parseColor("#C6C8E3"))
            textSize = 12f
        }

        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 8, 0, 4)
        }

        tvStartTime = TextView(this).apply {
            text = "02:00"
            setTextColor(Color.parseColor("#C6C8E3"))
            textSize = 11f
        }

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            layoutParams = LinearLayout.LayoutParams(0, 10, 1f).apply {
                leftMargin = 10
                rightMargin = 10
            }
            max = 100
            progress = 35
        }

        tvEndTime = TextView(this).apply {
            text = "03:30"
            setTextColor(Color.parseColor("#C6C8E3"))
            textSize = 11f
        }

        tvElapsed = TextView(this).apply {
            text = "00:00:00"
            setTextColor(Color.parseColor("#E8D8B5"))
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = 10 }
        }

        timeRow.addView(tvStartTime)
        timeRow.addView(progressBar)
        timeRow.addView(tvEndTime)
        timeRow.addView(tvElapsed)

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 8, 0, 0)
        }

        btnPlayPause = Button(this).apply {
            text = "❚❚"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#4D5185"))
            layoutParams = LinearLayout.LayoutParams(96, 76).apply { rightMargin = 12 }
            setOnClickListener {
                player?.let { exo ->
                    if (exo.isPlaying) {
                        exo.pause()
                        text = "▶"
                    } else {
                        exo.play()
                        text = "❚❚"
                    }
                }
            }
        }

        val btnPrev = Button(this).apply {
            text = "⏮"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#2A2C4B"))
            layoutParams = LinearLayout.LayoutParams(76, 76).apply { rightMargin = 8 }
            setOnClickListener { switchChannel((activeIndex - 1 + channelUrls.size) % channelUrls.size) }
        }

        val btnFav = Button(this).apply {
            text = "♡"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#2A2C4B"))
            layoutParams = LinearLayout.LayoutParams(76, 76).apply { rightMargin = 8 }
            setOnClickListener {
                val chName = channelNames.getOrNull(activeIndex) ?: return@setOnClickListener
                if (favorites.contains(chName)) {
                    favorites.remove(chName)
                    text = "♡"
                } else {
                    favorites.add(chName)
                    text = "♥"
                }
            }
        }

        val btnNext = Button(this).apply {
            text = "⏭"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#2A2C4B"))
            layoutParams = LinearLayout.LayoutParams(76, 76).apply { rightMargin = 8 }
            setOnClickListener { switchChannel((activeIndex + 1) % channelUrls.size) }
        }

        val btnClose = Button(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#2A2C4B"))
            layoutParams = LinearLayout.LayoutParams(76, 76)
            setOnClickListener { hideTvOverlay() }
        }

        actionRow.addView(btnPlayPause)
        actionRow.addView(btnPrev)
        actionRow.addView(btnFav)
        actionRow.addView(btnNext)
        actionRow.addView(btnClose)

        infoCard.addView(tvChannelTitle)
        infoCard.addView(tvNowProgram)
        infoCard.addView(tvNextProgram)
        infoCard.addView(timeRow)
        infoCard.addView(actionRow)

        leftPane.addView(previewHost)
        leftPane.addView(infoCard)

        epgPane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.0f)
            setBackgroundColor(Color.parseColor("#282A4A"))
        }

        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                96
            )
        }

        btnTabLive = Button(this).apply {
            text = "Canlı"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#4D5185"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener {
                isArchiveTab = false
                styleEpgTabs()
                bindEpgList()
            }
        }

        btnTabArchive = Button(this).apply {
            text = "Arşiv"
            setTextColor(Color.parseColor("#C6C8E3"))
            setBackgroundColor(Color.parseColor("#20223D"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener {
                isArchiveTab = true
                styleEpgTabs()
                bindEpgList()
            }
        }

        tabBar.addView(btnTabLive)
        tabBar.addView(btnTabArchive)

        epgListView = ListView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            dividerHeight = 2
            choiceMode = ListView.CHOICE_MODE_SINGLE
            setOnItemClickListener { _, _, position, _ ->
                if (position in channelUrls.indices) {
                    switchChannel(position)
                    hideTvOverlay()
                }
            }
        }

        styleEpgTabs()
        bindEpgList()

        epgPane.addView(tabBar)
        epgPane.addView(epgListView)

        tvOverlayPanel.addView(leftPane)
        tvOverlayPanel.addView(epgPane)
    }

    private fun styleEpgTabs() {
        if (!isArchiveTab) {
            btnTabLive.setBackgroundColor(Color.parseColor("#4D5185"))
            btnTabLive.setTextColor(Color.WHITE)
            btnTabArchive.setBackgroundColor(Color.parseColor("#20223D"))
            btnTabArchive.setTextColor(Color.parseColor("#C6C8E3"))
        } else {
            btnTabArchive.setBackgroundColor(Color.parseColor("#4D5185"))
            btnTabArchive.setTextColor(Color.WHITE)
            btnTabLive.setBackgroundColor(Color.parseColor("#20223D"))
            btnTabLive.setTextColor(Color.parseColor("#C6C8E3"))
        }
    }

    private fun bindEpgList() {
        val entries = channelNames.mapIndexed { idx, name ->
            val slot = if (idx == 0) "Şimdi / 02:00 - 03:30" else "Bugün / ${"%02d".format((idx + 2) % 24)}:00 - ${"%02d".format((idx + 3) % 24)}:30"
            val duration = if (isArchiveTab) "1 saat 30 dakika" else ""
            EpgEntry(name, slot, duration)
        }

        tvChannelTitle.text = channelNames.getOrNull(activeIndex) ?: "Yayın"
        tvNowProgram.text = entries.getOrNull(activeIndex)?.title ?: "Canlı Yayın"
        tvNextProgram.text = entries.getOrNull((activeIndex + 1) % entries.size.coerceAtLeast(1))?.title ?: ""

        epgListView.adapter = object : ArrayAdapter<EpgEntry>(
            this@PlayerActivity,
            android.R.layout.simple_list_item_2,
            android.R.id.text1,
            entries
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = LinearLayout(this@PlayerActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(18, 14, 18, 14)
                    setBackgroundColor(
                        if (position == activeIndex) Color.parseColor("#3B3F6B")
                        else Color.TRANSPARENT
                    )
                }

                val textCol = LinearLayout(this@PlayerActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }

                val t1 = TextView(this@PlayerActivity).apply {
                    text = entries[position].title
                    setTextColor(Color.WHITE)
                    textSize = 14f
                }

                val t2 = TextView(this@PlayerActivity).apply {
                    text = entries[position].slotText
                    setTextColor(Color.parseColor("#C6C8E3"))
                    textSize = 11f
                }

                textCol.addView(t1)
                textCol.addView(t2)
                row.addView(textCol)

                if (entries[position].durationText.isNotEmpty()) {
                    val durView = TextView(this@PlayerActivity).apply {
                        text = entries[position].durationText
                        setTextColor(Color.parseColor("#E8D8B5"))
                        textSize = 11f
                    }
                    row.addView(durView)
                }

                return row
            }
        }
    }

    private fun attachPlayerToPreview() {
        (playerView.parent as? ViewGroup)?.removeView(playerView)
        previewHost.addView(playerView, 0)
    }

    private fun attachPlayerToFullScreen() {
        (playerView.parent as? ViewGroup)?.removeView(playerView)
        rootContainer.addView(playerView, 0)
    }

    private fun showTvOverlay() {
        if (!isLiveContent) return
        isTvOverlayVisible = true
        attachPlayerToPreview()
        tvOverlayPanel.visibility = View.VISIBLE
        bindEpgList()
        epgListView.requestFocus()
        epgListView.setSelection(activeIndex)
    }

    private fun hideTvOverlay() {
        isTvOverlayVisible = false
        tvOverlayPanel.visibility = View.GONE
        attachPlayerToFullScreen()
        playerView.requestFocus()
        enableImmersiveFullScreen()
    }

    private fun toggleTvOverlayDebounced() {
        if (!isLiveContent) return
        val now = System.currentTimeMillis()
        if (now - lastToggleTime < 220L) return
        lastToggleTime = now

        if (isTvOverlayVisible) hideTvOverlay() else showTvOverlay()
    }

    private fun switchChannel(index: Int) {
        if (index !in channelUrls.indices) return
        activeIndex = index
        playStream(channelNames[index], channelUrls[index])
        bindEpgList()
        if (isTvOverlayVisible) {
            epgListView.setSelection(activeIndex)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP,
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    if (isLiveContent && channelUrls.isNotEmpty()) {
                        switchChannel((activeIndex + 1) % channelUrls.size)
                        return true
                    }
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    if (isLiveContent && channelUrls.isNotEmpty()) {
                        switchChannel((activeIndex - 1 + channelUrls.size) % channelUrls.size)
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (isLiveContent && !isTvOverlayVisible) {
                        showTvOverlay()
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (isLiveContent && !isTvOverlayVisible) {
                        showTvOverlay()
                        return true
                    }
                }
                KeyEvent.KEYCODE_BACK -> {
                    if (isTvOverlayVisible) {
                        hideTvOverlay()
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
            .setBufferDurationsMs(2_500, 20_000, 1_000, 2_500)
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
                if (::btnPlayPause.isInitialized) btnPlayPause.text = "❚❚"
            }
    }

    override fun onStart() {
        super.onStart()
        uiHandler.post(clockTicker)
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
        uiHandler.removeCallbacks(clockTicker)
        super.onStop()
        player?.release()
        player = null
    }

    override fun onDestroy() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }
}
