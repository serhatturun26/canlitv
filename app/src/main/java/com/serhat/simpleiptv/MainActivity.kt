package com.serhat.simpleiptv

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.util.concurrent.ConcurrentHashMap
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
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val items = mutableListOf<GridItem>()
    private var navLevel = NavLevel.MAIN_MENU
    private var currentCategoryType: String? = null
    private var activeSeriesId: String = ""
    private var activeSeriesTitle: String = ""
    private var activeSeriesCover: String = ""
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

        findViewById<Button>(R.id.btnRefreshList).setOnClickListener {
            val cat = currentCategoryType ?: "live"
            loadCategory(cat, forceRefresh = true)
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
        tvHeaderTitle.text = "IPTV Yöneticisi +"
        items.clear()

        val menuItems = listOf(
            GridItem("1", "Canlı TV", "Xtream / M3U", android.R.drawable.ic_menu_slideshow, ItemType.CATEGORY_LIVE),
            GridItem("2", "Filmler", "VOD Arşivi", android.R.drawable.ic_media_play, ItemType.CATEGORY_VOD),
            GridItem("3", "Diziler", "Sezon & Bölüm", android.R.drawable.ic_menu_sort_by_size, ItemType.CATEGORY_SERIES)
        )
        items.addAll(menuItems)

        recyclerGrid.visibility = View.GONE
        layoutCenteredMenu.visibility = View.VISIBLE
        layoutCenteredMenu.removeAllViews()

        val inflater = LayoutInflater.from(this)
        val density = resources.displayMetrics.density
        val cardWidthPx = (150 * density).toInt()
        val marginPx = (18 * density).toInt()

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
            ItemType.SERIES_ITEM -> loadSeriesSeasons(item.seriesId, item.title, item.posterUrl, item.infoText)
            ItemType.SEASON_ITEM -> loadSeasonEpisodes(item.seasonNum)
            ItemType.CHANNEL -> {
                if (currentCategoryType == "vod") {
                    showVodInfoAndPlay(item)
                } else {
                    openPlayerForItem(item)
                }
            }
            else -> Unit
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
                val body = client.newCall(Request.Builder().url(infoUrl).build()).execute().body?.string().orEmpty()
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
                val message = detailText.ifBlank { "Film bilgisi bulunamadı." }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(vodItem.title)
                    .setMessage(message)
                    .setPositiveButton("İzle") { _, _ -> openPlayerForItem(vodItem) }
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
                    obj.put("posterUrl", item.posterUrl)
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
                        posterUrl = obj.optString("posterUrl"),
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

    private fun extractM3uLogo(extinfLine: String): String {
        val match = Regex("""tvg-logo="([^"]*)"""").find(extinfLine)
        return match?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    private fun formatMetaSubtitle(obj: JSONObject, fallback: String): String {
        val rating = obj.optString("rating").trim()
        val year = obj.optString("releasedate").ifBlank { obj.optString("year") }.trim()
        val genre = obj.optString("genre").trim()
        val parts = mutableListOf<String>()
        if (rating.isNotEmpty() && rating != "0") parts.add("★ $rating")
        if (year.isNotEmpty()) parts.add(year)
        if (genre.isNotEmpty()) parts.add(genre.substringBefore(",").trim())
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
                        val cover = obj.optString("cover").ifBlank { obj.optString("stream_icon") }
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
                                posterUrl = cover,
                                infoText = info
                            )
                        )
                    } else {
                        val name = obj.optString("name", "Kanal ${i + 1}")
                        val streamId = obj.optString("stream_id")
                        val ext = obj.optString("container_extension", "m3u8")
                        val poster = obj.optString("stream_icon").ifBlank { obj.optString("cover") }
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
                                posterUrl = poster,
                                infoText = listOf(sub, plot).filter { it.isNotBlank() }.joinToString("\n\n")
                            )
                        )
                    }
                }
            } else if (mode == "m3u") {
                val lines = body.lines()
                var currentName = "Kanal"
                var currentLogo = ""
                for (line in lines) {
                    if (loaded.size >= 4000) break
                    if (line.startsWith("#EXTINF:")) {
                        currentName = line.substringAfterLast(",").trim().ifEmpty { "Kanal" }
                        currentLogo = extractM3uLogo(line)
                    } else if (line.startsWith("http")) {
                        loaded.add(
                            GridItem(
                                id = loaded.size.toString(),
                                title = currentName,
                                subtitle = "M3U8",
                                iconRes = android.R.drawable.ic_media_play,
                                type = ItemType.CHANNEL,
                                streamUrl = line.trim(),
                                posterUrl = currentLogo
                            )
                        )
                        currentLogo = ""
                    }
                }
            }
            loaded
        }
    }

    private fun loadCategory(type: String, forceRefresh: Boolean) {
        currentCategoryType = type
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
                    showGridList(cached, type, fromCache = true)
                    return@launch
                }
            }

            Toast.makeText(this@MainActivity, "Liste sunucudan çekiliyor...", Toast.LENGTH_SHORT).show()

            try {
                val loaded = fetchCategoryFromServer(type, prefs)
                withContext(Dispatchers.IO) {
                    saveItemsToCache(type, loaded)
                }
                showGridList(loaded, type, fromCache = false)
            } catch (t: Throwable) {
                Toast.makeText(this@MainActivity, "Hata: ${t.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun loadSeriesSeasons(
        seriesId: String,
        seriesTitle: String,
        seriesCover: String,
        seriesInfo: String
    ) {
        val prefs = getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val host = prefs.getString("host", "") ?: ""
        val user = prefs.getString("user", "") ?: ""
        val pass = prefs.getString("pass", "") ?: ""
        activeSeriesId = seriesId
        activeSeriesTitle = seriesTitle
        activeSeriesCover = seriesCover

        Toast.makeText(this, "Sezonlar yükleniyor...", Toast.LENGTH_SHORT).show()

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val url = "$host/player_api.php?username=$user&password=$pass&action=get_series_info&series_id=$seriesId"
                val body = client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    resp.body?.string() ?: "{}"
                }
                val root = JSONObject(body)
                val infoObj = root.optJSONObject("info")
                val resolvedCover = infoObj?.optString("cover").orEmpty().ifBlank { seriesCover }
                activeSeriesCover = resolvedCover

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
                    val seasonPoster = epArr?.optJSONObject(0)?.optJSONObject("info")?.optString("movie_image")
                        .orEmpty().ifBlank { resolvedCover }

                    seasonList.add(
                        GridItem(
                            id = seasonKey,
                            title = "$seasonKey. Sezon",
                            subtitle = "$epCount Bölüm",
                            iconRes = android.R.drawable.ic_menu_sort_by_size,
                            type = ItemType.SEASON_ITEM,
                            seasonNum = seasonKey,
                            posterUrl = seasonPoster,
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
                    recyclerGrid.adapter = GridAdapter(items, client) { handleItemClick(it) }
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
            val epPoster = epInfo?.optString("movie_image")
                .orEmpty()
                .ifBlank { ep.optString("movie_image") }
                .ifBlank { activeSeriesCover }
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
                    posterUrl = epPoster,
                    infoText = epInfo?.optString("plot").orEmpty().trim()
                )
            )
        }

        showGridMode()
        navLevel = NavLevel.EPISODES_LIST
        tvHeaderTitle.text = "$activeSeriesTitle - $seasonNum. Sezon (${episodeList.size} Bölüm)"
        items.clear()
        items.addAll(episodeList)
        recyclerGrid.adapter = GridAdapter(items, client) { handleItemClick(it) }
    }

    private fun showGridList(list: List<GridItem>, type: String, fromCache: Boolean) {
        showGridMode()
        navLevel = NavLevel.ITEMS_LIST
        val sourceTag = if (fromCache) "Önbellek" else "Sunucu"
        val label = when (type) {
            "live" -> "Canlı TV"
            "vod" -> "Filmler"
            else -> "Diziler"
        }
        tvHeaderTitle.text = "$label (${list.size}) [$sourceTag]"
        items.clear()
        items.addAll(list)
        recyclerGrid.adapter = GridAdapter(items, client) { handleItemClick(it) }
        recyclerGrid.post {
            recyclerGrid.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }
    }

    private fun navigateBack() {
        when (navLevel) {
            NavLevel.EPISODES_LIST -> loadSeriesSeasons(activeSeriesId, activeSeriesTitle, activeSeriesCover, "")
            NavLevel.SEASONS_LIST -> loadCategory("series", forceRefresh = false)
            NavLevel.ITEMS_LIST -> loadMainMenu()
            NavLevel.MAIN_MENU -> finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when (navLevel) {
            NavLevel.EPISODES_LIST -> loadSeriesSeasons(activeSeriesId, activeSeriesTitle, activeSeriesCover, "")
            NavLevel.SEASONS_LIST -> loadCategory("series", forceRefresh = false)
            NavLevel.ITEMS_LIST -> loadMainMenu()
            NavLevel.MAIN_MENU -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private object PosterLoader {
        private val memoryCache = ConcurrentHashMap<String, Bitmap>()
        private val downloadSemaphore = Semaphore(4)

        fun load(
            owner: AppCompatActivity,
            imageView: ImageView,
            url: String,
            fallbackRes: Int,
            client: OkHttpClient
        ) {
            imageView.tag = url
            imageView.setImageResource(fallbackRes)
            imageView.scaleType = ImageView.ScaleType.FIT_CENTER

            val trimmed = url.trim()
            if (trimmed.isEmpty() || (!trimmed.startsWith("http://") && !trimmed.startsWith("https://"))) {
                return
            }

            memoryCache[trimmed]?.let { cachedBmp ->
                if (!cachedBmp.isRecycled) {
                    imageView.setImageBitmap(cachedBmp)
                    imageView.scaleType = ImageView.ScaleType.CENTER_CROP
                }
                return
            }

            owner.lifecycleScope.launch(Dispatchers.IO) {
                downloadSemaphore.withPermit {
                    try {
                        val req = Request.Builder().url(trimmed).build()
                        client.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@launch
                            val bytes = resp.body?.bytes() ?: return@launch
                            val options = BitmapFactory.Options().apply {
                                inSampleSize = 4
                            }
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return@launch
                            if (memoryCache.size < 200) {
                                memoryCache[trimmed] = bmp
                            }
                            withContext(Dispatchers.Main) {
                                if (imageView.tag == url && !bmp.isRecycled) {
                                    imageView.setImageBitmap(bmp)
                                    imageView.scaleType = ImageView.ScaleType.CENTER_CROP
                                }
                            }
                        }
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    }

    inner class GridAdapter(
        private val list: List<GridItem>,
        private val httpClient: OkHttpClient,
        private val onClick: (GridItem) -> Unit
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
            PosterLoader.load(this@MainActivity, holder.icon, item.posterUrl, item.iconRes, httpClient)

            applyFocusVisual(holder.itemView, holder.title, holder.sub, holder.itemView.hasFocus())

            holder.itemView.setOnFocusChangeListener { v, hasFocus ->
                applyFocusVisual(v, holder.title, holder.sub, hasFocus)
            }

            holder.itemView.setOnClickListener { onClick(item) }
        }

        override fun getItemCount() = list.size
    }
}
