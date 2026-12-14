package com.serhat.simpleiptv

import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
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
    private lateinit var recyclerChannels: RecyclerView
    private var channelAdapter: BottomChannelAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullScreen()
        setContentView(R.layout.activity_player)

        playerView = findViewById(R.id.playerView)
        recyclerChannels = findViewById(R.id.recyclerPlayerChannels)

        val fallbackUrl = intent.getStringExtra("STREAM_URL") ?: ""
        if (playlistUrls.isEmpty() && fallbackUrl.isNotEmpty()) {
            playlistUrls = listOf(fallbackUrl)
            playlistTitles = listOf(intent.getStringExtra("STREAM_TITLE") ?: "Yayın")
            currentIndex = 0
        }

        setupBottomChannelList()

        // Kontroller açılınca alt kanal şeridini göster, kapanınca gizle
        playerView.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
            recyclerChannels.visibility =
                if (visibility == View.VISIBLE && playlistTitles.size > 1) View.VISIBLE else View.GONE
        })

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("IPTVSmartersPro")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20000)
            .setReadTimeoutMs(30000)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(this).setDataSourceFactory(httpDataSourceFactory)
            )
            .build()
            .also { exo ->
                playerView.player = exo
                exo.playWhenReady = true
                exo.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        val idx = exo.currentMediaItemIndex
                        if (idx in playlistTitles.indices) {
                            currentIndex = idx
                            channelAdapter?.activeIndex = idx
                            channelAdapter?.notifyDataSetChanged()
                            recyclerChannels.scrollToPosition(idx)
                            Toast.makeText(
                                this@PlayerActivity,
                                playlistTitles[idx],
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        Toast.makeText(
                            this@PlayerActivity,
                            "Yayın açılamadı: ${error.errorCodeName}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                })

                if (playlistUrls.isNotEmpty()) {
                    val mediaItems = playlistUrls.map { MediaItem.fromUri(it) }
                    exo.setMediaItems(mediaItems, currentIndex.coerceIn(0, mediaItems.lastIndex), 0L)
                    exo.prepare()
                }
            }
    }

    private fun setupBottomChannelList() {
        recyclerChannels.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)

        channelAdapter = BottomChannelAdapter(
            titles = playlistTitles,
            activeIndex = currentIndex,
            onSelect = { selectedIdx ->
                currentIndex = selectedIdx
                player?.let { exo ->
                    exo.seekTo(selectedIdx, 0L)
                    exo.playWhenReady = true
                }
                channelAdapter?.activeIndex = selectedIdx
                channelAdapter?.notifyDataSetChanged()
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
                player?.seekToNextMediaItem()
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                player?.seekToPreviousMediaItem()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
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
