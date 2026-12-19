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
import androidx.recyclerview.widget.LinearLayoutManager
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
import java.util.UUID
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private enum class NavLevel {
        MAIN_MENU,
        CUSTOM_LISTS_MENU,
        ITEMS_LIST,
        SEASONS_LIST,
        EPISODES_LIST
    }

    private lateinit var layoutHeroBackdrop: FrameLayout
    private lateinit var layoutBrowserContainer: LinearLayout
    private lateinit var tvHeroTitle: TextView
    private lateinit var tvHeroMeta: TextView
    private lateinit var layoutCenteredMenu: LinearLayout

    private lateinit var recyclerGroups: RecyclerView
    private lateinit var recyclerGrid: RecyclerView
    private lateinit var tvHeaderTitle: TextView

    private lateinit var btnTabHome: Button
    private lateinit var btnTabLive: Button
    private lateinit var btnTabVod: Button
    private lateinit var btnTabSeries: Button
    private lateinit var btnSearch: Button
    private lateinit var btnSelectMode: Button
    private lateinit var btnMoveSelected: Button
    private lateinit var btnRefreshList: Button
    private lateinit var btnFilterGroup: Button
    private lateinit var btnBack: Button
    private lateinit var btnQuickSettings: Button
    private lateinit var btnAddPlaylist: Button

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val allCategoryItems = mutableListOf<GridItem>()
    private val items = mutableListOf<GridItem>()
    private val groupList = mutableListOf<String>()
    private val selectedKeys = linkedSetOf<String>()

    private var navLevel = NavLevel.MAIN_MENU
    private var currentCategoryType: String? = null
    private var activeCustomListId: String = ""
    private var activeCustomListName: String = ""
    private var activeGroupFilter: String = "Tümü"
    private var activeSearchQuery: String = ""
    private var isSelectionMode = false

    private var activeSeriesId: String = ""
    private var activeSeriesTitle: String = ""
    private var seasonsCache: JSONObject? = null
    private var isStartupSyncRunning = false
    private lateinit var qrPhoneImportHelper: QrPhoneImportHelper

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableFullScreen()
        setContentView(R.layout.activity_main)

        layoutHeroBackdrop = findViewById(R.id.layoutHeroBackdrop)
        layoutBrowserContainer = findViewById(R.id.layoutBrowserContainer)
        tvHeroTitle = findViewById(R.id.tvHeroTitle)
        tvHeroMeta = findViewById(R.id.tvHeroMeta)
        layoutCenteredMenu = findViewById(R.id.layoutCenteredMenu)

        recyclerGroups = findViewById(R.id.recyclerGroups)
        recyclerGrid = findViewById(R.id.recyclerGrid)
        tvHeaderTitle = findViewById(R.id.tvHeaderTitle)

        btnTabHome = findViewById(R.id.btnTabHome)
        btnTabLive = findViewById(R.id.btnTabLive)
        btnTabVod = findViewById(R.id.btnTabVod)
        btnTabSeries = findViewById(R.id.btnTabSeries)
        btnSearch = findViewById(R.id.btnSearch)
        btnSelectMode = findViewById(R.id.btnSelectMode)
        btnMoveSelected = findViewById(R.id.btnMoveSelected)
        btnRefreshList = findViewById(R.id.btnRefreshList)
        btnFilterGroup = findViewById(R.id.btnFilterGroup)
        btnBack = findViewById(R.id.btnBack)
        btnQuickSettings = findViewById(R.id.btnQuickSettings)
        btnAddPlaylist = findViewById(R.id.btnAddPlaylist)

        recyclerGroups.layoutManager = LinearLayoutManager(this)
        recyclerGroups.setHasFixedSize(true)

        recyclerGrid.layoutManager = GridLayoutManager(this, 5)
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
            tvHeroMeta.text = "Telefondan liste alındı, çekiliyor..."
            Toast.makeText(this, "Telefondan liste alındı! Çekiliyor...", Toast.LENGTH_SHORT).show()
            syncAllListsOnStartup(forceStart = true)
        }

        btnTabHome.setOnClickListener { loadMainMenu() }
        btnTabLive.setOnClickListener { loadCategory("live", forceRefresh = false) }
        btnTabVod.setOnClickListener { loadCategory("vod", forceRefresh = false) }
        btnTabSeries.setOnClickListener { loadCategory("series", forceRefresh = false) }

        btnBack.setOnClickListener { navigateBack() }
        btnSearch.setOnClickListener { showSearchDialog() }
        btnFilterGroup.setOnClickListener { showGroupFilterDialog() }
        btnSelectMode.setOnClickListener { toggleSelectionMode() }
        btnMoveSelected.setOnClickListener { showTransferSelectedDialog() }

        btnQuickSettings.setOnClickListener { showAddDialog() }
        btnAddPlaylist.setOnClickListener {
            if (navLevel == NavLevel.CUSTOM_LISTS_MENU) {
                showCreateCustomListDialog()
            } else {
                showAddDialog()
            }
        }

        btnRefreshList.setOnClickListener {
            val cat = currentCategoryType ?: "live"
            when (cat) {
                "favorites", "continue" -> loadSpecialList(cat)
                "custom" -> if (activeCustomListId.isNotBlank()) {
                    loadCustomListItems(activeCustomListId, activeCustomListName)
                } else {
                    loadCustomListsMenu()
                }
                else -> loadCategory(cat, forceRefresh = true)
            }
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

    private fun showHeroMode() {
        layoutBrowserContainer.visibility = View.GONE
        layoutHeroBackdrop.visibility = View.VISIBLE
    }

    private fun showBrowserMode(showGroupsColumn: Boolean) {
        layoutHeroBackdrop.visibility = View.GONE
        layoutBrowserContainer.visibility = View.VISIBLE
        recyclerGroups.visibility = if (showGroupsColumn) View.VISIBLE else View.GONE
    }

    private fun itemKey(item: GridItem): String {
        return if (item.streamUrl.isNotBlank()) {
            "${item.type.name}|${item.streamUrl}"
        } else {
            "${item.type.name}|${item.id}|${item.title}"
        }
    }

    private fun toggleSelectionMode() {
        if (navLevel != NavLevel.ITEMS_LIST) {
            Toast.makeText(this, "İşaretlemek için önce bir liste açın.", Toast.LENGTH_SHORT).show()
            return
        }
        isSelectionMode = !isSelectionMode
        if (!isSelectionMode) {
            selectedKeys.clear()
        }
        updateSelectionButtons()
        recyclerGrid.adapter?.notifyDataSetChanged()
    }

    private fun updateSelectionButtons() {
        btnSelectMode.text = if (isSelectionMode) "İptal" else "Seç"
        btnMoveSelected.visibility = if (isSelectionMode) View.VISIBLE else View.GONE
        btnMoveSelected.text = "Aktar (${selectedKeys.size})"
    }

    private fun toggleItemSelection(item: GridItem) {
        val key = itemKey(item)
        if (selectedKeys.contains(key)) {
            selectedKeys.remove(key)
        } else {
            selectedKeys.add(key)
        }
        updateSelectionButtons()
        recyclerGrid.adapter?.notifyDataSetChanged()
    }

    private fun readCustomListsArray(): JSONArray {
        val raw = getSharedPreferences("iptv_custom_lists", Context.MODE_PRIVATE)
            .getString("lists_json", "[]") ?: "[]"
        return try {
            JSONArray(raw)
        } catch (_: Throwable) {
            JSONArray()
        }
    }

    private fun writeCustomListsArray(arr: JSONArray) {
        getSharedPreferences("iptv_custom_lists", Context.MODE_PRIVATE)
            .edit()
            .putString("lists_json", arr.toString())
            .commit()
    }

    private fun showCreateCustomListDialog(onCreated: ((listId: String, listName: String) -> Unit)? = null) {
        val etName = EditText(this).apply { hint = "Örn: Spor, Haberler, Çocuk" }
        AlertDialog.Builder(this)
            .setTitle("Yeni Liste Oluştur")
            .setView(etName)
            .setPositiveButton("Oluştur") { _, _ ->
                val name = etName.text.toString().trim()
                if (name.isEmpty()) {
                    Toast.makeText(this, "Liste adı boş olamaz.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val id = UUID.randomUUID().toString()
                val arr = readCustomListsArray()
                val obj = JSONObject().apply {
                    put("id", id)
                    put("name", name)
                    put("items", JSONArray())
                }
                arr.put(obj)
                writeCustomListsArray(arr)
                Toast.makeText(this, "'$name' listesi oluşturuldu.", Toast.LENGTH_SHORT).show()
                if (onCreated != null) {
                    onCreated(id, name)
                } else if (navLevel == NavLevel.CUSTOM_LISTS_MENU) {
                    loadCustomListsMenu()
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun addItemsToCustomList(listId: String, targetItems: List<GridItem>) {
        if (targetItems.isEmpty()) return
        val arr = readCustomListsArray()
        var listName = "Liste"
        var addedCount = 0

        for (i in 0 until arr.length()) {
            val listObj = arr.optJSONObject(i) ?: continue
            if (listObj.optString("id") == listId) {
                listName = listObj.optString("name", "Liste")
                val existingArr = listObj.optJSONArray("items") ?: JSONArray()
                val existingUrls = HashSet<String>()
                for (j in 0 until existingArr.length()) {
                    val ex = existingArr.optJSONObject(j) ?: continue
                    val u = ex.optString("streamUrl").ifBlank { ex.optString("title") }
                    existingUrls.add(u)
                }

                for (item in targetItems) {
                    val marker = item.streamUrl.ifBlank { item.title }
                    if (existingUrls.contains(marker)) continue
                    val itemObj = JSONObject().apply {
                        put("id", item.id)
                        put("title", item.title)
                        put("subtitle", item.subtitle)
                        put("type", item.type.name)
                        put("streamUrl", item.streamUrl)
                        put("seriesId", item.seriesId)
                        put("infoText", item.infoText)
                    }
                    existingArr.put(itemObj)
                    existingUrls.add(marker)
                    addedCount++
                }
                listObj.put("items", existingArr)
                break
            }
        }

        writeCustomListsArray(arr)
        Toast.makeText(this, "$addedCount kanal '$listName' listesine eklendi.", Toast.LENGTH_SHORT).show()
    }

    private fun removeItemFromCustomList(listId: String, targetItem: GridItem) {
        val arr = readCustomListsArray()
        for (i in 0 until arr.length()) {
            val listObj = arr.optJSONObject(i) ?: continue
            if (listObj.optString("id") == listId) {
                val existingArr = listObj.optJSONArray("items") ?: JSONArray()
                val nextArr = JSONArray()
                for (j in 0 until existingArr.length()) {
                    val ex = existingArr.optJSONObject(j) ?: continue
                    val same = ex.optString("title") == targetItem.title &&
                        ex.optString("streamUrl") == targetItem.streamUrl
                    if (!same) nextArr.put(ex)
                }
                listObj.put("items", nextArr)
                break
            }
        }
        writeCustomListsArray(arr)
        Toast.makeText(this, "Listeden çıkarıldı: ${targetItem.title}", Toast.LENGTH_SHORT).show()
        loadCustomListItems(listId, activeCustomListName)
    }

    private fun deleteCustomList(listId: String, listName: String) {
        AlertDialog.Builder(this)
            .setTitle("Listeyi Sil")
            .setMessage("'$listName' listesi silinsin mi?")
            .setPositiveButton("Sil") { _, _ ->
                val arr = readCustomListsArray()
                val nextArr = JSONArray()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    if (obj.optString("id") != listId) nextArr.put(obj)
                }
                writeCustomListsArray(nextArr)
                loadCustomListsMenu()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showTransferSelectedDialog() {
        val chosen = allCategoryItems.filter { selectedKeys.contains(itemKey(it)) }
        if (chosen.isEmpty()) {
            Toast.makeText(this, "Önce en az bir kanal işaretleyin.", Toast.LENGTH_SHORT).show()
            return
        }
        showPickCustomListDialogForItems(chosen) {
            isSelectionMode = false
            selectedKeys.clear()
            updateSelectionButtons()
            recyclerGrid.adapter?.notifyDataSetChanged()
        }
    }

    private fun showPickCustomListDialogForItems(
        targetItems: List<GridItem>,
        onDone: (() -> Unit)? = null
    ) {
        val arr = readCustomListsArray()
        val listIds = ArrayList<String>(arr.length() + 1)
        val labels = ArrayList<String>(arr.length() + 1)

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            listIds.add(obj.optString("id"))
            val count = obj.optJSONArray("items")?.length() ?: 0
            labels.add("${obj.optString("name", "Liste")} ($count)")
        }
        labels.add("+ Yeni Liste Oluştur")

        AlertDialog.Builder(this)
            .setTitle("${targetItems.size} öğeyi hangi listeye geçireyim?")
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == listIds.size) {
                    showCreateCustomListDialog { newId, _ ->
                        addItemsToCustomList(newId, targetItems)
                        onDone?.invoke()
                    }
                } else {
                    addItemsToCustomList(listIds[which], targetItems)
                    onDone?.invoke()
                }
            }
            .show()
    }

    private fun showItemActionsDialog(item: GridItem) {
        if (currentCategoryType == "custom" && activeCustomListId.isNotBlank()) {
            val opts = arrayOf("Oynat", "Favoriye Ekle / Çıkar", "Bu Listeden Çıkar")
            AlertDialog.Builder(this)
                .setTitle(item.title)
                .setItems(opts) { _, which ->
                    when (which) {
                        0 -> handleItemClick(item)
                        1 -> toggleFavorite(item)
                        2 -> removeItemFromCustomList(activeCustomListId, item)
                    }
                }
                .show()
            return
        }

        val favLabel = if (isFavorite(item)) "Favorilerden Çıkar" else "Favoriye Ekle"
        val opts = arrayOf("Özel Listeye Geçir...", favLabel, "Seçim Modunu Aç")
        AlertDialog.Builder(this)
            .setTitle(item.title)
            .setItems(opts) { _, which ->
                when (which) {
                    0 -> showPickCustomListDialogForItems(listOf(item))
                    1 -> toggleFavorite(item)
                    2 -> {
                        if (!isSelectionMode) isSelectionMode = true
                        toggleItemSelection(item)
                    }
                }
            }
            .show()
    }

    private fun loadCustomListsMenu() {
        isSelectionMode = false
        selectedKeys.clear()
        updateSelectionButtons()

        navLevel = NavLevel.CUSTOM_LISTS_MENU
        currentCategoryType = "custom"
        activeCustomListId = ""
        activeCustomListName = ""
        activeGroupFilter = "Tümü"
        activeSearchQuery = ""

        val arr = readCustomListsArray()
        val folders = ArrayList<GridItem>(arr.length() + 1)
        folders.add(
            GridItem(
                id = "new_list",
                title = "+ Yeni Liste",
                subtitle = "Liste oluştur",
                iconRes = android.R.drawable.ic_input_add,
                type = ItemType.CUSTOM_LIST_FOLDER
            )
        )
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id")
            val name = obj.optString("name", "Liste")
            val count = obj.optJSONArray("items")?.length() ?: 0
            folders.add(
                GridItem(
                    id = id,
                    title = name,
                    subtitle = "$count Kanal",
                    iconRes = android.R.drawable.ic_menu_agenda,
                    type = ItemType.CUSTOM_LIST_FOLDER,
                    customListId = id
                )
            )
        }

        showBrowserMode(showGroupsColumn = false)
        tvHeaderTitle.text = "Listelerim (${arr.length()} Liste) — Silmek için uzun basın"
        items.clear()
        items.addAll(folders)
        recyclerGrid.adapter = GridAdapter(
            list = items,
            onClick = { folder ->
                if (folder.id == "new_list") {
                    showCreateCustomListDialog()
                } else {
                    loadCustomListItems(folder.customListId, folder.title)
                }
            },
            onLongClick = { folder ->
                if (folder.id != "new_list") {
                    deleteCustomList(folder.customListId, folder.title)
                }
            }
        )
    }

    private fun loadCustomListItems(listId: String, listName: String) {
        activeCustomListId = listId
        activeCustomListName = listName
        currentCategoryType = "custom"
        activeGroupFilter = "Tümü"
        activeSearchQuery = ""
        isSelectionMode = false
        selectedKeys.clear()
        updateSelectionButtons()

        val arr = readCustomListsArray()
        val list = mutableListOf<GridItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optString("id") == listId) {
                val rawItems = obj.optJSONArray("items") ?: JSONArray()
                for (j in 0 until rawItems.length()) {
                    val itemObj = rawItems.optJSONObject(j) ?: continue
                    val parsedType = runCatching { ItemType.valueOf(itemObj.optString("type")) }
                        .getOrDefault(ItemType.CHANNEL)
                    list.add(
                        GridItem(
                            id = itemObj.optString("id"),
                            title = itemObj.optString("title"),
                            subtitle = itemObj.optString("subtitle"),
                            iconRes = android.R.drawable.ic_media_play,
                            type = parsedType,
                            streamUrl = itemObj.optString("streamUrl"),
                            seriesId = itemObj.optString("seriesId"),
                            infoText = itemObj.optString("infoText"),
                            customListId = listId
                        )
                    )
                }
                break
            }
        }

        allCategoryItems.clear()
        allCategoryItems.addAll(list)
        rebuildGroupsColumn()
        applyFiltersAndShow(listName, "Özel Liste")
    }

    private fun isFavorite(item: GridItem): Boolean {
        val raw = getSharedPreferences("iptv_favs", Context.MODE_PRIVATE)
            .getString("fav_json", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optString("title") == item.title &&
                    obj.optString("streamUrl") == item.streamUrl &&
                    item.streamUrl.isNotBlank()
                ) {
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
                val same = obj.optString("title") == item.title &&
                    obj.optString("streamUrl") == item.streamUrl
                if (same) removed = true else nextArr.put(obj)
            }
        } catch (_: Throwable) {
        }

        if (!removed) {
            nextArr.put(JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("subtitle", item.subtitle)
                put("type", item.type.name)
                put("streamUrl", item.streamUrl)
                put("seriesId", item.seriesId)
                put("infoText", item.infoText)
            })
        }

        prefs.edit().putString("fav_json", nextArr.toString()).commit()
        Toast.makeText(
            this,
            if (removed) "Favorilerden çıkarıldı: ${item.title}" else "Favorilere eklendi: ${item.title}",
            Toast.LENGTH_SHORT
        ).show()

        if (currentCategoryType == "favorites") loadSpecialList("favorites")
    }

    private fun saveContinueWatching(item: GridItem, positionMs: Long) {
        if (currentCategoryType != "vod" && navLevel != NavLevel.EPISODES_LIST) return
        if (item.streamUrl.isBlank()) return

        val prefs = getSharedPreferences("iptv_continue", Context.MODE_PRIVATE)
        val raw = prefs.getString("continue_json", "[]") ?: "[]"
        val nextArr = JSONArray()

        val mins = (positionMs / 60000L).coerceAtLeast(0L)
        val sub = if (mins > 0) "${item.subtitle} • $mins. dk" else item.subtitle
        nextArr.put(JSONObject().apply {
            put("id", item.id)
            put("title", item.title)
            put("subtitle", sub)
            put("type", ItemType.CHANNEL.name)
            put("streamUrl", item.streamUrl)
            put("positionMs", positionMs)
            put("infoText", item.infoText)
        })

        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                if (nextArr.length() >= 30) break
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optString("streamUrl") != item.streamUrl) nextArr.put(obj)
            }
        } catch (_: Throwable) {
        }

        prefs.edit().putString("continue_json", nextArr.toString()).commit()
    }

    private fun getSavedPositionMs(streamUrl: String): Long {
        if (streamUrl.isBlank()) return 0L
        val raw = getSharedPreferences("iptv_continue", Context.MODE_PRIVATE)
            .getString("continue_json", "[]") ?: "[]"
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
        isSelectionMode = false
        selectedKeys.clear()
        updateSelectionButtons()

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
                        infoText = obj.optString("infoText")
                    )
                )
            }
        } catch (_: Throwable) {
        }

        allCategoryItems.clear()
        allCategoryItems.addAll(list)
        rebuildGroupsColumn()
        applyFiltersAndShow(label, "Yerel")
    }

    private fun rebuildGroupsColumn() {
        val groups = linkedSetOf("Tümü")
        for (item in allCategoryItems) {
            val part = item.subtitle.substringBefore("•").trim()
            if (part.isNotEmpty() && part.length <= 32) {
                groups.add(part)
            }
        }
        groupList.clear()
        groupList.addAll(groups)

        val showGroups = currentCategoryType == "live" && groupList.size > 1
        recyclerGroups.visibility = if (showGroups) View.VISIBLE else View.GONE
        if (showGroups) {
            recyclerGroups.adapter = GroupAdapter(groupList) { chosenGroup ->
                activeGroupFilter = chosenGroup
                val label = if (currentCategoryType == "custom") activeCustomListName else categoryLabel(currentCategoryType)
                applyFiltersAndShow(label, "Grup")
            }
        }
    }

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
                val label = if (currentCategoryType == "custom") activeCustomListName else categoryLabel(currentCategoryType)
                applyFiltersAndShow(label, "Filtreli")
            }
            .setNeutralButton("Temizle") { _, _ ->
                activeSearchQuery = ""
                val label = if (currentCategoryType == "custom") activeCustomListName else categoryLabel(currentCategoryType)
                applyFiltersAndShow(label, "Liste")
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showGroupFilterDialog() {
        if (navLevel != NavLevel.ITEMS_LIST || groupList.isEmpty()) {
            Toast.makeText(this, "Grup seçmek için önce bir liste açın.", Toast.LENGTH_SHORT).show()
            return
        }
        val groupArr = groupList.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Grup / Tür Seçin")
            .setItems(groupArr) { _, which ->
                activeGroupFilter = groupArr[which]
                val label = if (currentCategoryType == "custom") activeCustomListName else categoryLabel(currentCategoryType)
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
                item.subtitle.contains(activeGroupFilter, ignoreCase = true)
            matchGroup && matchQuery
        }

        val showGroups = currentCategoryType == "live" && groupList.size > 1
        showBrowserMode(showGroupsColumn = showGroups)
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
            onClick = { clicked ->
                if (isSelectionMode) toggleItemSelection(clicked) else handleItemClick(clicked)
            },
            onLongClick = { showItemActionsDialog(it) }
        )
        recyclerGrid.post {
            recyclerGrid.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }
    }

    private fun categoryLabel(type: String?): String = when (type) {
        "live" -> "Canlı yayın"
        "vod" -> "Filmler"
        "series" -> "Diziler"
        "favorites" -> "Favoriler"
        "continue" -> "Kaldığım Yer"
        "custom" -> "Listelerim"
        else -> "Liste"
    }

    private suspend fun syncSingleCategorySafely(
        type: String,
        prefs: android.content.SharedPreferences
    ): Int {
        return try {
            val list = fetchCategoryFromServer(type, prefs)
            if (list.isNotEmpty()) {
                withContext(Dispatchers.IO) { saveItemsToCache(type, list) }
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
                        tvHeroMeta.text = msg
                        tvHeaderTitle.text = "IPTV Yöneticisi + ($msg)"
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                    }
                } else if (mode == "m3u") {
                    val liveCount = syncSingleCategorySafely("live", prefs)
                    withContext(Dispatchers.Main) {
                        isStartupSyncRunning = false
                        val msg = if (liveCount >= 0) "M3U Kanal: $liveCount" else "M3U yüklenemedi"
                        tvHeroMeta.text = msg
                        tvHeaderTitle.text = "IPTV Yöneticisi + ($msg)"
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                    }
                } else {
                    withContext(Dispatchers.Main) { isStartupSyncRunning = false }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    isStartupSyncRunning = false
                    val err = t.message ?: t.javaClass.simpleName
                    tvHeroMeta.text = "Hata: $err"
                    Toast.makeText(this@MainActivity, "Hata: $err", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun loadMainMenu() {
        isSelectionMode = false
        selectedKeys.clear()
        updateSelectionButtons()

        navLevel = NavLevel.MAIN_MENU
        currentCategoryType = null
        activeCustomListId = ""
        activeCustomListName = ""
        activeGroupFilter = "Tümü"
        activeSearchQuery = ""

        showHeroMode()
        tvHeroTitle.text = "IPTV Yöneticisi +"

        val menuItems = listOf(
            GridItem("1", "Canlı yayın", "Xtream / M3U", android.R.drawable.ic_menu_slideshow, ItemType.CATEGORY_LIVE),
            GridItem("2", "Filmler", "VOD Arşivi", android.R.drawable.ic_media_play, ItemType.CATEGORY_VOD),
            GridItem("3", "Diziler", "Sezon & Bölüm", android.R.drawable.ic_menu_sort_by_size, ItemType.CATEGORY_SERIES),
            GridItem("4", "Listelerim", "Özel Listeler", android.R.drawable.ic_menu_agenda, ItemType.CATEGORY_CUSTOM_LISTS),
            GridItem("5", "Favoriler", "Uzun Bas: Ekle", android.R.drawable.btn_star_big_on, ItemType.CATEGORY_FAVORITES),
            GridItem("6", "Kaldığım Yer", "Devam Et", android.R.drawable.ic_menu_recent_history, ItemType.CATEGORY_CONTINUE)
        )

        layoutCenteredMenu.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val density = resources.displayMetrics.density
        val cardWidthPx = (146 * density).toInt()
        val cardHeightPx = (118 * density).toInt()
        val marginPx = (8 * density).toInt()

        for ((index, menuItem) in menuItems.withIndex()) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(cardWidthPx, cardHeightPx).apply {
                    setMargins(marginPx, marginPx, marginPx, marginPx)
                }
                background = resources.getDrawable(R.drawable.afx_menu_card_bg, theme)
                isFocusable = true
                isFocusableInTouchMode = true
                setPadding(10, 10, 10, 10)
            }

            val icon = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams((36 * density).toInt(), (36 * density).toInt())
                setImageResource(menuItem.iconRes)
                setColorFilter(Color.WHITE)
            }
            val title = TextView(this).apply {
                text = menuItem.title
                setTextColor(Color.WHITE)
                textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = android.view.Gravity.CENTER
                setPadding(0, 8, 0, 0)
            }
            card.addView(icon)
            card.addView(title)

            card.setOnFocusChangeListener { v, hasFocus ->
                v.scaleX = if (hasFocus) 1.08f else 1.0f
                v.scaleY = if (hasFocus) 1.08f else 1.0f
                v.translationZ = if (hasFocus) 12f else 0f
            }
            card.setOnClickListener { handleItemClick(menuItem) }
            layoutCenteredMenu.addView(card)

            if (index == 0) card.requestFocus()
        }
    }

    private fun handleItemClick(item: GridItem) {
        when (item.type) {
            ItemType.CATEGORY_LIVE -> loadCategory("live", forceRefresh = false)
            ItemType.CATEGORY_VOD -> loadCategory("vod", forceRefresh = false)
            ItemType.CATEGORY_SERIES -> loadCategory("series", forceRefresh = false)
            ItemType.CATEGORY_CUSTOM_LISTS -> loadCustomListsMenu()
            ItemType.CUSTOM_LIST_FOLDER -> loadCustomListItems(item.customListId, item.title)
            ItemType.CATEGORY_FAVORITES -> loadSpecialList("favorites")
            ItemType.CATEGORY_CONTINUE -> loadSpecialList("continue")
            ItemType.SERIES_ITEM -> loadSeriesSeasons(item.seriesId, item.title, item.infoText)
            ItemType.SEASON_ITEM -> loadSeasonEpisodes(item.seasonNum)
            ItemType.CHANNEL -> {
                if (currentCategoryType == "vod") showVodInfoAndPlay(item) else openPlayerForItem(item)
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
                    val info = JSONObject(body).optJSONObject("info")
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
                        detailText = listOf(parts.joinToString(" • "), plot).filter { it.isNotBlank() }.joinToString("\n\n")
                    }
                }
            } catch (_: Throwable) {
            }

            withContext(Dispatchers.Main) {
                val savedMs = getSavedPositionMs(vodItem.streamUrl)
                val playLabel = if (savedMs > 5000L) "Kaldığı Yerden İzle (${savedMs / 60000L}. dk)" else "İzle"
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(vodItem.title)
                    .setMessage(detailText.ifBlank { "Film bilgisi bulunamadı." })
                    .setPositiveButton(playLabel) { _, _ -> openPlayerForItem(vodItem) }
                    .setNeutralButton("Listeye Geçir") { _, _ -> showPickCustomListDialogForItems(listOf(vodItem)) }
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

        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra("STREAM_URL", clickedItem.streamUrl)
            putExtra("STREAM_TITLE", clickedItem.title)
        })
    }

    private fun saveItemsToCache(type: String, list: List<GridItem>) {
        if (list.isEmpty()) return
        try {
            val file = File(cacheDir, "channels_$type.json")
            BufferedWriter(FileWriter(file, false)).use { writer ->
                writer.write("[")
                for (i in list.indices) {
                    val item = list[i]
                    val obj = JSONObject().apply {
                        put("id", item.id)
                        put("title", item.title)
                        put("subtitle", item.subtitle)
                        put("type", item.type.name)
                        put("streamUrl", item.streamUrl)
                        put("seriesId", item.seriesId)
                        put("infoText", item.infoText)
                    }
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
            "QR Kod ile Telefondan Yükle",
            "Yeni Özel Liste Oluştur"
        )
        AlertDialog.Builder(this)
            .setTitle("Kaynak Seçin")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showXtreamDialog()
                    1 -> showM3uDialog()
                    2 -> qrPhoneImportHelper.startImportDialog()
                    3 -> showCreateCustomListDialog()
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
                        loaded.add(
                            GridItem(
                                id = seriesId,
                                title = name,
                                subtitle = sub,
                                iconRes = android.R.drawable.ic_menu_sort_by_size,
                                type = ItemType.SERIES_ITEM,
                                seriesId = seriesId,
                                posterUrl = "",
                                infoText = listOf(sub, genre, plot).filter { it.isNotBlank() }.joinToString("\n")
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
        isSelectionMode = false
        selectedKeys.clear()
        updateSelectionButtons()

        currentCategoryType = type
        activeGroupFilter = "Tümü"
        activeSearchQuery = ""

        val prefs = getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val mode = prefs.getString("mode", "") ?: ""
        if (mode.isEmpty()) {
            Toast.makeText(this, "Önce sağ alttan Xtream veya M3U ekleyin!", Toast.LENGTH_SHORT).show()
            return
        }

        lifecycleScope.launch {
            if (!forceRefresh) {
                val cached = loadItemsFromCache(type)
                if (cached != null) {
                    allCategoryItems.clear()
                    allCategoryItems.addAll(cached)
                    rebuildGroupsColumn()
                    applyFiltersAndShow(categoryLabel(type), "Önbellek")
                    return@launch
                }
            }

            Toast.makeText(this@MainActivity, "Liste sunucudan çekiliyor...", Toast.LENGTH_SHORT).show()
            try {
                val loaded = fetchCategoryFromServer(type, prefs)
                withContext(Dispatchers.IO) { saveItemsToCache(type, loaded) }
                allCategoryItems.clear()
                allCategoryItems.addAll(loaded)
                rebuildGroupsColumn()
                applyFiltersAndShow(categoryLabel(type), "Sunucu")
            } catch (t: Throwable) {
                Toast.makeText(this@MainActivity, "Hata: ${t.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun loadSeriesSeasons(seriesId: String, seriesTitle: String, seriesInfo: String) {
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
                } else seriesInfo

                val episodesObj = root.optJSONObject("episodes") ?: JSONObject()
                seasonsCache = episodesObj

                val seasonList = mutableListOf<GridItem>()
                val keys = episodesObj.keys().asSequence().toList().sortedBy { it.toIntOrNull() ?: 0 }
                for (seasonKey in keys) {
                    val epCount = episodesObj.optJSONArray(seasonKey)?.length() ?: 0
                    seasonList.add(
                        GridItem(
                            id = seasonKey,
                            title = "$seasonKey. Sezon",
                            subtitle = "$epCount Bölüm",
                            iconRes = android.R.drawable.ic_menu_sort_by_size,
                            type = ItemType.SEASON_ITEM,
                            seasonNum = seasonKey,
                            infoText = metaSummary
                        )
                    )
                }

                withContext(Dispatchers.Main) {
                    showBrowserMode(showGroupsColumn = false)
                    navLevel = NavLevel.SEASONS_LIST
                    tvHeaderTitle.text = if (metaSummary.isNotBlank()) "$seriesTitle • $metaSummary" else "$seriesTitle (${seasonList.size} Sezon)"
                    items.clear()
                    items.addAll(seasonList)
                    recyclerGrid.adapter = GridAdapter(
                        list = items,
                        onClick = { handleItemClick(it) },
                        onLongClick = { showItemActionsDialog(it) }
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
            val subText = if (duration.isNotEmpty()) "$activeSeriesTitle - S$seasonNum • $duration" else "$activeSeriesTitle - S$seasonNum"
            episodeList.add(
                GridItem(
                    id = epId,
                    title = "$epNum. $title",
                    subtitle = subText,
                    iconRes = android.R.drawable.ic_media_play,
                    type = ItemType.CHANNEL,
                    streamUrl = "$host/series/$user/$pass/$epId.$ext",
                    infoText = epInfo?.optString("plot").orEmpty().trim()
                )
            )
        }

        showBrowserMode(showGroupsColumn = false)
        navLevel = NavLevel.EPISODES_LIST
        tvHeaderTitle.text = "$activeSeriesTitle - $seasonNum. Sezon (${episodeList.size} Bölüm)"
        items.clear()
        items.addAll(episodeList)
        recyclerGrid.adapter = GridAdapter(
            list = items,
            onClick = { handleItemClick(it) },
            onLongClick = { showItemActionsDialog(it) }
        )
    }

    private fun navigateBack() {
        if (isSelectionMode) {
            toggleSelectionMode()
            return
        }
        when (navLevel) {
            NavLevel.EPISODES_LIST -> loadSeriesSeasons(activeSeriesId, activeSeriesTitle, "")
            NavLevel.SEASONS_LIST -> loadCategory("series", forceRefresh = false)
            NavLevel.ITEMS_LIST -> if (currentCategoryType == "custom") loadCustomListsMenu() else loadMainMenu()
            NavLevel.CUSTOM_LISTS_MENU -> loadMainMenu()
            NavLevel.MAIN_MENU -> finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (isSelectionMode) {
            toggleSelectionMode()
            return
        }
        when (navLevel) {
            NavLevel.EPISODES_LIST -> loadSeriesSeasons(activeSeriesId, activeSeriesTitle, "")
            NavLevel.SEASONS_LIST -> loadCategory("series", forceRefresh = false)
            NavLevel.ITEMS_LIST -> if (currentCategoryType == "custom") loadCustomListsMenu() else loadMainMenu()
            NavLevel.CUSTOM_LISTS_MENU -> loadMainMenu()
            NavLevel.MAIN_MENU -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    inner class GroupAdapter(
        private val groups: List<String>,
        private val onSelect: (String) -> Unit
    ) : RecyclerView.Adapter<GroupAdapter.VH>() {

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val tvGroup: TextView = v.findViewById(android.R.id.text1)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val tv = TextView(parent.context).apply {
                id = android.R.id.text1
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setPadding(24, 22, 24, 22)
                textSize = 14f
                isFocusable = true
                isFocusableInTouchMode = true
            }
            return VH(tv)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val g = groups[position]
            val selected = g == activeGroupFilter
            holder.tvGroup.text = if (selected) "⚡ $g" else g
            holder.tvGroup.setBackgroundColor(
                if (selected) Color.parseColor("#4A148C") else Color.parseColor("#16161C")
            )
            holder.tvGroup.setTextColor(Color.WHITE)

            holder.tvGroup.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) {
                    v.setBackgroundColor(Color.parseColor("#7B2CBF"))
                    holder.tvGroup.setTextColor(Color.parseColor("#FFD700"))
                } else {
                    v.setBackgroundColor(
                        if (g == activeGroupFilter) Color.parseColor("#4A148C") else Color.parseColor("#16161C")
                    )
                    holder.tvGroup.setTextColor(Color.WHITE)
                }
            }
            holder.tvGroup.setOnClickListener {
                onSelect(g)
                notifyDataSetChanged()
            }
        }

        override fun getItemCount() = groups.size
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
            val checked = isSelectionMode && selectedKeys.contains(itemKey(item))
            holder.title.text = if (checked) "[✓] ${item.title}" else item.title
            holder.sub.text = item.subtitle
            holder.icon.setImageResource(item.iconRes)
            holder.icon.scaleType = ImageView.ScaleType.FIT_CENTER

            fun applyState(hasFocus: Boolean) {
                when {
                    hasFocus -> {
                        holder.itemView.setBackgroundColor(Color.parseColor("#7B2CBF"))
                        holder.itemView.scaleX = 1.06f
                        holder.itemView.scaleY = 1.06f
                        holder.title.setTextColor(Color.parseColor("#FFD700"))
                    }
                    checked -> {
                        holder.itemView.setBackgroundColor(Color.parseColor("#2E7D32"))
                        holder.itemView.scaleX = 1.0f
                        holder.itemView.scaleY = 1.0f
                        holder.title.setTextColor(Color.WHITE)
                    }
                    else -> {
                        holder.itemView.setBackgroundColor(Color.parseColor("#181820"))
                        holder.itemView.scaleX = 1.0f
                        holder.itemView.scaleY = 1.0f
                        holder.title.setTextColor(Color.WHITE)
                    }
                }
            }

            applyState(holder.itemView.hasFocus())
            holder.itemView.setOnFocusChangeListener { _, hasFocus -> applyState(hasFocus) }
            holder.itemView.setOnClickListener { onClick(item) }
            holder.itemView.setOnLongClickListener {
                onLongClick(item)
                true
            }
        }

        override fun getItemCount() = list.size
    }
}
