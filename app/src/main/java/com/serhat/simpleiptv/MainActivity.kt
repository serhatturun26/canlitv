package com.serhat.simpleiptv

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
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

class MainActivity : AppCompatActivity() {

    private lateinit var recyclerGrid: RecyclerView
    private lateinit var tvHeaderTitle: TextView
    private val client = OkHttpClient()
    private val items = mutableListOf<GridItem>()
    private var isShowingChannels = false
    private var currentCategoryType: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullScreen()
        setContentView(R.layout.activity_main)

        recyclerGrid = findViewById(R.id.recyclerGrid)
        tvHeaderTitle = findViewById(R.id.tvHeaderTitle)

        recyclerGrid.layoutManager = GridLayoutManager(this, 6)

        findViewById<Button>(R.id.btnRefreshList).setOnClickListener {
            val cat = currentCategoryType ?: "live"
            fetchChannels(cat, forceRefresh = true)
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
    }

    private fun loadMainMenu() {
        isShowingChannels = false
        currentCategoryType = null
        tvHeaderTitle.text = "IPTV Yöneticisi +"
        items.clear()

        items.add(GridItem("1", "Canlı TV", "Xtream / M3U", android.R.drawable.ic_menu_slideshow, ItemType.CATEGORY_LIVE))
        items.add(GridItem("2", "Filmler", "VOD Arşivi", android.R.drawable.ic_media_play, ItemType.CATEGORY_VOD))
        items.add(GridItem("3", "Diziler", "Sezon & Bölüm", android.R.drawable.ic_menu_sort_by_size, ItemType.CATEGORY_SERIES))
        items.add(GridItem("4", "Xtream Giriş", "Sunucu Ayarla", android.R.drawable.ic_menu_manage, ItemType.ADD_XTREAM))
        items.add(GridItem("5", "M3U8 Linki", "URL Yükle", android.R.drawable.ic_menu_upload, ItemType.ADD_M3U))

        recyclerGrid.adapter = GridAdapter(items) { item ->
            when (item.type) {
                ItemType.ADD_XTREAM -> showXtreamDialog()
                ItemType.ADD_M3U -> showM3uDialog()
                ItemType.CATEGORY_LIVE -> fetchChannels("live", forceRefresh = false)
                ItemType.CATEGORY_VOD -> fetchChannels("vod", forceRefresh = false)
                ItemType.CATEGORY_SERIES -> Toast.makeText(this, "Dizi modülü hazır", Toast.LENGTH_SHORT).show()
                ItemType.CHANNEL -> {
                    val intent = Intent(this, PlayerActivity::class.java)
                    intent.putExtra("STREAM_URL", item.streamUrl)
                    startActivity(intent)
                }
            }
        }
    }

    private fun clearCacheFiles() {
        File(cacheDir, "channels_live.json").delete()
        File(cacheDir, "channels_vod.json").delete()
    }

    private fun saveChannelsToCache(type: String, list: List<GridItem>) {
        val arr = JSONArray()
        for (item in list) {
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("title", item.title)
            obj.put("subtitle", item.subtitle)
            obj.put("streamUrl", item.streamUrl)
            arr.put(obj)
        }
        File(cacheDir, "channels_$type.json").writeText(arr.toString())
    }

    private fun loadChannelsFromCache(type: String): List<GridItem>? {
        val file = File(cacheDir, "channels_$type.json")
        if (!file.exists()) return null
        return try {
            val arr = JSONArray(file.readText())
            val list = mutableListOf<GridItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    GridItem(
                        id = obj.optString("id"),
                        title = obj.optString("title"),
                        subtitle = obj.optString("subtitle"),
                        iconRes = android.R.drawable.ic_media_play,
                        type = ItemType.CHANNEL,
                        streamUrl = obj.optString("streamUrl")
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
        layout.addView(etHost); layout.addView(etUser); layout.addView(etPass)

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
                Toast.makeText(this, "Xtream kaydedildi! Canlı TV'ye tıklayın.", Toast.LENGTH_SHORT).show()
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

    private fun fetchChannels(type: String, forceRefresh: Boolean) {
        currentCategoryType = type
        val prefs = getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val mode = prefs.getString("mode", "") ?: ""

        if (mode.isEmpty()) {
            Toast.makeText(this, "Önce Xtream veya M3U bilgisi girin!", Toast.LENGTH_SHORT).show()
            return
        }

        if (!forceRefresh) {
            val cached = loadChannelsFromCache(type)
            if (cached != null) {
                showChannelList(cached, fromCache = true)
                return
            }
        }

        Toast.makeText(this, "Kanallar sunucudan alınıyor...", Toast.LENGTH_SHORT).show()

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val loadedChannels = mutableListOf<GridItem>()
                if (mode == "xtream") {
                    val host = prefs.getString("host", "")
                    val user = prefs.getString("user", "")
                    val pass = prefs.getString("pass", "")
                    val action = if (type == "live") "get_live_streams" else "get_vod_streams"
                    val apiUrl = "$host/player_api.php?username=$user&password=$pass&action=$action"

                    val response = client.newCall(Request.Builder().url(apiUrl).build()).execute()
                    val jsonArr = JSONArray(response.body?.string() ?: "[]")

                    for (i in 0 until minOf(jsonArr.length(), 150)) {
                        val obj = jsonArr.getJSONObject(i)
                        val name = obj.optString("name", "Kanal $i")
                        val streamId = obj.optString("stream_id")
                        val ext = obj.optString("container_extension", "m3u8")
                        val playUrl = if (type == "live") "$host/live/$user/$pass/$streamId.m3u8"
                        else "$host/movie/$user/$pass/$streamId.$ext"

                        loadedChannels.add(
                            GridItem(streamId, name, "HD Yayın", android.R.drawable.ic_media_play, ItemType.CHANNEL, playUrl)
                        )
                    }
                } else if (mode == "m3u") {
                    val m3uUrl = prefs.getString("m3u_url", "") ?: ""
                    val response = client.newCall(Request.Builder().url(m3uUrl).build()).execute()
                    val lines = (response.body?.string() ?: "").lines()
                    var currentName = "Kanal"
                    for (line in lines) {
                        if (line.startsWith("#EXTINF:")) {
                            currentName = line.substringAfterLast(",").trim()
                        } else if (line.startsWith("http")) {
                            loadedChannels.add(
                                GridItem("", currentName, "M3U8", android.R.drawable.ic_media_play, ItemType.CHANNEL, line.trim())
                            )
                        }
                    }
                }

                saveChannelsToCache(type, loadedChannels)

                withContext(Dispatchers.Main) {
                    showChannelList(loadedChannels, fromCache = false)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Hata: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showChannelList(channelList: List<GridItem>, fromCache: Boolean) {
        isShowingChannels = true
        val sourceTag = if (fromCache) "Önbellek" else "Yeni"
        tvHeaderTitle.text = "Kanallar (${channelList.size}) [$sourceTag]"
        items.clear()
        items.addAll(channelList)
        recyclerGrid.adapter?.notifyDataSetChanged()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (isShowingChannels) {
            loadMainMenu()
        } else {
            super.onBackPressed()
        }
    }

    class GridAdapter(
        private val list: List<GridItem>,
        private val onClick: (GridItem) -> Unit
    ) : RecyclerView.Adapter<GridAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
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
            holder.icon.setImageResource(item.iconRes)
            holder.title.text = item.title
            holder.sub.text = item.subtitle
            holder.itemView.setOnClickListener { onClick(item) }
        }

        override fun getItemCount() = list.size
    }
}
