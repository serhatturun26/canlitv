package com.serhat.simpleiptv

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private enum class NavLevel {
        MAIN_MENU,
        ITEMS_LIST,
        SEASONS_LIST,
        EPISODES_LIST
    }

    private lateinit var recyclerGrid: RecyclerView
    private lateinit var layoutCenteredMenu: LinearLayout
    private lateinit var tvHeaderTitle: TextView
    private lateinit var btnSearch: Button
    private lateinit var btnFilterGroup: Button

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val allCategoryItems = mutableListOf<GridItem>()
    private val items = mutableListOf<GridItem>()
    private var navLevel = NavLevel.MAIN_MENU
    private var currentCategoryType: String? = null
    private var activeGroupFilter: String = "Tümü"
    private var activeSearchQuery: String = ""

    private var activeSeriesId: String = ""
    private var activeSeriesTitle: String = ""
    private var seasonsCache: JSONObject? = null
    private var isStartupSyncRunning = false
    private lateinit var qrPhoneImportHelper: QrPhoneImportHelper

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullScreen()
        setContentView(R.layout.activity_main)

        recyclerGrid = findViewById(R.id.recyclerGrid)
        layoutCenteredMenu = findViewById(R.id.layoutCenteredMenu)
        tvHeaderTitle = findViewById(R.id.tvHeaderTitle)
        btnSearch = findViewById(R.id.btnSearch)
        btnFilterGroup = findViewById(R.id.btnFilterGroup)

        recyclerGrid.layoutManager = GridLayoutManager(this, 6)
        recyclerGrid.setHasFixedSize(true)
        recyclerGrid.setItemViewCacheSize(24)

        qrPhoneImportHelper = QrPhoneImportHelper(this, lifecycleScope) { mode, host, user, pass, m3uUrl ->
            val editor = getSharedPreferences("iptv", Context.MODE_PRIVATE).edit()
            if (mode == "xtream") {
                editor.clear()
                    .putString("mode", "xtream")
                    .putString("host", host)
                    .putString("user", user)
                    .putString("pass", pass)
            } else if (mode == "m3u") {
                editor.clear()
                    .putString("mode", "m3u")
                    .putString("m3u_url", m3uUrl)
            }
            editor.commit()
            clearAllCacheFiles()
            tvHeaderTitle.text = "IPTV Yöneticisi + (Veri alındı, listeler çekiliyor...)"
            Toast.makeText(this, "Telefondan liste alındı! Çekiliyor...", Toast.LENGTH_SHORT).show()
            syncAllListsOnStartup(forceStart = true)
        }

        findViewById<Button>(R.id.btnBack).setOnClickListener {
            navigateBack()
        }

        btnSearch.setOnClickListener {
            showSearchDialog()
        }

        btnFilterGroup.setOnClickListener {
            showGroupFilterDialog()
        }

        findViewById<Button>(R.id.btnRefreshList).setOnClickListener {
            val cat = currentCategoryType ?: "live"
            if (cat == "favorites" || cat == "continue") {
                loadSpecialList(cat)
            } else {
                loadCategory(cat, forceRefresh = true)
            }
        }

        findViewById<Button>(R.id.btnAddPlaylist).setOnClickListener {
            showAddDialog()
        }

        loadMainMenu()
        syncAllListsOnStartup(forceStart = false)
    }

    override fun onDestroy() {
        qrPhoneImportHelper.stopServer()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableFullScreen()
        }
    }

    private fun enableFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
    }

    private fun clearAllCacheFiles() {
        listOf("live", "vod", "series").forEach { type ->
            val f = File(cacheDir, "channels_$type.json")
            if (f.exists()) f.delete()
        }
    }

    // --- FAVORİLER & KALDIĞIM YER ---

    private fun isFavorite(item: GridItem): Boolean {
        val prefs = getSharedPreferences("iptv_favs", Context.MODE_PRIVATE)
        val raw = prefs.getString("fav_json", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optString("title") == item.title && obj.optString("streamUrl") == item.streamUrl && item.streamUrl.isNotBlank()) {
                    return true
                }
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    private fun toggleFavorite(item: GridItem) {
        if (item.streamUrl.isBlank() && item.type != ItemType.SERIES_ITEM) {
            Toast.makeText(this, "Bu öğe favorilere eklenemez.", Toast.LENGTH_SHORT).show()
            return
        }
        val prefs = getSharedPreferences("iptv_favs", Context.MODE_PRIVATE)
        val raw = prefs.getString("fav_json", "[]") ?: "[]"
        val nextArr = JSONArray()
        var removed = false
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val same = obj.optString("title") == item.title && obj.optString("streamUrl") == item.streamUrl
                if (same) {
                    removed = true
                } else {
                    nextArr.put(obj)
                }
            }
        } catch (_: Throwable) {
        }

        if (!removed) {
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("title", item.title)
            obj.put("subtitle", item.subtitle)
            obj.put("type", item.type.name)
            obj.put("streamUrl", item.streamUrl)
            obj.put("seriesId", item.seriesId)
            obj.put("infoText", item.infoText)
            nextArr.put(obj)
        }

        prefs.edit().putString("fav_json", nextArr.toString()).commit()
        Toast.makeText(
            this,
            if (removed) "Favorilerden çıkarıldı: ${item.title}" else "Favorilere eklendi: ${item.title}",
            Toast.LENGTH_SHORT
        ).show()

        if (currentCategoryType == "favorites") {
            loadSpecialList("favorites")
        }
    }

    private fun saveContinueWatching(item: GridItem, positionMs: Long) {
        if (currentCategoryType != "vod" && navLevel != NavLevel.EPISODES_LIST) return
        if (item.streamUrl.isBlank()) return

        val prefs = getSharedPreferences("iptv_continue", Context.MODE_PRIVATE)
        val raw = prefs.getString("continue_json", "[]") ?: "[]"
        val nextArr = JSONArray()

        val currentObj = JSONObject()
        currentObj.put("id", item.id)
        currentObj.put("title", item.title)
        val mins = (positionMs / 60000L).coerceAtLeast(0L)
        val sub = if (mins > 0) "${item.subtitle} • $mins. dk" else item.subtitle
        currentObj.put("subtitle", sub)
        currentObj.put("type", ItemType.CHANNEL.name)
        currentObj.put("streamUrl", item.streamUrl)
        currentObj.put("positionMs", positionMs)
        currentObj.put("infoText", item.infoText)
        nextArr.put(currentObj)

        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                if (nextArr.length() >= 30) break
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optString("streamUrl") != item.streamUrl) {
                    nextArr.put(obj)
                }
            }
        } catch (_: Throwable) {
        }

        prefs.edit().putString("continue_json", nextArr.toString()).commit()
    }

    private fun getSavedPositionMs(streamUrl: String): Long {
        if (streamUrl.isBlank()) return 0L
        val prefs = getSharedPreferences("iptv_continue", Context.MODE_PRIVATE)
        val raw = prefs.getString("continue_json", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optString("streamUrl") == streamUrl) {
                    return obj.optLong("positionMs", 0L).coerceAtLeast(0L)
                }
            }
            0L
        } catch (_: Throwable) {
            0L
        }
    }

    private fun loadSpecialList(specialType: String) {
        currentCategoryType = specialType
        activeGroupFilter = "Tümü"
        activeSearchQuery = ""

        val prefsName = if (specialType == "favorites") "iptv_favs" else "iptv_continue"
        val keyName = if (specialType == "favorites") "fav_json" else "continue_json"
        val label = if (specialType == "favorites") "Favoriler" else "Kaldığım Yer"

        val raw = getSharedPreferences(prefsName, Context.MODE_PRIVATE).getString(keyName, "[]") ?: "[]"
        val list = mutableListOf<GridItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val parsedType = runCatching { ItemType.valueOf(obj.optString("type")) }
                    .getOrDefault(ItemType.CHANNEL)
                list.add(
                    GridItem(
                        id = obj.optString("id"),
                        title = obj.optString("title"),
                        subtitle = obj.optString("subtitle"),
                        iconRes = android.R.drawable.ic_media_play,
                        type = parsedType,
                        streamUrl = obj.optString("streamUrl"),
                        seriesId = obj.optString("seriesId"),
                        posterUrl = "",
                        infoText = obj.optString("infoText")
                    )
                )
            }
        } catch (_: Throwable) {
        }

        allCategoryItems.clear()
        allCategoryItems.addAll(list)
        applyFiltersAndShow(label, "Yerel")
    }

    // --- ARAMA & GRUP FİLTRELEME ---

    private fun showSearchDialog() {
        if (navLevel != NavLevel.ITEMS_LIST) {
            Toast.makeText(this, "Önce bir liste açın.", Toast.LENGTH_SHORT).show()
            return
        }
        val et = EditText(this).apply {
            hint = "Kanal, film veya dizi adı yazın..."
            setText(activeSearchQuery)
        }
        AlertDialog.Builder(this)
            .setTitle("Ara")
            .setView(et)
            .setPositiveButton("Filtrele") { _, _ ->
                activeSearchQuery = et.text.toString().trim()
                val label = categoryLabel(currentCategoryType)
                applyFiltersAndShow(label, "Filtreli")
            }
            .setNeutralButton("Temizle") { _, _ ->
                activeSearchQuery = ""
                val label = categoryLabel(currentCategoryType)
                applyFiltersAndShow(label, "Liste")
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showGroupFilterDialog() {
        if (navLevel != NavLevel.ITEMS_LIST || allCategoryItems.isEmpty()) {
            Toast.makeText(this, "Grup seçmek için önce bir liste açın.", Toast.LENGTH_SHORT).show()
            return
        }
        val groups = linkedSetOf("Tümü")
        for (item in allCategoryItems) {
            val part = item.subtitle.substringBefore("•").trim()
            if (part.isNotEmpty() && part.length <= 28) {
                groups.add(part)
            }
        }
        val groupArr = groups.toList().toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Grup / Tür Seçin")
            .setItems(groupArr) { _, which ->
                activeGroupFilter = groupArr[which]
                val label = categoryLabel(currentCategoryType)
                applyFiltersAndShow(label, "Grup")
            }
            .show()
    }

    private fun applyFiltersAndShow(label: String, sourceTag: String) {
        val filtered = allCategoryItems.filter { item ->
            val matchGroup = activeGroupFilter == "Tümü" ||
                item.subtitle.contains(activeGroupFilter, ignoreCase = true)
            val matchQuery = activeSearchQuery.isBlank() ||
                item.title.contains(activeSearchQuery, ignoreCase = true) ||
                item.subtitle.contains(activeSearchQuery, ignoreCase = true)
            matchGroup && matchQuery
        }

        showGridMode()
        navLevel = NavLevel.ITEMS_LIST
        val extra = buildList {
            if (activeGroupFilter != "Tümü") add("Grup:$activeGroupFilter")
            if (activeSearchQuery.isNotBlank()) add("Ara:$activeSearchQuery")
        }.joinToString(", ")
        val suffix = if (extra.isNotBlank()) " ($extra)" else ""
        tvHeaderTitle.text = "$label (${filtered.size}/${allCategoryItems.size}) [$sourceTag]$suffix"

        items.clear()
        items.addAll(filtered)
        recyclerGrid.adapter = GridAdapter(
            list = items,
            onClick = { handleItemClick(it) },
            onLongClick = { toggleFavorite(it) }
        )
        recyclerGrid.post {
            recyclerGrid.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }
    }

    private fun categoryLabel(type: String?): String = when (type) {
        "live" -> "Canlı TV"
        "vod" -> "Filmler"
        "series" -> "Diziler"
        "favorites" -> "Favoriler"
        "continue" -> "Kaldığım Yer"
        else -> "Liste"
    }

    // --- SENKRONİZASYON ---

    private suspend fun syncSingleCategorySafely(
        type: String,
        prefs: android.content.SharedPreferences
    ): Int {
        return try {
            val list = fetchCategoryFromServer(type, prefs)
            if (list.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    saveItemsToCache(type, list)
                }
            }
            list.size
        } catch (_: Throwable) {
            -1
        }
    }

    private fun syncAllListsOnStartup(forceStart: Boolean = false) {
        val prefs = getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val mode = prefs.getString("mode", "") ?: ""
        if (mode.isEmpty()) return
        if (isStartupSyncRunning && !forceStart) return

        isStartupSyncRunning = true
        Toast.makeText(this, "Listeler çekiliyor...", Toast.LENGTH_SHORT).show()

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                if (mode == "xtream") {
                    val liveCount = syncSingleCategorySafely("live", prefs)
                    val vodCount = syncSingleCategorySafely("vod", prefs)
                    val seriesCount = syncSingleCategorySafely("series", prefs)

                    withContext(Dispatchers.Main) {
                        isStartupSyncRunning = false
                        val liveStr = if (liveCount >= 0) liveCount.toString() else "Hata"
                        val vodStr = if (vodCount >= 0) vodCount.toString() else "Hata"
                        val seriesStr = if (seriesCount >= 0) seriesCount.toString() else "Hata"
                        val msg = "Canlı:$liveStr | Film:$vodStr | Dizi:$seriesStr"
                        tvHeaderTitle.text = "IPTV Yöneticisi + ($msg)"
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                    }
                } else if (mode == "m3u") {
                    val liveCount = syncSingleCategorySafely("live", prefs)

                    withContext(Dispatchers.Main) {
                        isStartupSyncRunning = false
                        val msg = if (liveCount >= 0) "M3U Kanal: $liveCount" else "M3U yüklenemedi"
                        tvHeaderTitle.text = "IPTV Yöneticisi + ($msg)"
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        isStartupSyncRunning = false
                    }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    isStartupSyncRunning = false
                    val err = t.message ?: t.javaClass.simpleName
                    tvHeaderTitle.text = "Hata: $err"
                    Toast.makeText(this@MainActivity, "Hata: $err", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun applyFocusVisual(view: View, titleTv: TextView, subTv: TextView, hasFocus: Boolean) {
        if (hasFocus) {
            view.setBackgroundColor(Color.parseColor("#FFD700"))
            view.scaleX = 1.08f
            view.scaleY = 1.08f
            view.translationZ = 12f
            titleTv.setTextColor(Color.parseColor("#111111"))
            subTv.setTextColor(Color.parseColor("#3E2723"))
        } else {
            view.setBackgroundResource(R.drawable.card_selector)
            view.scaleX = 1.0f
            view.scaleY = 1.0f
            view.translationZ = 2f
            titleTv.setTextColor(Color.parseColor("#FFFFFF"))
            subTv.setTextColor(Color.parseColor("#CFD8DC"))
        }
    }

    private fun loadMainMenu() {
        navLevel = NavLevel.MAIN_MENU
        currentCategoryType = null
        activeGroupFilter = "Tümü"
        activeSearchQuery = ""
        tvHeaderTitle.text = "IPTV Yöneticisi +"
        items.clear()

        val menuItems = listOf(
            GridItem("1", "Canlı TV", "Xtream / M3U", android.R.drawable.ic_menu_slideshow, ItemType.CATEGORY_LIVE),
            GridItem("2", "Filmler", "VOD Arşivi", android.R.drawable.ic_media_play, ItemType.CATEGORY_VOD),
            GridItem("3", "Diziler", "Sezon & Bölüm", android.R.drawable.ic_menu_sort_by_size, ItemType.CATEGORY_SERIES),
            GridItem("4", "Favoriler", "Uzun Bas: Ekle", android.R.drawable.btn_star_big_on, ItemType.CATEGORY_FAVORITES),
            GridItem("5", "Kaldığım Yer", "Devam Et", android.R.drawable.ic_menu_recent_history, ItemType.CATEGORY_CONTINUE)
        )
        items.addAll(menuItems)

        recyclerGrid.visibility = View.GONE
        layoutCenteredMenu.visibility = View.VISIBLE
        layoutCenteredMenu.removeAllViews()

        val inflater = LayoutInflater.from(this)
        val density = resources.displayMetrics.density
        val cardWidthPx = (138 * density).toInt()
        val marginPx = (12 * density).toInt()

        for ((index, menuItem) in menuItems.withIndex()) {
            val cardView = inflater.inflate(R.layout.item_grid_card, layoutCenteredMenu, false)
            val lp = LinearLayout.LayoutParams(cardWidthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(marginPx, marginPx, marginPx, marginPx)
            cardView.layoutParams = lp

            cardView.isFocusable = true
            cardView.isFocusableInTouchMode = true
            cardView.setBackgroundResource(R.drawable.card_selector)

            val titleTv = cardView.findViewById<TextView>(R.id.tvTitle)
            val subTv = cardView.findViewById<TextView>(R.id.tvSubtitle)
            cardView.findViewById<ImageView>(R.id.ivIcon).setImageResource(menuItem.iconRes)
            titleTv.text = menuItem.title
            subTv.text = menuItem.subtitle

            cardView.setOnFocusChangeListener { v, hasFocus ->
                applyFocusVisual(v, titleTv, subTv, hasFocus)
            }
            cardView.setOnClickListener { handleItemClick(menuItem) }
            layoutCenteredMenu.addView(cardView)

            if (index == 0) {
                cardView.requestFocus()
            }
        }
    }

    private fun showGridMode() {
        layoutCenteredMenu.visibility = View.GONE
        recyclerGrid.visibility = View.VISIBLE
    }

    private fun handleItemClick(item: GridItem) {
        when (item.type) {
            ItemType.CATEGORY_LIVE -> loadCategory("live", forceRefresh = false)
            ItemType.CATEGORY_VOD -> loadCategory("vod", forceRefresh = false)
            ItemType.CATEGORY_SERIES -> loadCategory("series", forceRefresh = false)
            ItemType.CATEGORY_FAVORITES -> loadSpecialList("favorites")
            ItemType.CATEGORY_CONTINUE -> loadSpecialList("continue")
            ItemType.SERIES_ITEM -> loadSeriesSeasons(item.seriesId, item.title, item.infoText)
            ItemType.SEASON_ITEM -> loadSeasonEpisodes(item.seasonNum)
            ItemType.CHANNEL -> {
                if (currentCategoryType == "vod") {
                    showVodInfoAndPlay(item)
                } else {
                    openPlayerForItem(item)
                }
            }
        }
    }

    private fun showVodInfoAndPlay(vodItem: GridItem) {
        val prefs = getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val mode = prefs.getString("mode", "") ?: ""
        if (mode != "xtream" || vodItem.id.isBlank()) {
            openPlayerForItem(vodItem)
            return
        }

        val host = prefs.getString("host", "") ?: ""
        val user = prefs.getString("user", "") ?: ""
        val pass = prefs.getString("pass", "") ?: ""

        lifecycleScope.launch(Dispatchers.IO) {
            var detailText = vodItem.infoText
            try {
                val infoUrl = "$host/player_api.php?username=$user&password=$pass&action=get_vod_info&vod_id=${vodItem.id}"
                val body = client.newCall(Request.Builder().url(infoUrl).build()).execute().use { resp ->
                    resp.body?.string().orEmpty()
                }
                if (body.isNotBlank()) {
                    val root = JSONObject(body)
                    val info = root.optJSONObject("info")
                    if (info != null) {
                        val parts = mutableListOf<String>()
                        val rating = info.optString("rating").trim()
                        val year = info.optString("releasedate").ifBlank { info.optString("year") }.trim()
                        val genre = info.optString("genre").trim()
                        val duration = info.optString("duration").trim()
                        val director = info.optString("director").trim()
                        val plot = info.optString("plot").ifBlank { info.optString("description") }.trim()

                        if (rating.isNotEmpty() && rating != "0") parts.add("Puan: $rating")
                        if (year.isNotEmpty()) parts.add("Yıl: $year")
                        if (duration.isNotEmpty()) parts.add("Süre: $duration")
                        if (genre.isNotEmpty()) parts.add("Tür: $genre")
                        if (director.isNotEmpty()) parts.add("Yönetmen: $director")

                        val header = parts.joinToString(" • ")
                        detailText = listOf(header, plot).filter { it.isNotBlank() }.joinToString("\n\n")
                    }
                }
            } catch (_: Throwable) {
            }

            withContext(Dispatchers.Main) {
                val savedMs = getSavedPositionMs(vodItem.streamUrl)
                val playLabel = if (savedMs > 5000L) {
                    "Kaldığı Yerden İzle (${savedMs / 60000L}. dk)"
                } else {
                    "İzle"
                }
                val message = detailText.ifBlank { "Film bilgisi bulunamadı." }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(vodItem.title)
                    .setMessage(message)
                    .setPositiveButton(playLabel) { _, _ -> openPlayerForItem(vodItem) }
                    .setNeutralButton(if (isFavorite(vodItem)) "Favoriden Çıkar" else "Favoriye Ekle") { _, _ ->
                        toggleFavorite(vodItem)
                    }
                    .setNegativeButton("Kapat", null)
                    .show()
            }
        }
    }

    private fun openPlayerForItem(clickedItem: GridItem) {
        val playables = items.filter { it.type == ItemType.CHANNEL && it.streamUrl.isNotBlank() }
        val idx = playables.indexOfFirst { it.streamUrl == clickedItem.streamUrl }.coerceAtLeast(0)
        PlayerActivity.playlistUrls = playables.map { it.streamUrl }
        PlayerActivity.playlistTitles = playables.map { it.title }
        PlayerActivity.currentIndex = idx
        PlayerActivity.resumePositionMs = getSavedPositionMs(clickedItem.streamUrl)
        PlayerActivity.onPlaybackProgress = { playedIdx, posMs ->
            val targetItem = playables.getOrNull(playedIdx) ?: clickedItem
            saveContinueWatching(targetItem, posMs)
        }

        val intent = Intent(this, PlayerActivity::class.java)
        intent.putExtra("STREAM_URL", clickedItem.streamUrl)
        intent.putExtra("STREAM_TITLE", clickedItem.title)
        startActivity(intent)
    }

    private fun saveItemsToCache(type: String, list: List<GridItem>) {
        if (list.isEmpty()) return
        try {
            val file = File(cacheDir, "channels_$type.json")
            BufferedWriter(FileWriter(file, false)).use { writer ->
                writer.write("[")
                for (i in list.indices) {
                    val item = list[i]
                    val obj = JSONObject()
                    obj.put("id", item.id)
                    obj.put("title", item.title)
                    obj.put("subtitle", item.subtitle)
                    obj.put("type", item.type.name)
                    obj.put("streamUrl", item.streamUrl)
                    obj.put("seriesId", item.seriesId)
                    obj.put("infoText", item.infoText)
                    if (i > 0) writer.write(",")
                    writer.write(obj.toString())
                }
                writer.write("]")
            }
        } catch (_: Throwable) {
        }
    }

    private suspend fun loadItemsFromCache(type: String): List<GridItem>? = withContext(Dispatchers.Default) {
        val file = File(cacheDir, "channels_$type.json")
        if (!file.exists()) return@withContext null
        try {
            val arr = JSONArray(file.readText())
            val maxCount = minOf(arr.length(), 4000)
            val list = ArrayList<GridItem>(maxCount)
            for (i in 0 until maxCount) {
                val obj = arr.optJSONObject(i) ?: continue
                val parsedType = runCatching { ItemType.valueOf(obj.optString("type")) }
                    .getOrDefault(ItemType.CHANNEL)
                list.add(
                    GridItem(
                        id = obj.optString("id"),
                        title = obj.optString("title"),
                        subtitle = obj.optString("subtitle"),
                        iconRes = android.R.drawable.ic_media_play,
                        type = parsedType,
                        streamUrl = obj.optString("streamUrl"),
                        seriesId = obj.optString("seriesId"),
                        posterUrl = "",
                        infoText = obj.optString("infoText")
                    )
                )
            }
            if (list.isEmpty()) null else list
        } catch (_: Throwable) {
            null
        }
    }

    private fun showAddDialog() {
        val options = arrayOf(
            "Xtream Codes API Ekle",
            "M3U / M3U8 Linki Ekle",
            "QR Kod ile Telefondan Yükle"
        )
        AlertDialog.Builder(this)
            .setTitle("Kaynak Seçin")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showXtreamDialog()
                    1 -> showM3uDialog()
                    2 -> qrPhoneImportHelper.startImportDialog()
                }
            }
            .show()
    }

    private fun showXtreamDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 20)
        }
        val etHost = EditText(this).apply { hint = "http://sunucu.com:8080" }
        val etUser = EditText(this).apply { hint = "Kullanıcı Adı" }
        val etPass = EditText(this).apply { hint = "Şifre" }
        layout.addView(etHost)
        layout.addView(etUser)
        layout.addView(etPass)

        AlertDialog.Builder(this)
            .setTitle("Xtream Codes Girişi")
            .setView(layout)
            .setPositiveButton("Kaydet") { _, _ ->
                getSharedPreferences("iptv", Context.MODE_PRIVATE).edit()
                    .clear()
                    .putString("mode", "xtream")
                    .putString("host", etHost.text.toString().trim().removeSuffix("/"))
                    .putString("user", etUser.text.toString().trim())
                    .putString("pass", etPass.text.toString().trim())
                    .commit()
                clearAllCacheFiles()
                syncAllListsOnStartup(forceStart = true)
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showM3uDialog() {
        val etUrl = EditText(this).apply { hint = "https://ornek.com/liste.m3u8" }
        AlertDialog.Builder(this)
            .setTitle("M3U8 Linki Yapıştır")
            .setView(etUrl)
            .setPositiveButton("Kaydet") { _, _ ->
                getSharedPreferences("iptv", Context.MODE_PRIVATE).edit()
                    .clear()
                    .putString("mode", "m3u")
                    .putString("m3u_url", etUrl.text.toString().trim())
                    .commit()
                clearAllCacheFiles()
                syncAllListsOnStartup(forceStart = true)
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun extractM3uGroup(extinfLine: String): String {
        val match = Regex("""group-title="([^"]*)"""").find(extinfLine)
        return match?.groupValues?.getOrNull(1)?.trim().orEmpty().ifEmpty { "M3U8" }
    }

    private fun formatMetaSubtitle(obj: JSONObject, fallback: String): String {
        val rating = obj.optString("rating").trim()
        val year = obj.optString("releasedate").ifBlank { obj.optString("year") }.trim()
        val genre = obj.optString("genre").trim()
        val parts = mutableListOf<String>()
        if (genre.isNotEmpty()) parts.add(genre.substringBefore(",").trim())
        if (rating.isNotEmpty() && rating != "0") parts.add("★ $rating")
        if (year.isNotEmpty()) parts.add(year)
        return if (parts.isEmpty()) fallback else parts.joinToString(" • ")
    }

    private suspend fun fetchCategoryFromServer(
        type: String,
        prefs: android.content.SharedPreferences
    ): List<GridItem> {
        val mode = prefs.getString("mode", "") ?: ""
        val body = withContext(Dispatchers.IO) {
            if (mode == "xtream") {
                val host = prefs.getString("host", "") ?: ""
                val user = prefs.getString("user", "") ?: ""
                val pass = prefs.getString("pass", "") ?: ""
                val action = when (type) {
                    "live" -> "get_live_streams"
                    "vod" -> "get_vod_streams"
                    else -> "get_series"
                }
                val apiUrl = "$host/player_api.php?username=$user&password=$pass&action=$action"
                client.newCall(Request.Builder().url(apiUrl).build()).execute().use { resp ->
                    resp.body?.string().orEmpty()
                }
            } else if (mode == "m3u") {
                val m3uUrl = prefs.getString("m3u_url", "") ?: ""
                client.newCall(Request.Builder().url(m3uUrl).build()).execute().use { resp ->
                    resp.body?.string().orEmpty()
                }
            } else {
                ""
            }
        }

        return withContext(Dispatchers.Default) {
            val loaded = mutableListOf<GridItem>()
            if (mode == "xtream") {
                val host = prefs.getString("host", "") ?: ""
                val user = prefs.getString("user", "") ?: ""
                val pass = prefs.getString("pass", "") ?: ""
                val trimmed = body.trim()
                if (!trimmed.startsWith("[")) return@withContext emptyList()
                val jsonArr = JSONArray(trimmed)
                val maxItems = minOf(jsonArr.length(), 4000)

                for (i in 0 until maxItems) {
                    val obj = jsonArr.optJSONObject(i) ?: continue
                    if (type == "series") {
                        val seriesId = obj.optString("series_id")
                        val name = obj.optString("name", "Dizi ${i + 1}")
                        val sub = formatMetaSubtitle(obj, "Dizi")
                        val plot = obj.optString("plot").trim().take(240)
                        val genre = obj.optString("genre").trim()
                        val info = listOf(sub, genre, plot).filter { it.isNotBlank() }.joinToString("\n")
                        loaded.add(
                            GridItem(
                                id = seriesId,
                                title = name,
                                subtitle = sub,
                                iconRes = android.R.drawable.ic_menu_sort_by_size,
                                type = ItemType.SERIES_ITEM,
                                seriesId = seriesId,
                                posterUrl = "",
                                infoText = info
                            )
                        )
                    } else {
                        val name = obj.optString("name", "Kanal ${i + 1}")
                        val streamId = obj.optString("stream_id")
                        val ext = obj.optString("container_extension", "m3u8")
                        val sub = if (type == "live") "Canlı" else formatMetaSubtitle(obj, "Film")
                        val plot = obj.optString("plot").trim().take(240)
                        val playUrl = if (type == "live") "$host/live/$user/$pass/$streamId.m3u8"
                        else "$host/movie/$user/$pass/$streamId.$ext"

                        loaded.add(
                            GridItem(
                                id = streamId,
                                title = name,
                                subtitle = sub,
                                iconRes = android.R.drawable.ic_media_play,
                                type = ItemType.CHANNEL,
                                streamUrl = playUrl,
                                posterUrl = "",
                                infoText = listOf(sub, plot).filter { it.isNotBlank() }.joinToString("\n\n")
                            )
                        )
                    }
                }
            } else if (mode == "m3u") {
                val lines = body.lines()
                var currentName = "Kanal"
                var currentGroup = "M3U8"
                for (line in lines) {
                    if (loaded.size >= 4000) break
                    if (line.startsWith("#EXTINF:")) {
                        currentName = line.substringAfterLast(",").trim().ifEmpty { "Kanal" }
                        currentGroup = extractM3uGroup(line)
                    } else if (line.startsWith("http")) {
                        loaded.add(
                            GridItem(
                                id = loaded.size.toString(),
                                title = currentName,
                                subtitle = currentGroup,
                                iconRes = android.R.drawable.ic_media_play,
                                type = ItemType.CHANNEL,
                                streamUrl = line.trim(),
                                posterUrl = ""
                            )
                        )
                        currentGroup = "M3U8"
                    }
                }
            }
            loaded
        }
    }

    private fun loadCategory(type: String, forceRefresh: Boolean) {
        currentCategoryType = type
        activeGroupFilter = "Tümü"
        activeSearchQuery = ""

        val prefs = getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val mode = prefs.getString("mode", "") ?: ""

        if (mode.isEmpty()) {
            Toast.makeText(this, "Önce sağ üstten Xtream veya M3U ekleyin!", Toast.LENGTH_SHORT).show()
            return
        }

        lifecycleScope.launch {
            if (!forceRefresh) {
                val cached = loadItemsFromCache(type)
                if (cached != null) {
                    allCategoryItems.clear()
                    allCategoryItems.addAll(cached)
                    applyFiltersAndShow(categoryLabel(type), "Önbellek")
                    return@launch
                }
            }

            Toast.makeText(this@MainActivity, "Liste sunucudan çekiliyor...", Toast.LENGTH_SHORT).show()

            try {
                val loaded = fetchCategoryFromServer(type, prefs)
                withContext(Dispatchers.IO) {
                    saveItemsToCache(type, loaded)
                }
                allCategoryItems.clear()
                allCategoryItems.addAll(loaded)
                applyFiltersAndShow(categoryLabel(type), "Sunucu")
            } catch (t: Throwable) {
                Toast.makeText(this@MainActivity, "Hata: ${t.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun loadSeriesSeasons(
        seriesId: String,
        seriesTitle: String,
        seriesInfo: String
    ) {
        val prefs = getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val host = prefs.getString("host", "") ?: ""
        val user = prefs.getString("user", "") ?: ""
        val pass = prefs.getString("pass", "") ?: ""
        activeSeriesId = seriesId
        activeSeriesTitle = seriesTitle

        Toast.makeText(this, "Sezonlar yükleniyor...", Toast.LENGTH_SHORT).show()

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val url = "$host/player_api.php?username=$user&password=$pass&action=get_series_info&series_id=$seriesId"
                val body = client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    resp.body?.string() ?: "{}"
                }
                val root = JSONObject(body)
                val infoObj = root.optJSONObject("info")

                val metaSummary = if (infoObj != null) {
                    val rating = infoObj.optString("rating").trim()
                    val genre = infoObj.optString("genre").trim()
                    val plot = infoObj.optString("plot").trim()
                    val head = listOfNotNull(
                        rating.takeIf { it.isNotEmpty() && it != "0" }?.let { "★ $it" },
                        genre.takeIf { it.isNotEmpty() }
                    ).joinToString(" • ")
                    listOf(head, plot).filter { it.isNotBlank() }.joinToString(" — ")
                } else {
                    seriesInfo
                }

                val episodesObj = root.optJSONObject("episodes") ?: JSONObject()
                seasonsCache = episodesObj

                val seasonList = mutableListOf<GridItem>()
                val keys = episodesObj.keys().asSequence().toList().sortedBy { it.toIntOrNull() ?: 0 }
                for (seasonKey in keys) {
                    val epArr = episodesObj.optJSONArray(seasonKey)
                    val epCount = epArr?.length() ?: 0

                    seasonList.add(
                        GridItem(
                            id = seasonKey,
                            title = "$seasonKey. Sezon",
                            subtitle = "$epCount Bölüm",
                            iconRes = android.R.drawable.ic_menu_sort_by_size,
                            type = ItemType.SEASON_ITEM,
                            seasonNum = seasonKey,
                            posterUrl = "",
                            infoText = metaSummary
                        )
                    )
                }

                withContext(Dispatchers.Main) {
                    showGridMode()
                    navLevel = NavLevel.SEASONS_LIST
                    tvHeaderTitle.text = if (metaSummary.isNotBlank()) {
                        "$seriesTitle • $metaSummary"
                    } else {
                        "$seriesTitle (${seasonList.size} Sezon)"
                    }
                    items.clear()
                    items.addAll(seasonList)
                    recyclerGrid.adapter = GridAdapter(
                        list = items,
                        onClick = { handleItemClick(it) },
                        onLongClick = { toggleFavorite(it) }
                    )
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Dizi detayı alınamadı: ${t.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun loadSeasonEpisodes(seasonNum: String) {
        val prefs = getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val host = prefs.getString("host", "") ?: ""
        val user = prefs.getString("user", "") ?: ""
        val pass = prefs.getString("pass", "") ?: ""
        val epArr = seasonsCache?.optJSONArray(seasonNum) ?: JSONArray()

        val episodeList = mutableListOf<GridItem>()
        for (i in 0 until epArr.length()) {
            val ep = epArr.optJSONObject(i) ?: continue
            val epId = ep.optString("id")
            val epNum = ep.optString("episode_num", "${i + 1}")
            val title = ep.optString("title").ifBlank { "$epNum. Bölüm" }
            val ext = ep.optString("container_extension", "mp4")
            val epInfo = ep.optJSONObject("info")
            val duration = epInfo?.optString("duration").orEmpty().trim()
            val subText = if (duration.isNotEmpty()) {
                "$activeSeriesTitle - S$seasonNum • $duration"
            } else {
                "$activeSeriesTitle - S$seasonNum"
            }
            val playUrl = "$host/series/$user/$pass/$epId.$ext"

            episodeList.add(
                GridItem(
                    id = epId,
                    title = "$epNum. $title",
                    subtitle = subText,
                    iconRes = android.R.drawable.ic_media_play,
                    type = ItemType.CHANNEL,
                    streamUrl = playUrl,
                    posterUrl = "",
                    infoText = epInfo?.optString("plot").orEmpty().trim()
                )
            )
        }

        showGridMode()
        navLevel = NavLevel.EPISODES_LIST
        tvHeaderTitle.text = "$activeSeriesTitle - $seasonNum. Sezon (${episodeList.size} Bölüm)"
        items.clear()
        items.addAll(episodeList)
        recyclerGrid.adapter = GridAdapter(
            list = items,
            onClick = { handleItemClick(it) },
            onLongClick = { toggleFavorite(it) }
        )
    }

    private fun navigateBack() {
        when (navLevel) {
            NavLevel.EPISODES_LIST -> loadSeriesSeasons(activeSeriesId, activeSeriesTitle, "")
            NavLevel.SEASONS_LIST -> loadCategory("series", forceRefresh = false)
            NavLevel.ITEMS_LIST -> loadMainMenu()
            NavLevel.MAIN_MENU -> finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when (navLevel) {
            NavLevel.EPISODES_LIST -> loadSeriesSeasons(activeSeriesId, activeSeriesTitle, "")
            NavLevel.SEASONS_LIST -> loadCategory("series", forceRefresh = false)
            NavLevel.ITEMS_LIST -> loadMainMenu()
            NavLevel.MAIN_MENU -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    inner class GridAdapter(
        private val list: List<GridItem>,
        private val onClick: (GridItem) -> Unit,
        private val onLongClick: (GridItem) -> Unit
    ) : RecyclerView.Adapter<GridAdapter.VH>() {

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.ivIcon)
            val title: TextView = v.findViewById(R.id.tvTitle)
            val sub: TextView = v.findViewById(R.id.tvSubtitle)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_grid_card, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = list[position]
            holder.title.text = item.title
            holder.sub.text = item.subtitle
            holder.icon.setImageResource(item.iconRes)
            holder.icon.scaleType = ImageView.ScaleType.FIT_CENTER

            applyFocusVisual(holder.itemView, holder.title, holder.sub, holder.itemView.hasFocus())

            holder.itemView.setOnFocusChangeListener { v, hasFocus ->
                applyFocusVisual(v, holder.title, holder.sub, hasFocus)
            }

            holder.itemView.setOnClickListener { onClick(item) }
            holder.itemView.setOnLongClickListener {
                onLongClick(item)
                true
            }
        }

        override fun getItemCount() = list.size
    }
}
