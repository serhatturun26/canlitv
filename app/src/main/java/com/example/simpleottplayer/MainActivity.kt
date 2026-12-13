package com.example.simpleottplayer

import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.SeekBar
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.simpleottplayer.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ChannelItem(
    val name: String,
    val streamUrl: String,
    val group: String,
    var isFavorite: Boolean = false,
    val posterUrl: String? = null
)

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var exoPlayer: ExoPlayer? = null
    private var cardAdapter: PlayerChannelCardAdapter? = null

    private val channels = mutableListOf<ChannelItem>()
    private var currentChannel: ChannelItem? = null
    private var currentIndex: Int = -1
    private var isOsdVisible: Boolean = true
    private var isLocked: Boolean = false
    private var isScrubbing: Boolean = false
    private var aspectIndex: Int = 0
    private val aspectModes = listOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT to "Otomatik (Tam)",
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Yakınlaştır",
        AspectRatioFrameLayout.RESIZE_MODE_FILL to "Doldur"
    )

    private val handler = Handler(Looper.getMainLooper())
    private val hideOsdRunnable = Runnable {
        if (!isLocked && !isScrubbing) setOsdVisible(false)
    }
    private val tickRunnable = object : Runnable {
        override fun run() {
            updateClockAndTimeline()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        initPlayer()
        setupCards()
        setupControls()
        setupBack()
        restoreLastPlaylist()

        setOsdVisible(true)
        handler.post(tickRunnable)
    }

    private fun initPlayer() {
        exoPlayer = ExoPlayer.Builder(this).build().also { player ->
            binding.playerView.player = player
            binding.playerView.resizeMode = aspectModes[aspectIndex].first
            player.addListener(object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        val tag = if (videoSize.height >= 1080) "1080p FHD" else "${videoSize.height}p"
                        binding.tvBadgeQuality.text = tag
                    }
                }

                override fun onTracksChanged(tracks: Tracks) {
                    for (group in tracks.groups) {
                        if (group.type == C.TRACK_TYPE_AUDIO && group.isSelected) {
                            for (i in 0 until group.length) {
                                if (group.isTrackSelected(i)) {
                                    val fmt: Format = group.getTrackFormat(i)
                                    val lang = (fmt.language ?: "TR").uppercase(Locale.ROOT)
                                    val ch = if (fmt.channelCount > 0) "${fmt.channelCount / 2.0}" else "2.0"
                                    binding.tvBadgeAudio.text = "$lang AAC $ch"
                                    return
                                }
                            }
                        }
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    binding.btnPlayPause.text = if (isPlaying) "⏸ Duraklat" else "▶ Oynat"
                }

                override fun onPlayerError(error: PlaybackException) {
                    binding.tvBadgeLive.text = "● BAĞLANTI HATASI"
                }
            })
        }
    }

    private fun setupCards() {
        binding.rvChannelCards.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        cardAdapter = PlayerChannelCardAdapter(channels) { item, index ->
            playChannel(item, index)
            resetOsdTimer()
        }
        binding.rvChannelCards.adapter = cardAdapter
    }

    private fun setupControls() {
        binding.playerView.setOnClickListener {
            if (!isLocked) {
                setOsdVisible(!isOsdVisible)
            }
        }
        binding.playerOsdOverlay.setOnClickListener {
            if (!isLocked) {
                setOsdVisible(false)
            }
        }

        binding.btnBack.setOnClickListener { finish() }

        binding.btnLock.setOnClickListener {
            isLocked = true
            setOsdVisible(false)
            binding.btnUnlockScreen.visibility = View.VISIBLE
        }
        binding.btnUnlockScreen.setOnClickListener {
            isLocked = false
            binding.btnUnlockScreen.visibility = View.GONE
            setOsdVisible(true)
        }

        binding.btnAspect.setOnClickListener {
            cycleAspectMode()
            resetOsdTimer()
        }
        binding.btnScaleMode.setOnClickListener {
            cycleAspectMode()
            resetOsdTimer()
        }

        binding.btnSettings.setOnClickListener {
            showPlaylistDialog()
            resetOsdTimer()
        }

        binding.btnPlayPause.setOnClickListener {
            exoPlayer?.let { p -> if (p.isPlaying) p.pause() else p.play() }
            resetOsdTimer()
        }

        binding.btnChannelList.setOnClickListener {
            showChannelListDialog()
            resetOsdTimer()
        }

        binding.btnEpg.setOnClickListener {
            val ch = currentChannel
            AlertDialog.Builder(this)
                .setTitle(ch?.name ?: "Canlı Yayın")
                .setMessage("Kategori: ${ch?.group ?: "-"}\nDurum: Canlı Akış")
                .setPositiveButton("Tamam", null)
                .show()
            resetOsdTimer()
        }

        binding.btnSubtitle.setOnClickListener {
            showAudioSubtitleDialog()
            resetOsdTimer()
        }

        binding.btnVideoPro.setOnClickListener {
            binding.tvBadgeQuality.text = "1080p FHD PRO"
            resetOsdTimer()
        }

        binding.btnAudioPro.setOnClickListener {
            binding.tvBadgeAudio.text = "TR AUDIO PRO"
            resetOsdTimer()
        }

        binding.btnSpeed.setOnClickListener {
            val p = exoPlayer ?: return@setOnClickListener
            val nextSpeed = if (p.playbackParameters.speed < 1.25f) 1.25f else 1.0f
            p.setPlaybackSpeed(nextSpeed)
            binding.btnSpeed.text = if (nextSpeed > 1f) "⚡ ${nextSpeed}x" else "⚡ Kare Hızlandırma"
            resetOsdTimer()
        }

        binding.seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) resetOsdTimer()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isScrubbing = true
                handler.removeCallbacks(hideOsdRunnable)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isScrubbing = false
                val p = exoPlayer
                if (p != null && p.duration > 0 && p.duration != C.TIME_UNSET) {
                    val target = (((seekBar?.progress ?: 0) / 1000.0) * p.duration).toLong()
                    p.seekTo(target)
                }
                resetOsdTimer()
            }
        })
    }

    private fun cycleAspectMode() {
        aspectIndex = (aspectIndex + 1) % aspectModes.size
        val (mode, label) = aspectModes[aspectIndex]
        binding.playerView.resizeMode = mode
        binding.btnScaleMode.text = "⛶ $label"
    }

    private fun playChannel(channel: ChannelItem, index: Int) {
        currentChannel = channel
        currentIndex = index
        cardAdapter?.setActiveUrl(channel.streamUrl)
        if (index >= 0) {
            binding.rvChannelCards.scrollToPosition(index)
        }
        binding.tvBadgeLive.text = "● CANLI"

        exoPlayer?.apply {
            setMediaItem(MediaItem.fromUri(channel.streamUrl))
            prepare()
            playWhenReady = true
        }
    }

    private fun showChannelListDialog() {
        if (channels.isEmpty()) {
            showPlaylistDialog()
            return
        }
        val names = channels.mapIndexed { idx, ch -> "${idx + 1}. ${ch.name}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Kanal Listesi")
            .setItems(names) { _, which ->
                playChannel(channels[which], which)
            }
            .setNeutralButton("M3U Yükle") { _, _ -> showPlaylistDialog() }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showPlaylistDialog() {
        val prefs = getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
        val input = EditText(this).apply {
            hint = "https://.../liste.m3u8"
            setText(prefs.getString("m3u_url", ""))
        }
        AlertDialog.Builder(this)
            .setTitle("M3U / M3U8 Liste")
            .setView(input)
            .setPositiveButton("Yükle") { _, _ ->
                val url = input.text.toString().trim()
                if (url.isNotEmpty()) {
                    prefs.edit().putString("m3u_url", url).apply()
                    loadM3u(url)
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showAudioSubtitleDialog() {
        val p = exoPlayer ?: return
        val items = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        for (group in p.currentTracks.groups) {
            if (group.type == C.TRACK_TYPE_AUDIO || group.type == C.TRACK_TYPE_TEXT) {
                val tag = if (group.type == C.TRACK_TYPE_AUDIO) "Ses" else "Altyazı"
                for (i in 0 until group.length) {
                    val fmt = group.getTrackFormat(i)
                    val label = "$tag: ${fmt.label ?: fmt.language ?: "Bilinmeyen"}"
                    items.add(label)
                    actions.add {
                        val builder = p.trackSelectionParameters.buildUpon()
                        builder.setTrackTypeDisabled(group.type, false)
                        p.trackSelectionParameters = builder.build()
                    }
                }
            }
        }

        if (items.isEmpty()) {
            binding.tvBadgeAudio.text = "TR AAC 2.0"
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Ses ve Altyazı")
            .setItems(items.toTypedArray()) { _, which -> actions[which]() }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun loadM3u(url: String) {
        lifecycleScope.launch {
            try {
                val raw = withContext(Dispatchers.IO) { URL(url).readText() }
                val parsed = withContext(Dispatchers.Default) { M3uParser.parse(raw) }
                if (parsed.isNotEmpty()) {
                    channels.clear()
                    channels.addAll(parsed)
                    cardAdapter?.notifyDataSetChanged()
                    playChannel(channels.first(), 0)
                }
            } catch (_: Exception) {
                binding.tvBadgeLive.text = "● LİSTE HATASI"
            }
        }
    }

    private fun restoreLastPlaylist() {
        val url = getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
            .getString("m3u_url", null)
        if (!url.isNullOrBlank()) {
            loadM3u(url)
        }
    }

    private fun setOsdVisible(visible: Boolean) {
        isOsdVisible = visible
        binding.playerOsdOverlay.visibility = if (visible) View.VISIBLE else View.GONE
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (visible) {
            controller.show(WindowInsetsCompat.Type.systemBars())
            updateClockAndTimeline()
            resetOsdTimer()
        } else {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            handler.removeCallbacks(hideOsdRunnable)
        }
    }

    private fun resetOsdTimer() {
        handler.removeCallbacks(hideOsdRunnable)
        if (isOsdVisible && !isLocked && !isScrubbing) {
            handler.postDelayed(hideOsdRunnable, 7_000L)
        }
    }

    private fun updateClockAndTimeline() {
        binding.tvClock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        val p = exoPlayer ?: return
        if (p.duration > 0 && p.duration != C.TIME_UNSET && !p.isCurrentMediaItemLive) {
            val pos = p.currentPosition.coerceIn(0L, p.duration)
            binding.tvElapsed.text = formatMs(pos)
            binding.tvDuration.text = formatMs(p.duration)
            if (!isScrubbing) {
                binding.seekBar.progress = ((pos.toDouble() / p.duration) * 1000.0).toInt()
            }
        } else {
            binding.tvElapsed.text = formatMs(p.currentPosition)
            binding.tvDuration.text = "CANLI"
            if (!isScrubbing) binding.seekBar.progress = 1000
        }
    }

    private fun formatMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val min = totalSec / 60L
        val sec = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d", min, sec)
    }

    private fun setupBack() {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isLocked) return
                if (isOsdVisible) {
                    setOsdVisible(false)
                } else {
                    finish()
                }
            }
        })
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        exoPlayer?.release()
        exoPlayer = null
    }
}
