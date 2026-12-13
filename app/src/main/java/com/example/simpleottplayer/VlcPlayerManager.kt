package com.example.simpleottplayer

import android.content.Context
import android.net.Uri
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

class VlcPlayerManager(context: Context) {

    private val libVLC: LibVLC
    private val mediaPlayer: MediaPlayer

    init {
        val options = arrayListOf(
            "--no-drop-late-frames",
            "--no-skip-frames",
            "--rtsp-tcp",
            "--network-caching=2500",
            "--live-caching=2500",
            "--file-caching=2500",
            "--clock-jitter=0",
            "--clock-synchro=0",
            "--avcodec-hw=any",
            "--avcodec-fast",
            "--audio-time-stretch",
            "--aout=opensles,android_audiotrack"
        )
        libVLC = LibVLC(context.applicationContext, options)
        mediaPlayer = MediaPlayer(libVLC)
    }

    fun attachView(videoLayout: VLCVideoLayout) {
        mediaPlayer.attachViews(videoLayout, null, false, false)
    }

    fun play(url: String) {
        try {
            mediaPlayer.stop()
            val media = Media(libVLC, Uri.parse(url)).apply {
                setHWDecoderEnabled(true, false)
                addOption(":network-caching=2500")
                addOption(":live-caching=2500")
                addOption(":clock-jitter=0")
                addOption(":clock-synchro=0")
            }
            mediaPlayer.media = media
            media.release()
            mediaPlayer.play()
        } catch (_: Throwable) {
        }
    }

    fun pause() {
        try {
            if (mediaPlayer.isPlaying) {
                mediaPlayer.pause()
            } else {
                mediaPlayer.play()
            }
        } catch (_: Throwable) {
        }
    }

    fun stop() {
        try {
            mediaPlayer.stop()
        } catch (_: Throwable) {
        }
    }

    fun release() {
        try {
            mediaPlayer.stop()
            mediaPlayer.detachViews()
            mediaPlayer.release()
            libVLC.release()
        } catch (_: Throwable) {
        }
    }
}
