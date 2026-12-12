package com.example.iptvplayer

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.iptvplayer.network.StreamItem
import com.example.iptvplayer.network.XtreamClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL

data class SavedPlaylist(
    val name: String,
    val type: String, // "xtream" | "m3u"
    val host: String,
    val user: String,
    val pass: String,
    val m3uUrl: String
)

data class UiTile(
    val title: String,
    val badge: String,
    val posterUrl: String? = null,
    val streamUrl: String? = null,
    val onClick: () -> Unit
)

class MainActivity : AppCompatActivity() {

    private lateinit var recycler: RecyclerView
    private lateinit var etSearch: EditText
    private lateinit var btnPlaylistPicker: Button

    private var currentTab = "live"
    private var host = ""
    private var user = ""
    private var pass = ""
    private var directM3uUrl = ""
    private var savedPlaylists = mutableListOf<SavedPlaylist>()
    private var activePlaylistName = "Varsayılan"

    private var allTiles: List<UiTile> = emptyList()
    private var currentPosterMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullScreen()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                showExitConfirmDialog()
            }
        })

        try {
            setContentView(R.layout.activity_main)
            loadSavedState()

            recycler = findViewById(R.id.recyclerGrid)
            recycler.layoutManager = GridLayoutManager(this, 4)

            val rootLayout = recycler.parent as? ViewGroup
            val topActionRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 14 }
            }

            btnPlaylistPicker = Button(this).apply {
                text = "☰ Liste: $activePlaylistName"
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#141414"))
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = 10 }
                setOnClickListener { showPlaylistManagerDialog() }
            }

            etSearch = EditText(this).apply {
                hint = "Hızlı ara..."
                setTextColor(Color.WHITE)
                setHintTextColor(Color.parseColor("#A3A3A3"))
                setBackgroundColor(Color.parseColor("#141414"))
                setPadding(22, 12, 22, 12)
                maxLines = 1
                setHorizontallyScrolling(true)
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                )
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        applyFilter(s?.toString().orEmpty())
                    }
                    override fun afterTextChanged(s: Editable?) = Unit
                })
            }

            topActionRow.addView(btnPlaylistPicker)
            topActionRow.addView(etSearch)
            rootLayout?.addView(topActionRow, (rootLayout.childCount - 1).coerceAtLeast(0))

            val btnLive = findViewById<Button>(R.id.btnTabLive)
            val btnVod = findViewById<Button>(R.id.btnTabVod)
            val btnSeries = findViewById<Button>(R.id.btnTabSeries)

            fun styleTabs(active: String) {
                currentTab = active
                listOf(btnLive to "live", btnVod to "vod", btnSeries to "series").forEach { (btn, key) ->
                    if (key == active) {
                        btn.setBackgroundColor(Color.WHITE)
                        btn.setTextColor(Color.BLACK)
                    } else {
                        btn.setBackgroundColor(Color.parseColor("#141414"))
                        btn.setTextColor(Color.WHITE)
                    }
                }
                loadCategories()
            }

            btnLive.setOnClickListener { styleTabs("live") }
            btnVod.setOnClickListener { styleTabs("vod") }
            btnSeries.setOnClickListener { styleTabs("series") }
            findViewById<Button>(R.id.btnConfig).setOnClickListener { showConfigDialog() }

            styleTabs("live")
        } catch (e: Throwable) {
            AlertDialog.Builder(this)
                .setTitle("Başlatma Hatası")
                .setMessage("${e.javaClass.simpleName}: ${e.message}")
                .setPositiveButton("Tamam", null)
                .show()
        }
    }

    private fun loadSavedState() {
        val prefs = getSharedPreferences("iptv_prefs", MODE_PRIVATE)
        host = prefs.getString("host", "") ?: ""
        user = prefs.getString("user", "") ?: ""
        pass = prefs.getString("pass", "") ?: ""
        directM3uUrl = prefs.getString("m3u_url", "") ?: ""
        activePlaylistName = prefs.getString("active_playlist", "Varsayılan") ?: "Varsayılan"

        savedPlaylists.clear()
        val rawJson = prefs.getString("playlists_json", "[]") ?: "[]"
        try {
            val arr = JSONArray(rawJson)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                savedPlaylists.add(
                    SavedPlaylist(
                        name = obj.optString("name", "Liste ${i + 1}"),
                        type = obj.optString("type", "xtream"),
                        host = obj.optString("host", ""),
                        user = obj.optString("user", ""),
                        pass = obj.optString("pass", ""),
                        m3uUrl = obj.optString("m3uUrl", "")
                    )
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun persistSavedState() {
        val arr = JSONArray()
        savedPlaylists.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("name", item.name)
                    put("type", item.type)
                    put("host", item.host)
                    put("user", item.user)
                    put("pass", item.pass)
                    put("m3uUrl", item.m3uUrl)
                }
            )
        }
        getSharedPreferences("iptv_prefs", MODE_PRIVATE).edit()
            .putString("host", host)
            .putString("user", user)
            .putString("pass", pass)
            .putString("m3u_url", directM3uUrl)
            .putString("active_playlist", activePlaylistName)
            .putString("playlists_json", arr.toString())
            .apply()
        btnPlaylistPicker.text = "☰ Liste: $activePlaylistName"
    }

    private fun upsertPlaylist(entry: SavedPlaylist) {
        savedPlaylists.removeAll { it.name.equals(entry.name, ignoreCase = true) }
        savedPlaylists.add(0, entry)
        activePlaylistName = entry.name
        host = entry.host
        user = entry.user
        pass = entry.pass
        directM3uUrl = entry.m3uUrl
        persistSavedState()
    }

    private fun showPlaylistManagerDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 12)
        }

        val btnNew = Button(this).apply {
            text = "+ Yeni Xtream / M3U8 Ekle"
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.WHITE)
            setOnClickListener {
                showConfigDialog()
            }
        }
        box.addView(btnNew)

        val labels = savedPlaylists.map { p ->
            val modeTag = if (p.type == "m3u") "M3U8" else "XTREAM"
            val activeMark = if (p.name == activePlaylistName) " ✓" else ""
            "${p.name} [$modeTag]$activeMark"
        }

        val lv = ListView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                420
            ).apply { topMargin = 12 }
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_list_item_1, labels)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Hiremco Portal / Çalma Listeleri")
            .setView(box)
            .setNegativeButton("Kapat", null)
            .create()

        lv.setOnItemClickListener { _, _, position, _ ->
            val selected = savedPlaylists.getOrNull(position) ?: return@setOnItemClickListener
            activePlaylistName = selected.name
            host = selected.host
            user = selected.user
            pass = selected.pass
            directM3uUrl = selected.m3uUrl
            persistSavedState()
            dialog.dismiss()
            if (selected.type == "m3u" && selected.m3uUrl.isNotBlank()) {
                loadDirectM3u(selected.m3uUrl)
            } else {
                loadCategories()
            }
        }

        box.addView(lv)
        dialog.show()
    }

    private fun setGridData(tiles: List<UiTile>, posterGrid: Boolean) {
        allTiles = tiles
        currentPosterMode = posterGrid
        applyFilter(etSearch.text?.toString().orEmpty())
    }

    private fun applyFilter(query: String) {
        val trimmed = query.trim().lowercase()
        val filtered = if (trimmed.isEmpty()) {
            allTiles
        } else {
            allTiles.filter { tile ->
                tile.title.startsWith("⬅") || tile.title.lowercase().contains(trimmed)
            }
        }
        recycler.adapter = TileAdapter(filtered, isPosterGrid = currentPosterMode)
    }

    private fun showExitConfirmDialog() {
        AlertDialog.Builder(this)
            .setTitle("Çıkış")
            .setMessage("Programdan çıkmak istiyor musunuz?")
            .setPositiveButton("Evet") { _, _ ->
                finishAffinity()
            }
            .setNegativeButton("Hayır", null)
            .show()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveFullScreen()
    }

    private fun enableImmersiveFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        ViewCompat.requestApplyInsets(window.decorView)
    }

    private fun showConfigDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 24, 40, 12)
        }

        val etName = EditText(this).apply {
            hint = "Liste Adı (Örn: Ana Portal)"
            setText(activePlaylistName)
        }
        val etHost = EditText(this).apply {
            hint = "Xtream URL (http://sunucu:8080)"
            setText(host)
        }
        val etUser = EditText(this).apply {
            hint = "Kullanıcı adı"
            setText(user)
        }
        val etPass = EditText(this).apply {
            hint = "Şifre"
            setText(pass)
        }
        val etM3u = EditText(this).apply {
            hint = "Doğrudan .m3u / .m3u8 linki"
            setText(directM3uUrl)
        }

        box.addView(etName)
        box.addView(etHost)
        box.addView(etUser)
        box.addView(etPass)
        box.addView(etM3u)

        AlertDialog.Builder(this)
            .setTitle("Xtream veya M3U8 Bağlantısı")
            .setView(box)
            .setPositiveButton("Xtream Kaydet") { _, _ ->
                val pName = etName.text.toString().trim().ifEmpty { "Xtream Portal" }
                val pHost = etHost.text.toString().trim()
                val pUser = etUser.text.toString().trim()
                val pPass = etPass.text.toString().trim()
                upsertPlaylist(
                    SavedPlaylist(
                        name = pName,
                        type = "xtream",
                        host = pHost,
                        user = pUser,
                        pass = pPass,
                        m3uUrl = directM3uUrl
                    )
                )
                loadCategories()
            }
            .setNeutralButton("M3U8 Aç") { _, _ ->
                val url = etM3u.text.toString().trim()
                if (url.isNotEmpty()) {
                    val pName = etName.text.toString().trim().ifEmpty { "M3U8 Liste" }
                    upsertPlaylist(
                        SavedPlaylist(
                            name = pName,
                            type = "m3u",
                            host = host,
                            user = user,
                            pass = pass,
                            m3uUrl = url
                        )
                    )
                    loadDirectM3u(url)
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun loadCategories() {
        etSearch.setText("")
        if (host.isBlank() || user.isBlank() || pass.isBlank()) {
            val sampleChannels = listOf(
                "001  HLS Test Yayını 1" to "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
                "002  HLS Test Yayını 2" to "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8"
            )
            val tiles = mutableListOf<UiTile>()
            tiles.add(UiTile("Xtream / M3U8 Ayarla", "AYAR") { showConfigDialog() })
            sampleChannels.forEachIndexed { idx, (name, url) ->
                tiles.add(
                    UiTile(name, "#${"%03d".format(idx + 1)}", null, url) {
                        openPlayer(name, url, sampleChannels, currentTab)
                    }
                )
            }
            setGridData(tiles, posterGrid = false)
            return
        }

        val action = when (currentTab) {
            "vod" -> "get_vod_categories"
            "series" -> "get_series_categories"
            else -> "get_live_categories"
        }

        lifecycleScope.launch {
            try {
                val cats = withContext(Dispatchers.IO) {
                    XtreamClient.create(host).getCategories(user, pass, action)
                }
                val tiles = cats.mapIndexed { idx, cat ->
                    UiTile(cat.category_name, "#${"%03d".format(idx + 1)}") { loadStreams(cat.category_id) }
                }
                setGridData(tiles, posterGrid = false)
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Bağlantı hatası: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun loadStreams(categoryId: String) {
        etSearch.setText("")
        val action = when (currentTab) {
            "vod" -> "get_vod_streams"
            "series" -> "get_series"
            else -> "get_live_streams"
        }

        lifecycleScope.launch {
            try {
                val streams = withContext(Dispatchers.IO) {
                    XtreamClient.create(host).getStreams(user, pass, action, categoryId)
                }
                val pairs = mutableListOf<Pair<String, String>>()
                var chCounter = 1
                val streamTiles = streams.mapNotNull { item ->
                    val id = item.stream_id ?: item.series_id ?: return@mapNotNull null
                    val poster = XtreamClient.resolveImageUrl(host, item.stream_icon)
                    if (currentTab == "series") {
                        UiTile(item.name, "DİZİ", poster, null) {
                            openSeriesEpisodes(item, id)
                        }
                    } else {
                        val url = if (currentTab == "vod") {
                            XtreamClient.vodUrl(host, user, pass, id, item.container_extension ?: "mp4")
                        } else {
                            XtreamClient.liveM3u8Url(host, user, pass, id)
                        }
                        val numberedTitle = if (currentTab == "live") {
                            "${"%03d".format(chCounter++)}  ${item.name}"
                        } else {
                            item.name
                        }
                        pairs.add(numberedTitle to url)
                        val tag = if (currentTab == "live") "M3U8" else (item.container_extension ?: "VOD").uppercase()
                        UiTile(numberedTitle, tag, poster, url) {
                            if (currentTab == "vod") {
                                showMovieDetailDialog(item, numberedTitle, poster, url, pairs)
                            } else {
                                openPlayer(numberedTitle, url, pairs, currentTab)
                            }
                        }
                    }
                }
                val backTile = UiTile("⬅ Kategoriler", "") { loadCategories() }
                setGridData(listOf(backTile) + streamTiles, posterGrid = currentTab != "live")
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Yayın listesi alınamadı: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun openSeriesEpisodes(seriesItem: StreamItem, seriesId: Int) {
        lifecycleScope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    XtreamClient.create(host).getSeriesInfo(
                        username = user,
                        password = pass,
                        seriesId = seriesId
                    )
                }
                val episodesMap = info.episodes.orEmpty()
                val episodeEntries = mutableListOf<Triple<String, String, String>>()

                episodesMap.keys.sortedBy { it.toIntOrNull() ?: Int.MAX_VALUE }.forEach { seasonKey ->
                    val epList = episodesMap[seasonKey].orEmpty()
                    epList.forEachIndexed { idx, ep ->
                        val epId = ep.id?.trim().orEmpty()
                        if (epId.isNotEmpty()) {
                            val sNum = ep.season ?: seasonKey.toIntOrNull() ?: 1
                            val eNum = ep.episode_num ?: (idx + 1)
                            val epTitle = buildString {
                                append("S${"%02d".format(sNum)}E${"%02d".format(eNum)}")
                                if (!ep.title.isNullOrBlank()) append(" - ${ep.title.trim()}")
                            }
                            val epUrl = XtreamClient.seriesEpisodeUrl(
                                host,
                                user,
                                pass,
                                epId,
                                ep.container_extension ?: "mp4"
                            )
                            episodeEntries.add(Triple(epTitle, epUrl, "S$sNum"))
                        }
                    }
                }

                if (episodeEntries.isEmpty()) {
                    Toast.makeText(this@MainActivity, "${seriesItem.name}: Bölüm bulunamadı", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val channelPairs = episodeEntries.map { it.first to it.second }
                val poster = XtreamClient.resolveImageUrl(host, seriesItem.stream_icon)
                val backTile = UiTile("⬅ Dizilere Dön", "") { loadCategories() }
                val epTiles = episodeEntries.map { (epTitle, epUrl, seasonBadge) ->
                    UiTile(epTitle, seasonBadge, poster, epUrl) {
                        openPlayer(epTitle, epUrl, channelPairs, "series")
                    }
                }
                setGridData(listOf(backTile) + epTiles, posterGrid = true)
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Bölümler alınamadı: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showMovieDetailDialog(
        item: StreamItem,
        displayTitle: String,
        posterUrl: String?,
        url: String,
        channels: List<Pair<String, String>>
    ) {
        val scroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(28, 24, 28, 20)
            gravity = Gravity.TOP
        }

        val posterView = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(220, 320).apply { rightMargin = 20 }
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.parseColor("#141414"))
        }

        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val metaParts = mutableListOf<String>()
        if (!item.release_date.isNullOrBlank()) metaParts.add("Yıl: ${item.release_date}")
        if (!item.rating.isNullOrBlank()) metaParts.add("Puan: ${item.rating}")
        val metaText = if (metaParts.isNotEmpty()) metaParts.joinToString("  •  ") else "Bilgi mevcut değil"

        val tvMeta = TextView(this).apply {
            text = metaText
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(0, 0, 0, 10)
        }

        val plotText = item.plot?.trim().orEmpty().ifEmpty {
            "Bu film için özet/açıklama bilgisi sağlayıcı tarafından eklenmemiş."
        }

        val tvPlot = TextView(this).apply {
            text = plotText
            setTextColor(Color.parseColor("#E5E5E5"))
            textSize = 14f
        }

        infoCol.addView(tvMeta)
        infoCol.addView(tvPlot)

        container.addView(posterView)
        container.addView(infoCol)
        scroll.addView(container)

        if (!posterUrl.isNullOrBlank()) {
            lifecycleScope.launch {
                val bmp = fetchBitmap(posterUrl)
                if (bmp != null) posterView.setImageBitmap(bmp)
            }
        }

        AlertDialog.Builder(this)
            .setTitle(displayTitle)
            .setView(scroll)
            .setPositiveButton("▶ İzle") { _, _ ->
                openPlayer(displayTitle, url, channels, "vod")
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun loadDirectM3u(url: String) {
        etSearch.setText("")
        if (url.contains(".m3u8") && !url.contains("type=m3u")) {
            val singleList = listOf("001  M3U8 Yayın" to url)
            openPlayer("001  M3U8 Yayın", url, singleList, "live")
            return
        }
        lifecycleScope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    val content = URL(url).readText()
                    XtreamClient.parseM3u(content)
                }
                val numbered = parsed.mapIndexed { idx, (title, streamUrl) ->
                    "${"%03d".format(idx + 1)}  $title" to streamUrl
                }
                val backTile = UiTile("⬅ Ana Ekran", "") { loadCategories() }
                val tiles = numbered.mapIndexed { idx, (title, streamUrl) ->
                    UiTile(title, "#${"%03d".format(idx + 1)}", null, streamUrl) {
                        openPlayer(title, streamUrl, numbered, "live")
                    }
                }
                setGridData(listOf(backTile) + tiles, posterGrid = false)
            } catch (e: Exception) {
                openPlayer("001  M3U8 Yayın", url, listOf("001  M3U8 Yayın" to url), "live")
            }
        }
    }

    private fun openPlayer(
        title: String,
        url: String,
        channels: List<Pair<String, String>>,
        contentType: String
    ) {
        val intent = Intent(this, PlayerActivity::class.java)
            .putExtra("TITLE", title)
            .putExtra("STREAM_URL", url)
            .putExtra("CONTENT_TYPE", contentType)
            .putStringArrayListExtra("CHANNEL_NAMES", ArrayList(channels.map { it.first }))
            .putStringArrayListExtra("CHANNEL_URLS", ArrayList(channels.map { it.second }))
        startActivity(intent)
    }

    private suspend fun fetchBitmap(imageUrl: String): Bitmap? {
        return withContext(Dispatchers.IO) {
            try {
                URL(imageUrl).openStream().use { BitmapFactory.decodeStream(it) }
            } catch (_: Exception) {
                null
            }
        }
    }

    private class TileAdapter(
        private val items: List<UiTile>,
        private val isPosterGrid: Boolean
    ) : RecyclerView.Adapter<TileAdapter.VH>() {

        class VH(
            val container: FrameLayout,
            val posterView: ImageView,
            val footerBar: LinearLayout,
            val tvTitle: TextView,
            val tvBadge: TextView
        ) : RecyclerView.ViewHolder(container)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val heightPx = if (isPosterGrid) 320 else 150
            val container = FrameLayout(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    heightPx
                ).apply { setMargins(8, 8, 8, 8) }
                setBackgroundResource(R.drawable.card_selector)
                isFocusable = true
                isFocusableInTouchMode = true
            }

            val posterView = ImageView(parent.context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                visibility = if (isPosterGrid) View.VISIBLE else View.GONE
            }

            val footerBar = LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(16, 10, 16, 10)
                layoutParams = if (isPosterGrid) {
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM
                    )
                } else {
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                }
                if (isPosterGrid) {
                    setBackgroundColor(Color.parseColor("#E6000000"))
                }
            }

            val title = TextView(parent.context).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setTextColor(Color.WHITE)
                textSize = if (isPosterGrid) 12f else 14f
                maxLines = 2
            }

            val badge = TextView(parent.context).apply {
                setTextColor(Color.WHITE)
                textSize = 11f
            }

            footerBar.addView(title)
            footerBar.addView(badge)
            container.addView(posterView)
            container.addView(footerBar)

            return VH(container, posterView, footerBar, title, badge)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.tvTitle.text = item.title
            holder.tvBadge.text = item.badge
            holder.container.setOnClickListener { item.onClick() }
            holder.container.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    holder.tvTitle.setTextColor(Color.BLACK)
                    holder.tvBadge.setTextColor(Color.BLACK)
                    if (isPosterGrid) holder.footerBar.setBackgroundColor(Color.WHITE)
                } else {
                    holder.tvTitle.setTextColor(Color.WHITE)
                    holder.tvBadge.setTextColor(Color.WHITE)
                    if (isPosterGrid) holder.footerBar.setBackgroundColor(Color.parseColor("#E6000000"))
                }
            }

            if (isPosterGrid && !item.posterUrl.isNullOrBlank()) {
                holder.posterView.setImageBitmap(null)
                holder.posterView.tag = item.posterUrl
                val act = holder.container.context as? MainActivity
                act?.lifecycleScope?.launch {
                    val bmp = act.fetchBitmap(item.posterUrl)
                    if (bmp != null && holder.posterView.tag == item.posterUrl) {
                        holder.posterView.setImageBitmap(bmp)
                    }
                }
            } else {
                holder.posterView.setImageBitmap(null)
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
