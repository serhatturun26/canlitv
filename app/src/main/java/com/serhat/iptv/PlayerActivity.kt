            val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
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
