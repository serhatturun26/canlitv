package com.example.simpleottplayer

import android.content.Context
import android.net.Uri
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

class VlcPlayerManager(context: Context) {

    private val libVlc = LibVLC(
        context,
        arrayListOf("--no-drop-late-frames", "--no-skip-frames", "--rtsp-tcp")
    )
    private val mediaPlayer = MediaPlayer(libVlc)

    fun attachView(videoLayout: VLCVideoLayout) {
        mediaPlayer.attachViews(videoLayout, null, false, false)
    }

    fun play(url: String) {
        val media = Media(libVlc, Uri.parse(url)).apply {
            setHWDecoderEnabled(true, false)
            addOption(":network-caching=1500")
        }
        mediaPlayer.media = media
        media.release()
        mediaPlayer.play()
    }

    fun pause() {
        if (mediaPlayer.isPlaying) {
            mediaPlayer.pause()
        }
    }

    fun release() {
        mediaPlayer.stop()
        mediaPlayer.detachViews()
        mediaPlayer.release()
        libVlc.release()
    }
}
