AndroidView(
    factory = { ctx: Context ->
        PlayerView(ctx).apply {
            player = exoPlayer
            useController = true
            setFullscreenButtonClickListener { isFull ->
                isFullscreenPlayer = isFull
            }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
    },
    update = { playerView ->
        playerView.setFullscreenButtonClickListener { isFull ->
            isFullscreenPlayer = isFull
        }
    },
    modifier = Modifier.fillMaxSize()
)
