    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val isDrawerOpen = channelDrawer?.visibility == View.VISIBLE

        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_BUTTON_SELECT,
                KeyEvent.KEYCODE_BUTTON_A -> {
                    if (!isDrawerOpen) {
                        openChannelDrawer()
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_CHANNEL_UP -> {
                    if (!isDrawerOpen) {
                        playChannel(currentIndex + 1)
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    if (!isDrawerOpen) {
                        playChannel(currentIndex - 1)
                        return true
                    }
                }
            }
        }

        return super.dispatchKeyEvent(event)
    }
