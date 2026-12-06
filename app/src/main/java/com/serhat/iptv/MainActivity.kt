package com.serhat.iptv

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private companion object {
        const val POSTER_COLUMNS = 4
    }

    private enum class Section { LIVE, MOVIES, SERIES }
    private enum class SeriesViewMode { SERIES_LIST, EPISODES_LIST }

    private var currentSection = Section.MOVIES
    private var seriesViewMode = SeriesViewMode.SERIES_LIST

    private var currentServer = ""
    private var currentUser = ""
    private var currentPass = ""

    private var liveChannels: List<Channel> = emptyList()
    private var movieChannels: List<Channel> = emptyList()
    private var allSeries: List<SeriesItem> = emptyList()
    private var currentEpisodes: List<Channel> = emptyList()

    private var vodCategories: List<MediaCategory> = emptyList()
    private var seriesCategories: List<MediaCategory> = emptyList()
    private var selectedMovieCategoryId: String? = null
    private var selectedMovieCategoryName: String = "Tüm Kategoriler"
    private var selectedSeriesCategoryId: String? = null
    private var selectedSeriesCategoryName: String = "Tüm Kategoriler"

    private val collapsedCategoryIds = mutableSetOf<String>()

    private var displayedPlayables: List<Channel> = emptyList()
    private var displayedSeries: List<SeriesItem> = emptyList()

    private var selectedMovie: Channel? = null
    private var selectedSeriesItem: SeriesItem? = null

    private var channelListAdapter: ChannelAdapter? = null
    private var posterGridAdapter: PosterGridAdapter? = null

    private lateinit var etServer: EditText
    private lateinit var etUsername: EditText
    private lateinit var etPassword: EditText
    private lateinit var etM3uUrl: EditText
    private lateinit var btnLoad: TextView
    private lateinit var topFilterBar: LinearLayout
    private lateinit var btnToggleSearch: TextView
    private lateinit var btnTabMovies: TextView
    private lateinit var btnTabSeries: TextView
    private lateinit var btnCategory: TextView
    private lateinit var tvActiveCategory: TextView
    private lateinit var btnBackToSeries: TextView
    private lateinit var detailCard: LinearLayout
    private lateinit var ivDetailCover: ImageView
    private lateinit var tvDetailTitle: TextView
    private lateinit var tvDetailMeta: TextView
    private lateinit var tvDetailPlot: TextView
    private lateinit var btnDetailAction: TextView
    private lateinit var btnDetailClose: TextView
    private lateinit var etSearch: EditText
    private lateinit var rvChannels: RecyclerView
    private lateinit var loginPanel: LinearLayout
    private lateinit var qrBox: LinearLayout
    private lateinit var ivQrCode: ImageView
    private lateinit var tvQrAddress: TextView
    private lateinit var btnShowQr: TextView
    private lateinit var btnNavLive: TextView
    private lateinit var btnNavMoviesSeries: TextView
    private lateinit var btnNavLogin: TextView

    private lateinit var remoteServer: LocalRemoteServer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            setContentView(R.layout.activity_main)

            val prefs = getSharedPreferences("iptv_prefs", Context.MODE_PRIVATE)
            etServer = findViewById(R.id.etServer)
            etUsername = findViewById(R.id.etUsername)
            etPassword = findViewById(R.id.etPassword)
            etM3uUrl = findViewById(R.id.etM3uUrl)
            btnLoad = findViewById(R.id.btnLoad)
            topFilterBar = findViewById(R.id.topFilterBar)
            btnToggleSearch = findViewById(R.id.btnToggleSearch)
            btnTabMovies = findViewById(R.id.btnTabMovies)
            btnTabSeries = findViewById(R.id.btnTabSeries)
            btnCategory = findViewById(R.id.btnCategory)
            tvActiveCategory = findViewById(R.id.tvActiveCategory)
            btnBackToSeries = findViewById(R.id.btnBackToSeries)
            detailCard = findViewById(R.id.detailCard)
            ivDetailCover = findViewById(R.id.ivDetailCover)
            tvDetailTitle = findViewById(R.id.tvDetailTitle)
            tvDetailMeta = findViewById(R.id.tvDetailMeta)
            tvDetailPlot = findViewById(R.id.tvDetailPlot)
            btnDetailAction = findViewById(R.id.btnDetailAction)
            btnDetailClose = findViewById(R.id.btnDetailClose)
            etSearch = findViewById(R.id.etSearch)
            rvChannels = findViewById(R.id.rvChannels)
            loginPanel = findViewById(R.id.loginPanel)
            qrBox = findViewById(R.id.qrBox)
            ivQrCode = findViewById(R.id.ivQrCode)
            tvQrAddress = findViewById(R.id.tvQrAddress)
            btnShowQr = findViewById(R.id.btnShowQr)
            btnNavLive = findViewById(R.id.btnNavLive)
            btnNavMoviesSeries = findViewById(R.id.btnNavMoviesSeries)
            btnNavLogin = findViewById(R.id.btnNavLogin)

            etServer.setText(prefs.getString("server", ""))
            etUsername.setText(prefs.getString("user", ""))
            etPassword.setText(prefs.getString("pass", ""))
            etM3uUrl.setText(prefs.getString("m3u_url", ""))

            remoteServer = LocalRemoteServer(lifecycleScope) { payload ->
                applyRemotePayload(payload)
            }
            remoteServer.start()

            setupButtonFocusVisuals()
            refreshBarColors()

            btnShowQr.setOnClickListener {
                if (qrBox.visibility == View.VISIBLE) {
                    qrBox.visibility = View.GONE
                } else {
                    val url = remoteServer.getDeviceLocalUrl()
                    if (url != null) {
                        val qrBitmap = generateQrBitmap(url, 400)
                        if (qrBitmap != null) {
                            ivQrCode.setImageBitmap(qrBitmap)
                            tvQrAddress.text = "Aynı ağdaki telefondan okutun:\n$url"
                            qrBox.visibility = View.VISIBLE
                        } else {
                            Toast.makeText(this, "QR kod oluşturulamadı", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        Toast.makeText(
                            this,
                            "Yerel IP bulunamadı. Wi-Fi veya aynı ağa bağlı olduğunuzdan emin olun.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }

            btnLoad.setOnClickListener {
                val s = etServer.text.toString().trim()
                val u = etUsername.text.toString().trim()
                val p = etPassword.text.toString().trim()
                val m3u = etM3uUrl.text.toString().trim()

                if (s.isNotEmpty() && u.isNotEmpty() && p.isNotEmpty()) {
                    prefs.edit().putString("server", s).putString("user", u).putString("pass", p).apply()
                    loadXtreamAll(s, u, p, showProgressToast = true)
                } else if (m3u.isNotEmpty()) {
                    prefs.edit().putString("m3u_url", m3u).apply()
                    loadM3uChannels(m3u)
                } else {
                    Toast.makeText(this, "Xtream bilgileri veya M3U8 URL girin ya da QR ile yükleyin", Toast.LENGTH_SHORT).show()
                }
            }

            btnToggleSearch.setOnClickListener {
                if (etSearch.visibility == View.VISIBLE && etSearch.text.isEmpty()) {
                    etSearch.visibility = View.GONE
                    focusListSoon()
                } else {
                    etSearch.visibility = View.VISIBLE
                    focusSearchAndShowKeyboard()
                }
            }

            btnTabMovies.setOnClickListener {
                selectSection(Section.MOVIES)
                focusListSoon()
            }
            btnTabSeries.setOnClickListener {
                selectSection(Section.SERIES)
                focusListSoon()
            }
            btnCategory.setOnClickListener { openCategoryDialog() }

            btnBackToSeries.setOnClickListener {
                returnToSeriesList()
                focusListSoon()
            }

            btnNavLive.setOnClickListener {
                loginPanel.visibility = View.GONE
                selectSection(Section.LIVE)
                focusListSoon()
            }

            btnNavMoviesSeries.setOnClickListener {
                loginPanel.visibility = View.GONE
                if (currentSection == Section.LIVE) {
                    selectSection(Section.MOVIES)
                } else {
                    selectSection(currentSection)
                }
                focusListSoon()
            }

            btnNavLogin.setOnClickListener {
                val willShow = loginPanel.visibility != View.VISIBLE
                loginPanel.visibility = if (willShow) View.VISIBLE else View.GONE
                refreshBarColors()
                if (willShow) {
                    btnShowQr.requestFocus()
                } else {
                    focusListSoon()
                }
            }

            btnDetailClose.setOnClickListener {
                detailCard.visibility = View.GONE
                selectedMovie = null
                selectedSeriesItem = null
                focusListSoon()
            }

            btnDetailAction.setOnClickListener {
                val movie = selectedMovie
                val series = selectedSeriesItem
                if (movie != null) {
                    openPlayerWithList(displayedPlayables.ifEmpty { movieChannels }, movie)
                } else if (series != null) {
                    detailCard.visibility = View.GONE
                    loadEpisodesForSeries(series)
                }
            }

            etSearch.setOnClickListener { focusSearchAndShowKeyboard() }
            etSearch.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    showKeyboardForSearch()
                }
            }

            etSearch.addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    applyCurrentFilters(s?.toString()?.trim()?.lowercase().orEmpty())
                }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            })

            onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (detailCard.visibility == View.VISIBLE) {
                        detailCard.visibility = View.GONE
                        selectedMovie = null
                        selectedSeriesItem = null
                        focusListSoon()
                    } else if (currentSection == Section.SERIES && seriesViewMode == SeriesViewMode.EPISODES_LIST) {
                        returnToSeriesList()
                        focusListSoon()
                    } else if (etSearch.visibility == View.VISIBLE && currentSection != Section.LIVE) {
                        if (etSearch.text.isNotEmpty()) {
                            etSearch.setText("")
                        } else {
                            etSearch.visibility = View.GONE
                            focusListSoon()
                        }
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            })

            btnShowQr.post {
                if (loginPanel.visibility == View.VISIBLE) {
                    btnShowQr.requestFocus()
                    refreshBarColors()
                }
            }

            restoreFromCacheIfAvailable()
        } catch (e: Exception) {
            Toast.makeText(this, "Başlatma hatası: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun setupButtonFocusVisuals() {
        val allButtons = listOf(
            btnShowQr,
            btnLoad,
            btnToggleSearch,
            btnTabMovies,
            btnTabSeries,
            btnCategory,
            btnBackToSeries,
            btnDetailAction,
            btnDetailClose,
            btnNavLive,
            btnNavMoviesSeries,
            btnNavLogin
        )
        for (btn in allButtons) {
            btn.setOnFocusChangeListener { _, _ ->
                refreshBarColors()
            }
        }
    }

    private fun refreshBarColors() {
        val activeSectionColor = Color.parseColor("#FFA000")
        val focusedColor = Color.parseColor("#FFD600")
        val normalColor = Color.parseColor("#D4D4D4")

        btnShowQr.setTextColor(if (btnShowQr.isFocused) focusedColor else activeSectionColor)
        btnLoad.setTextColor(if (btnLoad.isFocused) focusedColor else activeSectionColor)

        btnTabMovies.setTextColor(
            when {
                btnTabMovies.isFocused -> focusedColor
                currentSection == Section.MOVIES -> activeSectionColor
                else -> normalColor
            }
        )
        btnTabSeries.setTextColor(
            when {
                btnTabSeries.isFocused -> focusedColor
                currentSection == Section.SERIES -> activeSectionColor
                else -> normalColor
            }
        )
        btnToggleSearch.setTextColor(if (btnToggleSearch.isFocused) focusedColor else normalColor)
        btnCategory.setTextColor(if (btnCategory.isFocused) focusedColor else normalColor)

        val loginOpen = loginPanel.visibility == View.VISIBLE
        btnNavLive.setTextColor(
            when {
                btnNavLive.isFocused -> focusedColor
                !loginOpen && currentSection == Section.LIVE -> activeSectionColor
                else -> normalColor
            }
        )
        btnNavMoviesSeries.setTextColor(
            when {
                btnNavMoviesSeries.isFocused -> focusedColor
                !loginOpen && currentSection != Section.LIVE -> activeSectionColor
                else -> normalColor
            }
        )
        btnNavLogin.setTextColor(
            when {
                btnNavLogin.isFocused -> focusedColor
                loginOpen -> activeSectionColor
                else -> normalColor
            }
        )
    }

    private fun restoreFromCacheIfAvailable() {
        lifecycleScope.launch {
            val cached = PlaylistCacheManager.loadXtreamBundle(this@MainActivity) ?: return@launch
            if (cached.movieChannels.isEmpty() && cached.liveChannels.isEmpty() && cached.allSeries.isEmpty()) {
                return@launch
            }

            currentServer = cached.server
            currentUser = cached.username
            currentPass = cached.password
            liveChannels = cached.liveChannels
            movieChannels = cached.movieChannels
            allSeries = cached.allSeries
            vodCategories = cached.vodCategories
            seriesCategories = cached.seriesCategories

            etServer.setText(cached.server)
            etUsername.setText(cached.username)
            etPassword.setText(cached.password)

            loginPanel.visibility = View.GONE
            topFilterBar.visibility = View.VISIBLE
            btnBackToSeries.visibility = View.GONE
            detailCard.visibility = View.GONE
            currentSection = Section.MOVIES
            seriesViewMode = SeriesViewMode.SERIES_LIST
            refreshBarColors()
            applyCurrentFilters("")
            focusListSoon()

            loadXtreamAll(cached.server, cached.username, cached.password, showProgressToast = false)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_INFO -> {
                    if (topFilterBar.visibility == View.VISIBLE && currentSection != Section.LIVE) {
                        openCategoryDialog()
                        return true
                    }
                }
                KeyEvent.KEYCODE_SEARCH -> {
                    if (topFilterBar.visibility == View.VISIBLE || currentSection == Section.LIVE) {
                        etSearch.visibility = View.VISIBLE
                        focusSearchAndShowKeyboard()
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val focused = currentFocus
                    if (focused != null && rvChannels.hasFocus() && focused.focusSearch(View.FOCUS_DOWN) == null) {
                        val targetBottom = when {
                            loginPanel.visibility == View.VISIBLE -> btnNavLogin
                            currentSection == Section.LIVE -> btnNavLive
                            else -> btnNavMoviesSeries
                        }
                        targetBottom.requestFocus()
                        refreshBarColors()
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    val focused = currentFocus
                    if (focused != null && (focused == btnNavLive || focused == btnNavMoviesSeries || focused == btnNavLogin)) {
                        if (loginPanel.visibility == View.VISIBLE) {
                            btnLoad.requestFocus()
                            refreshBarColors()
                            return true
                        } else if (rvChannels.childCount > 0) {
                            focusListSoon()
                            return true
                        } else if (topFilterBar.visibility == View.VISIBLE) {
                            btnTabMovies.requestFocus()
                            refreshBarColors()
                            return true
                        }
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun focusListSoon() {
        rvChannels.post {
            val firstChild = rvChannels.getChildAt(0)
            if (firstChild != null) {
                firstChild.requestFocus()
            } else {
                rvChannels.requestFocus()
            }
        }
    }

    private fun focusSearchAndShowKeyboard() {
        etSearch.isFocusable = true
        etSearch.isFocusableInTouchMode = true
        etSearch.requestFocus()
        showKeyboardForSearch()
    }

    private fun showKeyboardForSearch() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(etSearch, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun returnToSeriesList() {
        seriesViewMode = SeriesViewMode.SERIES_LIST
        btnBackToSeries.visibility = View.GONE
        detailCard.visibility = View.GONE
        selectedMovie = null
        selectedSeriesItem = null
        etSearch.setText("")
        applyCurrentFilters("")
    }

    private fun openCategoryDialog() {
        if (currentSection == Section.LIVE) {
            Toast.makeText(this, "Canlı TV'de arama çubuğunu kullanabilirsiniz", Toast.LENGTH_SHORT).show()
            return
        }

        val cats = if (currentSection == Section.MOVIES) vodCategories else seriesCategories
        if (cats.isEmpty() && currentServer.isNotEmpty()) {
            lifecycleScope.launch {
                if (currentSection == Section.MOVIES) {
                    vodCategories = XtreamApi.fetchVodCategories(currentServer, currentUser, currentPass)
                } else {
                    seriesCategories = XtreamApi.fetchSeriesCategories(currentServer, currentUser, currentPass)
                }
                persistXtreamCache()
                showCategoryPicker(
                    if (currentSection == Section.MOVIES) vodCategories else seriesCategories
                )
            }
        } else {
            showCategoryPicker(cats)
        }
    }

    private fun showCategoryPicker(categories: List<MediaCategory>) {
        if (categories.isEmpty()) {
            Toast.makeText(this, "Kategori bulunamadı", Toast.LENGTH_SHORT).show()
            return
        }
        val names = arrayOf("Tüm Kategoriler (Gruplu)") + categories.map { it.categoryName }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Kategori Seç")
            .setItems(names) { _, which ->
                if (which == 0) {
                    collapsedCategoryIds.clear()
                    if (currentSection == Section.MOVIES) {
                        selectedMovieCategoryId = null
                        selectedMovieCategoryName = "Tüm Kategoriler"
                    } else {
                        selectedSeriesCategoryId = null
                        selectedSeriesCategoryName = "Tüm Kategoriler"
                    }
                } else {
                    val chosen = categories[which - 1]
                    collapsedCategoryIds.remove(chosen.categoryId)
                    if (currentSection == Section.MOVIES) {
                        selectedMovieCategoryId = chosen.categoryId
                        selectedMovieCategoryName = chosen.categoryName
                    } else {
                        selectedSeriesCategoryId = chosen.categoryId
                        selectedSeriesCategoryName = chosen.categoryName
                    }
                }
                applyCurrentFilters(etSearch.text.toString().trim().lowercase())
                focusListSoon()
            }
            .show()
    }

    private fun buildGroupedRows(
        items: List<Channel>,
        categories: List<MediaCategory>,
        selectedCategoryId: String?,
        query: String
    ): List<MediaGridRow> {
        val textFiltered = if (query.isEmpty()) {
            items
        } else {
            items.filter { it.name.lowercase().contains(query) }
        }

        val targetItems = selectedCategoryId?.let { catId ->
            textFiltered.filter { it.categoryId == catId }
        } ?: textFiltered

        val byCategory = targetItems.groupBy { it.categoryId.ifBlank { "other" } }
        val orderedIds = buildList {
            if (selectedCategoryId != null) {
                add(selectedCategoryId)
            } else {
                categories.forEach { cat ->
                    if (byCategory.containsKey(cat.categoryId)) add(cat.categoryId)
                }
                byCategory.keys.forEach { key ->
                    if (!contains(key)) add(key)
                }
            }
        }

        val catNameMap = categories.associate { it.categoryId to it.categoryName }
        val rows = ArrayList<MediaGridRow>()

        for (catId in orderedIds) {
            val groupItems = byCategory[catId].orEmpty()
            if (groupItems.isEmpty()) continue
            val catTitle = catNameMap[catId] ?: if (catId == "other") "Diğer" else "Kategori $catId"
            val isCollapsed = query.isEmpty() && selectedCategoryId == null && collapsedCategoryIds.contains(catId)
            rows.add(MediaGridRow.CategoryHeader(catId, catTitle, groupItems.size, isCollapsed))
            if (!isCollapsed) {
                groupItems.forEach { ch -> rows.add(MediaGridRow.PosterItem(ch)) }
            }
        }
        return rows
    }

    private fun applyCurrentFilters(query: String) {
        when (currentSection) {
            Section.LIVE -> {
                val filtered = if (query.isEmpty()) liveChannels else liveChannels.filter {
                    it.name.lowercase().contains(query)
                }
                showLiveChannelList(filtered)
            }
            Section.MOVIES -> {
                val rows = buildGroupedRows(movieChannels, vodCategories, selectedMovieCategoryId, query)
                displayedPlayables = rows.filterIsInstance<MediaGridRow.PosterItem>().map { it.channel }
                tvActiveCategory.visibility = View.VISIBLE
                tvActiveCategory.text = "Filmler  •  $selectedMovieCategoryName (${displayedPlayables.size})"
                showGroupedPosterGrid(rows) { movie -> showMovieDetail(movie) }
            }
            Section.SERIES -> {
                if (seriesViewMode == SeriesViewMode.EPISODES_LIST) {
                    val filtered = if (query.isEmpty()) currentEpisodes else currentEpisodes.filter {
                        it.name.lowercase().contains(query)
                    }
                    displayedPlayables = filtered
                    tvActiveCategory.visibility = View.VISIBLE
                    tvActiveCategory.text = "${selectedSeriesItem?.name ?: "Dizi"}  •  Bölümler (${filtered.size})"
                    val epRows = filtered.map { MediaGridRow.PosterItem(it) }
                    showGroupedPosterGrid(epRows) { ep -> openPlayerWithList(filtered, ep) }
                } else {
                    val mappedAll = allSeries.mapIndexed { idx, s ->
                        Channel(
                            num = idx + 1,
                            name = s.name,
                            streamUrl = "",
                            iconUrl = s.coverUrl,
                            plot = s.plot,
                            metaInfo = s.metaInfo,
                            categoryId = s.categoryId
                        )
                    }
                    val rows = buildGroupedRows(mappedAll, seriesCategories, selectedSeriesCategoryId, query)
                    displayedPlayables = rows.filterIsInstance<MediaGridRow.PosterItem>().map { it.channel }
                    tvActiveCategory.visibility = View.VISIBLE
                    tvActiveCategory.text = "Diziler  •  $selectedSeriesCategoryName (${displayedPlayables.size})"
                    showGroupedPosterGrid(rows) { rowChannel ->
                        val chosen = allSeries.firstOrNull {
                            it.name == rowChannel.name && it.coverUrl == rowChannel.iconUrl
                        } ?: return@showGroupedPosterGrid
                        showSeriesDetail(chosen)
                    }
                }
            }
        }
    }

    private fun showMovieDetail(movie: Channel) {
        selectedMovie = movie
        selectedSeriesItem = null
        detailCard.visibility = View.VISIBLE
        tvDetailTitle.text = movie.name

        if (movie.metaInfo.isNotBlank()) {
            tvDetailMeta.text = movie.metaInfo
            tvDetailMeta.visibility = View.VISIBLE
        } else {
            tvDetailMeta.visibility = View.GONE
        }

        tvDetailPlot.text = if (movie.plot.isNotBlank()) movie.plot else "Bu film için açıklama yükleniyor..."
        btnDetailAction.text = "FİLMİ İZLE"
        btnDetailAction.requestFocus()

        if (movie.iconUrl.isNotBlank()) {
            ivDetailCover.visibility = View.VISIBLE
            ImageLoaderHelper.loadInto(lifecycleScope, ivDetailCover, movie.iconUrl)
        } else {
            ivDetailCover.visibility = View.GONE
        }

        if (movie.plot.isBlank() && currentServer.isNotEmpty()) {
            val streamId = movie.streamUrl.substringAfterLast("/").substringBeforeLast(".")
            lifecycleScope.launch {
                val (fetchedPlot, fetchedMeta) = XtreamApi.fetchVodInfo(
                    currentServer, currentUser, currentPass, streamId
                )
                if (selectedMovie?.streamUrl == movie.streamUrl) {
                    tvDetailPlot.text = if (fetchedPlot.isNotBlank()) fetchedPlot else "Bu film için açıklama bulunmuyor."
                    if (fetchedPlot.isNotBlank()) {
                        selectedMovie = selectedMovie?.copy(plot = fetchedPlot)
                    }
                    if (fetchedMeta.isNotBlank()) {
                        tvDetailMeta.text = fetchedMeta
                        tvDetailMeta.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    private fun showSeriesDetail(series: SeriesItem) {
        selectedSeriesItem = series
        selectedMovie = null
        detailCard.visibility = View.VISIBLE
        tvDetailTitle.text = series.name

        if (series.metaInfo.isNotBlank()) {
            tvDetailMeta.text = series.metaInfo
            tvDetailMeta.visibility = View.VISIBLE
        } else {
            tvDetailMeta.visibility = View.GONE
        }

        tvDetailPlot.text = if (series.plot.isNotBlank()) series.plot else "Bu dizi için açıklama bulunmuyor."
        btnDetailAction.text = "BÖLÜMLERİ AÇ"
        btnDetailAction.requestFocus()

        if (series.coverUrl.isNotBlank()) {
            ivDetailCover.visibility = View.VISIBLE
            ImageLoaderHelper.loadInto(lifecycleScope, ivDetailCover, series.coverUrl)
        } else {
            ivDetailCover.visibility = View.GONE
        }
    }

    private fun openPlayerWithList(source: List<Channel>, selectedChannel: Channel) {
        try {
            val listToPlay = if (source.isNotEmpty()) source else listOf(selectedChannel)
            ChannelStore.channels = listToPlay
            val index = listToPlay.indexOf(selectedChannel).coerceAtLeast(0)
            if (currentSection == Section.LIVE) {
                ChannelStore.activeIndex = index
            }
            val intent = Intent(this, PlayerActivity::class.java).apply {
                putExtra("INDEX", index)
            }
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Oynatıcı açılamadı: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun selectSection(section: Section) {
        currentSection = section
        detailCard.visibility = View.GONE
        selectedMovie = null
        selectedSeriesItem = null
        refreshBarColors()
        etSearch.setText("")

        when (section) {
            Section.LIVE -> {
                topFilterBar.visibility = View.GONE
                tvActiveCategory.visibility = View.GONE
                btnBackToSeries.visibility = View.GONE
                etSearch.visibility = View.VISIBLE
                showLiveChannelList(liveChannels)
            }
            Section.MOVIES -> {
                topFilterBar.visibility = View.VISIBLE
                btnBackToSeries.visibility = View.GONE
                if (movieChannels.isNotEmpty()) {
                    applyCurrentFilters("")
                } else if (currentServer.isNotEmpty()) {
                    loadMoviesOnly()
                }
            }
            Section.SERIES -> {
                topFilterBar.visibility = View.VISIBLE
                if (seriesViewMode == SeriesViewMode.EPISODES_LIST && currentEpisodes.isNotEmpty()) {
                    btnBackToSeries.visibility = View.VISIBLE
                    applyCurrentFilters("")
                } else {
                    seriesViewMode = SeriesViewMode.SERIES_LIST
                    btnBackToSeries.visibility = View.GONE
                    if (allSeries.isNotEmpty()) {
                        applyCurrentFilters("")
                    } else if (currentServer.isNotEmpty()) {
                        loadSeriesOnly()
                    }
                }
            }
        }
    }

    private fun showLiveChannelList(list: List<Channel>) {
        displayedPlayables = list
        rvChannels.layoutManager = LinearLayoutManager(this)
        channelListAdapter = ChannelAdapter(list, ChannelStore.activeIndex) { selected ->
            openPlayerWithList(displayedPlayables, selected)
        }
        rvChannels.adapter = channelListAdapter
    }

    private fun showGroupedPosterGrid(rows: List<MediaGridRow>, onPosterClick: (Channel) -> Unit) {
        val gridAdapter = PosterGridAdapter(
            rows = rows,
            onHeaderClick = { catId ->
                if (collapsedCategoryIds.contains(catId)) {
                    collapsedCategoryIds.remove(catId)
                } else {
                    collapsedCategoryIds.add(catId)
                }
                applyCurrentFilters(etSearch.text.toString().trim().lowercase())
            },
            onPosterClick = onPosterClick
        )
        posterGridAdapter = gridAdapter

        val layoutManager = GridLayoutManager(this, POSTER_COLUMNS).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int {
                    return when (gridAdapter.getItemViewType(position)) {
                        1 -> POSTER_COLUMNS
                        else -> 1
                    }
                }
            }
        }
        rvChannels.layoutManager = layoutManager
        rvChannels.adapter = gridAdapter
    }

    private fun persistXtreamCache() {
        if (currentServer.isBlank() || currentUser.isBlank() || currentPass.isBlank()) return
        lifecycleScope.launch {
            PlaylistCacheManager.saveXtreamBundle(
                this@MainActivity,
                CachedPlaylistBundle(
                    server = currentServer,
                    username = currentUser,
                    password = currentPass,
                    liveChannels = liveChannels,
                    movieChannels = movieChannels,
                    allSeries = allSeries,
                    vodCategories = vodCategories,
                    seriesCategories = seriesCategories
                )
            )
        }
    }

    private fun loadXtreamAll(server: String, user: String, pass: String, showProgressToast: Boolean = true) {
        val isNewCredentials = currentServer != server || currentUser != user || currentPass != pass
        currentServer = server
        currentUser = user
        currentPass = pass

        if (isNewCredentials) {
            movieChannels = emptyList()
            allSeries = emptyList()
            currentEpisodes = emptyList()
            vodCategories = emptyList()
            seriesCategories = emptyList()
            collapsedCategoryIds.clear()
            selectedMovieCategoryId = null
            selectedMovieCategoryName = "Tüm Kategoriler"
            selectedSeriesCategoryId = null
            selectedSeriesCategoryName = "Tüm Kategoriler"
        }

        if (showProgressToast) {
            btnLoad.isEnabled = false
            btnLoad.text = "YÜKLENİYOR..."
        }
        lifecycleScope.launch {
            try {
                liveChannels = XtreamApi.fetchLiveStreams(server, user, pass)
                vodCategories = XtreamApi.fetchVodCategories(server, user, pass)
                movieChannels = XtreamApi.fetchVodStreams(server, user, pass)
                persistXtreamCache()

                if (showProgressToast || loginPanel.visibility == View.VISIBLE) {
                    loginPanel.visibility = View.GONE
                    topFilterBar.visibility = View.VISIBLE
                    btnBackToSeries.visibility = View.GONE
                    detailCard.visibility = View.GONE
                    currentSection = Section.MOVIES
                    seriesViewMode = SeriesViewMode.SERIES_LIST
                    refreshBarColors()
                    applyCurrentFilters("")
                    focusListSoon()
                }
            } catch (e: Exception) {
                if (showProgressToast) {
                    Toast.makeText(this@MainActivity, "Hata: ${e.message}", Toast.LENGTH_LONG).show()
                }
            } finally {
                btnLoad.isEnabled = true
                btnLoad.text = "LİSTEYİ YÜKLE"
            }
        }
    }

    private fun loadMoviesOnly() {
        lifecycleScope.launch {
            try {
                Toast.makeText(this@MainActivity, "Filmler yükleniyor...", Toast.LENGTH_SHORT).show()
                if (vodCategories.isEmpty()) {
                    vodCategories = XtreamApi.fetchVodCategories(currentServer, currentUser, currentPass)
                }
                movieChannels = XtreamApi.fetchVodStreams(currentServer, currentUser, currentPass)
                persistXtreamCache()
                if (currentSection == Section.MOVIES) {
                    applyCurrentFilters("")
                    focusListSoon()
                }
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Film listesi hatası: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun loadSeriesOnly() {
        lifecycleScope.launch {
            try {
                Toast.makeText(this@MainActivity, "Diziler yükleniyor...", Toast.LENGTH_SHORT).show()
                if (seriesCategories.isEmpty()) {
                    seriesCategories = XtreamApi.fetchSeriesCategories(currentServer, currentUser, currentPass)
                }
                allSeries = XtreamApi.fetchSeriesList(currentServer, currentUser, currentPass)
                persistXtreamCache()
                if (currentSection == Section.SERIES && seriesViewMode == SeriesViewMode.SERIES_LIST) {
                    applyCurrentFilters("")
                    focusListSoon()
                }
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Dizi listesi hatası: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun loadEpisodesForSeries(series: SeriesItem) {
        lifecycleScope.launch {
            try {
                Toast.makeText(this@MainActivity, "${series.name} bölümleri yükleniyor...", Toast.LENGTH_SHORT).show()
                val (updatedSeries, episodes) = XtreamApi.fetchSeriesDetailsAndEpisodes(
                    currentServer, currentUser, currentPass, series
                )
                selectedSeriesItem = updatedSeries
                val seriesIdx = allSeries.indexOfFirst { it.seriesId == series.seriesId }
                if (seriesIdx >= 0) {
                    val mutable = allSeries.toMutableList()
                    mutable[seriesIdx] = updatedSeries
                    allSeries = mutable
                }
                if (episodes.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Bu dizide bölüm bulunamadı", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                currentEpisodes = episodes
                seriesViewMode = SeriesViewMode.EPISODES_LIST
                btnBackToSeries.visibility = View.VISIBLE
                etSearch.setText("")
                applyCurrentFilters("")
                focusListSoon()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Bölümler alınamadı: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun loadM3uChannels(m3uUrl: String) {
        btnLoad.isEnabled = false
        btnLoad.text = "M3U YÜKLENİYOR..."
        lifecycleScope.launch {
            try {
                liveChannels = XtreamApi.fetchM3uPlaylist(m3uUrl)
                loginPanel.visibility = View.GONE
                selectSection(Section.LIVE)
                focusListSoon()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "M3U Hatası: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                btnLoad.isEnabled = true
                btnLoad.text = "LİSTEYİ YÜKLE"
            }
        }
    }

    private fun applyRemotePayload(payload: RemotePlaylistPayload) {
        val prefs = getSharedPreferences("iptv_prefs", Context.MODE_PRIVATE)
        qrBox.visibility = View.GONE

        if (payload.type == "m3u" && payload.m3uUrl.isNotBlank()) {
            etM3uUrl.setText(payload.m3uUrl)
            prefs.edit().putString("m3u_url", payload.m3uUrl).apply()
            Toast.makeText(this, "Telefondan M3U/M3U8 alındı, yükleniyor...", Toast.LENGTH_SHORT).show()
            loadM3uChannels(payload.m3uUrl)
        } else if (payload.server.isNotBlank() && payload.username.isNotBlank() && payload.password.isNotBlank()) {
            etServer.setText(payload.server)
            etUsername.setText(payload.username)
            etPassword.setText(payload.password)
            prefs.edit()
                .putString("server", payload.server)
                .putString("user", payload.username)
                .putString("pass", payload.password)
                .apply()
            Toast.makeText(this, "Telefondan Xtream alındı, yükleniyor...", Toast.LENGTH_SHORT).show()
            loadXtreamAll(payload.server, payload.username, payload.password, showProgressToast = true)
        } else {
            Toast.makeText(this, "Gönderilen liste bilgileri eksik", Toast.LENGTH_SHORT).show()
        }
    }

    private fun generateQrBitmap(content: String, size: Int): Bitmap? {
        return try {
            val matrix = MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
            for (x in 0 until size) {
                for (y in 0 until size) {
                    bmp.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
                }
            }
            bmp
        } catch (_: Exception) {
            null
        }
    }

    override fun onResume() {
        super.onResume()
        if (currentSection == Section.LIVE) {
            channelListAdapter?.updateList(displayedPlayables, ChannelStore.activeIndex)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::remoteServer.isInitialized) {
            remoteServer.stop()
        }
    }
}
