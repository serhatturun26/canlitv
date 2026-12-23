                    if (showDrawerInPlayer) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (isTv) Modifier.focusGroup() else Modifier)
                                .onPreviewKeyEvent { ev ->
                                    if (isTv && ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                        when (ev.nativeKeyEvent.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_RIGHT -> true
                                            else -> false
                                        }
                                    } else false
                                }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .width(if (isTv) 360.dp else 300.dp)
                                    .background(Color(0xE61A1D1B))
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AdaptiveFocusableBox(
                                        isTv = isTv,
                                        modifier = Modifier.size(44.dp),
                                        focusRequester = if (isTv) drawerBackFocus else null,
                                        onClick = { showDrawerInPlayer = false }
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White)
                                    }
                                    val drawerTitle = when (playerMode) {
                                        PlayerMediaMode.LIVE -> "Canlı Kanallar"
                                        PlayerMediaMode.SERIES -> "Bölümler"
                                        PlayerMediaMode.VOD -> "Filmler"
                                    }
                                    Text(
                                        text = drawerTitle,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.padding(start = 8.dp)
                                    )
                                }

                                when (playerMode) {
                                    PlayerMediaMode.LIVE -> LazyColumn(
                                        state = drawerLiveListState,
                                        contentPadding = PaddingValues(vertical = 4.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        items(
                                            count = liveStreams.size,
                                            key = { idx -> liveStreams[idx].streamId },
                                            contentType = { "drawer_live_row" }
                                        ) { idx ->
                                            val ch = liveStreams[idx]
                                            val epg = epgByStreamId[ch.streamId]
                                            AdaptiveListRow(
                                                isTv = isTv,
                                                selected = idx == currentLiveIndex,
                                                onClick = {
                                                    showDrawerInPlayer = false
                                                    playLive(ch, idx)
                                                }
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(64.dp)
                                                        .height(40.dp)
                                                        .clip(RoundedCornerShape(3.dp))
                                                        .background(Color(0xFF2B2B2B))
                                                ) {
                                                    LogoBox(ch.streamIcon, ch.name, 40.dp, true)
                                                }
                                                Spacer(Modifier.width(10.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(ch.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(
                                                        text = epg.orEmpty().ifBlank { " " },
                                                        color = Color(0xFFD1D5DB),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color(0xFFCBD5E1))
                                            }
                                        }
                                    }

                                    PlayerMediaMode.SERIES -> {
                                        val serieName = selectedSeries?.name ?: "Dizi"
                                        LazyColumn(state = drawerSeriesListState, modifier = Modifier.weight(1f)) {
                                            items(
                                                count = flatSeriesEpisodes.size,
                                                key = { idx -> flatSeriesEpisodes[idx].second.id },
                                                contentType = { "drawer_series_row" }
                                            ) { idx ->
                                                val (seasonKey, ep) = flatSeriesEpisodes[idx]
                                                val epTitle = ep.title.ifBlank {
                                                    "$serieName | S${seasonKey.padStart(2, '0')}E${ep.episodeNum.toString().padStart(2, '0')}"
                                                }
                                                val epThumb = ep.movieImage?.takeIf { it.isNotBlank() }
                                                    ?: ep.info?.movieImage?.takeIf { it.isNotBlank() }
                                                    ?: ep.info?.image?.takeIf { it.isNotBlank() }
                                                    ?: selectedSeriesMeta?.cover?.takeIf { it.isNotBlank() }
                                                    ?: selectedSeries?.cover
                                                AdaptiveListRow(
                                                    isTv = isTv,
                                                    selected = idx == currentEpisodeFlatIndex,
                                                    onClick = {
                                                        showDrawerInPlayer = false
                                                        playEpisode(serieName, seasonKey, ep, idx)
                                                    }
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .width(64.dp)
                                                            .height(44.dp)
                                                            .clip(RoundedCornerShape(3.dp))
                                                            .background(Color(0xFF2B2B2B))
                                                    ) {
                                                        LogoBox(epThumb, serieName, 44.dp, true)
                                                    }
                                                    Spacer(Modifier.width(10.dp))
                                                    Text(epTitle, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                }
                                            }
                                        }
                                    }

                                    PlayerMediaMode.VOD -> LazyColumn(state = drawerVodListState, modifier = Modifier.weight(1f)) {
                                        items(
                                            count = vodStreams.size,
                                            key = { idx -> vodStreams[idx].streamId },
                                            contentType = { "drawer_vod_row" }
                                        ) { idx ->
                                            val v = vodStreams[idx]
                                            AdaptiveListRow(
                                                isTv = isTv,
                                                selected = idx == currentVodIndex,
                                                onClick = {
                                                    showDrawerInPlayer = false
                                                    playVod(v, idx)
                                                }
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(44.dp)
                                                        .height(48.dp)
                                                        .clip(RoundedCornerShape(3.dp))
                                                        .background(Color(0xFF2B2B2B))
                                                ) {
                                                    LogoBox(v.streamIcon, v.name, 48.dp, true)
                                                }
                                                Spacer(Modifier.width(10.dp))
                                                Text(v.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                            Box(modifier = Modifier.weight(1f).fillMaxHeight().clickable { showDrawerInPlayer = false })
                        }
                    }
