package com.serhat.simpleiptv

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import java.io.File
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullScreen()
        setContentView(R.layout.activity_main)

        recyclerGrid = findViewById(R.id.recyclerGrid)
        layoutCenteredMenu = findViewById(R.id.layoutCenteredMenu)
        tvHeaderTitle = findViewById(R.id.tvHeaderTitle)

        recyclerGrid.layoutManager = GridLayoutManager(this, 6)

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
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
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

            cardView.findViewById<ImageView>(R.id.ivIcon).setImageResource(menuItem.iconRes)
            cardView.findViewById<TextView>(R.id.tvTitle).text = menuItem.title
            cardView.findViewById<TextView>(R.id.tvSubtitle).text = menuItem.subtitle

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
            ItemType.SERIES_ITEM -> loadSeriesSeasons(item.seriesId, item.title, item.posterUrl)
            ItemType.SEASON_ITEM -> loadSeasonEpisodes(item.seasonNum)
            ItemType.CHANNEL -> openPlayerForItem(item)
            else -> Unit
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

    private fun clearCacheFiles() {
        listOf("channels_live.json", "channels_vod.json", "channels_series.json").forEach {
            File(cacheDir, it).delete()
        }
        PosterLoader.clearMemoryCache()
    }

    private fun saveItemsToCache(type: String, list: List<GridItem>) {
        val arr = JSONArray()
        for (item in list) {
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("title", item.title)
            obj.put("subtitle", item.subtitle)
            obj.put("type", item.type.name)
            obj.put("streamUrl", item.streamUrl)
            obj.put("seriesId", item.seriesId)
            obj.put("posterUrl", item.posterUrl)
            arr.put(obj)
        }
        File(cacheDir, "channels_$type.json").writeText(arr.toString())
    }

    private fun loadItemsFromCache(type: String): List<GridItem>? {
        val file = File(cacheDir, "channels_$type.json")
        if (!file.exists()) return null
        return try {
            val arr = JSONArray(file.readText())
            val list = mutableListOf<GridItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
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
                        posterUrl = obj.optString("posterUrl")
                    )
                )
            }
            if (list.isEmpty()) null else list
        } catch (_: Exception) {
            null
        }
    }

    private fun showAddDialog() {
        val options = arrayOf("Xtream Codes API Ekle", "M3U / M3U8 Linki Ekle")
        AlertDialog.Builder(this)
            .setTitle("Kaynak Seçin")
            .setItems(options) { _, which ->
                if (which == 0) showXtreamDialog() else showM3uDialog()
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
                clearCacheFiles()
                getSharedPreferences("iptv", Context.MODE_PRIVATE).edit()
                    .putString("mode", "xtream")
                    .putString("host", etHost.text.toString().trim().removeSuffix("/"))
                    .putString("user", etUser.text.toString().trim())
                    .putString("pass", etPass.text.toString().trim())
                    .apply()
                Toast.makeText(this, "Xtream kaydedildi! Canlı TV / Film / Dizi seçin.", Toast.LENGTH_SHORT).show()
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
                clearCacheFiles()
                getSharedPreferences("iptv", Context.MODE_PRIVATE).edit()
                    .putString("mode", "m3u")
                    .putString("m3u_url", etUrl.text.toString().trim())
                    .apply()
                Toast.makeText(this, "M3U kaydedildi! Canlı TV'ye tıklayın.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun extractM3uLogo(extinfLine: String): String {
        val match = Regex("""tvg-logo="([^"]*)"""").find(extinfLine)
        return match?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    private fun loadCategory(type: String, forceRefresh: Boolean) {
        currentCategoryType = type
        val prefs = getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val mode = prefs.getString("mode", "") ?: ""

        if (mode.isEmpty()) {
            Toast.makeText(this, "Önce sağ üstten Xtream veya M3U ekleyin!", Toast.LENGTH_SHORT).show()
            return
        }

        if (!forceRefresh) {
            val cached = loadItemsFromCache(type)
            if (cached != null) {
                showGridList(cached, type, fromCache = true)
                return
            }
        }

        Toast.makeText(this, "Tüm liste sunucudan çekiliyor...", Toast.LENGTH_SHORT).show()

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val loaded = mutableListOf<GridItem>()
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
                    val body = client.newCall(Request.Builder().url(apiUrl).build()).execute().body?.string() ?: "[]"
                    val jsonArr = JSONArray(body)

                    for (i in 0 until jsonArr.length()) {
                        val obj = jsonArr.getJSONObject(i)
                        if (type == "series") {
                            val seriesId = obj.optString("series_id")
                            val name = obj.optString("name", "Dizi ${i + 1}")
                            val cover = obj.optString("cover").ifBlank { obj.optString("stream_icon") }
                            loaded.add(
                                GridItem(
                                    id = seriesId,
                                    title = name,
                                    subtitle = "Dizi",
                                    iconRes = android.R.drawable.ic_menu_sort_by_size,
                                    type = ItemType.SERIES_ITEM,
                                    seriesId = seriesId,
                                    posterUrl = cover
                                )
                            )
                        } else {
                            val name = obj.optString("name", "Kanal ${i + 1}")
                            val streamId = obj.optString("stream_id")
                            val ext = obj.optString("container_extension", "m3u8")
                            val poster = obj.optString("stream_icon").ifBlank { obj.optString("cover") }
                            val playUrl = if (type == "live") "$host/live/$user/$pass/$streamId.m3u8"
                            else "$host/movie/$user/$pass/$streamId.$ext"

                            loaded.add(
                                GridItem(
                                    id = streamId,
                                    title = name,
                                    subtitle = if (type == "live") "Canlı" else "Film",
                                    iconRes = android.R.drawable.ic_media_play,
                                    type = ItemType.CHANNEL,
                                    streamUrl = playUrl,
                                    posterUrl = poster
                                )
                            )
                        }
                    }
                } else if (mode == "m3u") {
                    val m3uUrl = prefs.getString("m3u_url", "") ?: ""
                    val body = client.newCall(Request.Builder().url(m3uUrl).build()).execute().body?.string() ?: ""
                    val lines = body.lines()
                    var currentName = "Kanal"
                    var currentLogo = ""
                    for (line in lines) {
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

                saveItemsToCache(type, loaded)

                withContext(Dispatchers.Main) {
                    showGridList(loaded, type, fromCache = false)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Hata: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun loadSeriesSeasons(seriesId: String, seriesTitle: String, seriesCover: String) {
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
                val body = client.newCall(Request.Builder().url(url).build()).execute().body?.string() ?: "{}"
                val root = JSONObject(body)
                val infoObj = root.optJSONObject("info")
                val resolvedCover = infoObj?.optString("cover").orEmpty().ifBlank { seriesCover }
                activeSeriesCover = resolvedCover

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
                            posterUrl = seasonPoster
                        )
                    )
                }

                withContext(Dispatchers.Main) {
                    showGridMode()
                    navLevel = NavLevel.SEASONS_LIST
                    tvHeaderTitle.text = "$seriesTitle (${seasonList.size} Sezon)"
                    items.clear()
                    items.addAll(seasonList)
                    recyclerGrid.adapter = GridAdapter(items, client) { handleItemClick(it) }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Dizi detayı alınamadı: ${e.message}", Toast.LENGTH_LONG).show()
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
            val ep = epArr.getJSONObject(i)
            val epId = ep.optString("id")
            val epNum = ep.optString("episode_num", "${i + 1}")
            val title = ep.optString("title").ifBlank { "$epNum. Bölüm" }
            val ext = ep.optString("container_extension", "mp4")
            val epInfo = ep.optJSONObject("info")
            val epPoster = epInfo?.optString("movie_image")
                .orEmpty()
                .ifBlank { ep.optString("movie_image") }
                .ifBlank { activeSeriesCover }
            val playUrl = "$host/series/$user/$pass/$epId.$ext"

            episodeList.add(
                GridItem(
                    id = epId,
                    title = "$epNum. $title",
                    subtitle = "$activeSeriesTitle - S$seasonNum",
                    iconRes = android.R.drawable.ic_media_play,
                    type = ItemType.CHANNEL,
                    streamUrl = playUrl,
                    posterUrl = epPoster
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
    }

    private fun navigateBack() {
        when (navLevel) {
            NavLevel.EPISODES_LIST -> loadSeriesSeasons(activeSeriesId, activeSeriesTitle, activeSeriesCover)
            NavLevel.SEASONS_LIST -> loadCategory("series", forceRefresh = false)
            NavLevel.ITEMS_LIST -> loadMainMenu()
            NavLevel.MAIN_MENU -> finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when (navLevel) {
            NavLevel.EPISODES_LIST -> loadSeriesSeasons(activeSeriesId, activeSeriesTitle, activeSeriesCover)
            NavLevel.SEASONS_LIST -> loadCategory("series", forceRefresh = false)
            NavLevel.ITEMS_LIST -> loadMainMenu()
            NavLevel.MAIN_MENU -> super.onBackPressed()
        }
    }

    private object PosterLoader {
        private val memoryCache = ConcurrentHashMap<String, Bitmap>()

        fun clearMemoryCache() {
            memoryCache.clear()
        }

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
                imageView.setImageBitmap(cachedBmp)
                imageView.scaleType = ImageView.ScaleType.CENTER_CROP
                return
            }

            owner.lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val req = Request.Builder().url(trimmed).build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@launch
                        val bytes = resp.body?.bytes() ?: return@launch
                        val options = BitmapFactory.Options().apply {
                            inSampleSize = 2
                        }
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return@launch
                        memoryCache[trimmed] = bmp
                        withContext(Dispatchers.Main) {
                            if (imageView.tag == url) {
                                imageView.setImageBitmap(bmp)
                                imageView.scaleType = ImageView.ScaleType.CENTER_CROP
                            }
                        }
                    }
                } catch (_: Exception) {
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
            holder.itemView.setOnClickListener { onClick(item) }
        }

        override fun getItemCount() = list.size
    }
}
