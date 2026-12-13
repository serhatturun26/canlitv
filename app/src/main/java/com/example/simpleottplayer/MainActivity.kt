    private fun updateBottomChannelStripVisibilityAndSelection() {
        val showStrip = isPlayerOpen && isOsdVisible && !isScreenLocked &&
            activeTab == SectionTab.LIVE && visibleChannels.isNotEmpty()
        binding.rvBottomChannelStrip.visibility = if (showStrip) View.VISIBLE else View.GONE
        if (showStrip) {
            bottomStripAdapter?.setActiveStreamUrl(currentChannel?.streamUrl)
            bottomStripAdapter?.notifyDataSetChanged()
            if (currentVisibleIndex in visibleChannels.indices) {
                binding.rvBottomChannelStrip.scrollToPosition(currentVisibleIndex)
            }
        }
    }

    private fun playChannel(channel: ChannelItem) {
        if (channel.streamUrl.isBlank()) return
        if (channel.streamUrl.contains("action=get_series_info")) {
            openSeriesEpisodes(channel)
            return
        }
        if (currentChannel != null && currentChannel?.streamUrl != channel.streamUrl) {
            previousChannel = currentChannel
        }
        stopAllPlayersCompletely()
        useVlc = shouldPreferVlcInitially(channel)
        markEpisodeWatched(channel.streamUrl)
        currentVideoWidth = 0
        currentVideoHeight = 0
        currentVideoFps = 0f
        currentVideoCodec = ""
        cancelReconnect()
        setPlayerVisible(true)
        currentChannel = channel
        categoryRowAdapter?.setActiveStreamUrl(channel.streamUrl)
        bottomStripAdapter?.setActiveStreamUrl(channel.streamUrl)
        val idx = visibleChannels.indexOfFirst { it.streamUrl == channel.streamUrl }
        if (idx >= 0) currentVisibleIndex = idx

        if (!isPlayerFullscreen) {
            setPlayerFullscreen(true)
        } else {
            updateBottomChannelStripVisibilityAndSelection()
        }

        val prefix = if (currentVisibleIndex >= 0) "#${currentVisibleIndex + 1} " else ""
        binding.tvCurrentChannel.text = "Oynatılıyor: $prefix${channel.name} (${channel.group})"
        updateOsdControlsState()
        updateOsdStreamStats()
        updateTimelineUi()
        persistSessionState()
        startStreamInternal(channel.streamUrl)
    }
