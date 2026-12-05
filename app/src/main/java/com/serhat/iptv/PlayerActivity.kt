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
