package com.serhat.iptv

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private enum class Section { LIVE, MOVIES, SERIES }
    private enum class SeriesViewMode { SERIES_LIST, EPISODES_LIST }

    private var currentSection = Section.LIVE
    private var seriesViewMode = SeriesViewMode.SERIES_LIST

    private var currentServer = ""
    private var currentUser = ""
    private var currentPass = ""

    private var liveChannels: List<Channel> = emptyList()
    private var movieChannels: List<Channel> = emptyList()
    private var allSeries: List<SeriesItem> = emptyList()
    private var currentEpisodes: List<Channel> = emptyList()

    private var displayedPlayables: List<Channel> = emptyList()
    private var displayedSeries: List<SeriesItem> = emptyList()
    private var isShowingSeriesItems = false

    private lateinit var adapter: ChannelAdapter

    private lateinit var etServer: EditText
    private lateinit var etUsername: EditText
    private lateinit var etPassword: EditText
    private lateinit var etM3uUrl: EditText
    private lateinit var btnLoad: Button
    private lateinit var tabBar: LinearLayout
    private lateinit var btnTabLive: Button
    private lateinit var btnTabMovies: Button
    private lateinit var btnTabSeries: Button
    private lateinit var btnBackToSeries: Button
    private lateinit var etSearch: EditText
    private lateinit var rvChannels: RecyclerView
    private lateinit var loginPanel: LinearLayout
    private lateinit var qrBox: LinearLayout
    private lateinit var ivQrCode: ImageView
    private lateinit var tvQrAddress: TextView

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
            tabBar = findViewById(R.id.tabBar)
            btnTabLive = findViewById(R.id.btnTabLive)
            btnTabMovies = findViewById(R.id.btnTabMovies)
            btnTabSeries = findViewById(R.id.btnTabSeries)
            btnBackToSeries = findViewById(R.id.btnBackToSeries)
            etSearch = findViewById(R.id.etSearch)
            rvChannels = findViewById(R.id.rvChannels)
            loginPanel = findViewById(R.id.loginPanel)
            qrBox = findViewById(R.id.qrBox)
            ivQrCode = findViewById(R.id.ivQrCode)
            tvQrAddress = findViewById(R.id.tvQrAddress)
            val btnShowQr = findViewById<Button>(R.id.btnShowQr)

            etServer.setText(prefs.getString("server", ""))
            etUsername.setText(prefs.getString("user", ""))
            etPassword.setText(prefs.getString("pass", ""))
            etM3uUrl.setText(prefs.getString("m3u_url", ""))

            remoteServer = LocalRemoteServer(lifecycleScope) { payload ->
                applyRemotePayload(payload)
            }
            remoteServer.start()

            adapter = ChannelAdapter(emptyList(), ChannelStore.activeIndex) { selectedChannel ->
                try {
                    val sourceList = if (displayedPlayables.isNotEmpty()) displayedPlayables else listOf(selectedChannel)
                    ChannelStore.channels = sourceList
                    val index = sourceList.indexOf(selectedChannel).coerceAtLeast(0)
                    ChannelStore.activeIndex = index
                    val intent = Intent(this, PlayerActivity::class.java).apply {
                        putExtra("INDEX", index)
                    }
                    startActivity(intent)
                } catch (e: Exception) {
                    Toast.makeText(this, "Oynatıcı açılamadı: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }

            rvChannels.layoutManager = LinearLayoutManager(this)
            rvChannels.adapter = adapter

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
                    loadXtreamAll(s, u, p)
                } else if (m3u.isNotEmpty()) {
                    prefs.edit().putString("m3u_url", m3u).apply()
                    loadM3uChannels(m3u)
                } else {
                    Toast.makeText(this, "Xtream bilgileri veya M3U8 URL girin ya da QR ile yükleyin", Toast.LENGTH_SHORT).show()
                }
            }

            btnTabLive.setOnClickListener { selectSection(Section.LIVE) }
            btnTabMovies.setOnClickListener { selectSection(Section.MOVIES) }
            btnTabSeries.setOnClickListener { selectSection(Section.SERIES) }

            btnBackToSeries.setOnClickListener {
                seriesViewMode = SeriesViewMode.SERIES_LIST
                btnBackToSeries.visibility = View.GONE
                etSearch.setText("")
                showSeriesList(allSeries)
            }

            etSearch.addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val query = s?.toString()?.lowercase().orEmpty()
                    if (currentSection == Section.SERIES && seriesViewMode == SeriesViewMode.SERIES_LIST) {
                        val filteredSeries = if (query.isEmpty()) {
                            allSeries
                        } else {
                            allSeries.filter { it.name.lowercase().contains(query) }
                        }
                        showSeriesList(filteredSeries)
                    } else {
                        val baseList = when (currentSection) {
                            Section.LIVE -> liveChannels
                            Section.MOVIES -> movieChannels
                            Section.SERIES -> currentEpisodes
                        }
                        val filtered = if (query.isEmpty()) {
                            baseList
                        } else {
                            baseList.filter { it.name.lowercase().contains(query) }
                        }
                        showPlayableList(filtered, highlightActive = currentSection == Section.LIVE)
                    }
                }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            })
        } catch (e: Exception) {
            Toast.makeText(this, "Başlatma hatası: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun updateTabStyles() {
        val activeBg = Color.parseColor("#FFD600")
        val activeFg = Color.parseColor("#000000")
        val inactiveBg = Color.parseColor("#252525")
        val inactiveFg = Color.parseColor("#FFFFFF")

        btnTabLive.setBackgroundColor(if (currentSection == Section.LIVE) activeBg else inactiveBg)
        btnTabLive.setTextColor(if (currentSection == Section.LIVE) activeFg else inactiveFg)

        btnTabMovies.setBackgroundColor(if (currentSection == Section.MOVIES) activeBg else inactiveBg)
        btnTabMovies.setTextColor(if (currentSection == Section.MOVIES) activeFg else inactiveFg)

        btnTabSeries.setBackgroundColor(if (currentSection == Section.SERIES) activeBg else inactiveBg)
        btnTabSeries.setTextColor(if (currentSection == Section.SERIES) activeFg else inactiveFg)
    }

    private fun selectSection(section: Section) {
        currentSection = section
        updateTabStyles()
        etSearch.setText("")

        when (section) {
            Section.LIVE -> {
                btnBackToSeries.visibility = View.GONE
                showPlayableList(liveChannels, highlightActive = true)
            }
            Section.MOVIES -> {
                btnBackToSeries.visibility = View.GONE
                if (movieChannels.isEmpty() && currentServer.isNotEmpty()) {
                    loadMoviesOnly()
                } else {
                    showPlayableList(movieChannels, highlightActive = false)
                }
            }
            Section.SERIES -> {
                if (seriesViewMode == SeriesViewMode.EPISODES_LIST && currentEpisodes.isNotEmpty()) {
                    btnBackToSeries.visibility = View.VISIBLE
                    showPlayableList(currentEpisodes, highlightActive = false)
                } else {
                    seriesViewMode = SeriesViewMode.SERIES_LIST
                    btnBackToSeries.visibility = View.GONE
                    if (allSeries.isEmpty() && currentServer.isNotEmpty()) {
                        loadSeriesOnly()
                    } else {
                        showSeriesList(allSeries)
                    }
                }
            }
        }
    }

    private fun showPlayableList(list: List<Channel>, highlightActive: Boolean) {
        isShowingSeriesItems = false
        displayedPlayables = list
        val activeIdx = if (highlightActive) ChannelStore.activeIndex else -1
        adapter = ChannelAdapter(list, activeIdx) { selectedChannel ->
            try {
                val sourceList = if (displayedPlayables.isNotEmpty()) displayedPlayables else listOf(selectedChannel)
                ChannelStore.channels = sourceList
                val index = sourceList.indexOf(selectedChannel).coerceAtLeast(0)
                if (highlightActive) {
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
        rvChannels.adapter = adapter
    }

    private fun showSeriesList(seriesList: List<SeriesItem>) {
        isShowingSeriesItems = true
        displayedSeries = seriesList
        val mappedAsRows = seriesList.mapIndexed { idx, s ->
            Channel(idx + 1, "📺 ${s.name}", "")
        }
        adapter = ChannelAdapter(mappedAsRows, -1) { clickedRow ->
            val idx = clickedRow.num - 1
            val chosenSeries = displayedSeries.getOrNull(idx) ?: return@ChannelAdapter
            loadEpisodesForSeries(chosenSeries)
        }
        rvChannels.adapter = adapter
    }

    private fun loadXtreamAll(server: String, user: String, pass: String) {
        currentServer = server
        currentUser = user
        currentPass = pass
        btnLoad.isEnabled = false
        btnLoad.text = "YÜKLENİYOR..."
        lifecycleScope.launch {
            try {
                liveChannels = XtreamApi.fetchLiveStreams(server, user, pass)
                currentSection = Section.LIVE
                seriesViewMode = SeriesViewMode.SERIES_LIST
                updateTabStyles()
                tabBar.visibility = View.VISIBLE
                btnBackToSeries.visibility = View.GONE
                loginPanel.visibility = View.GONE
                etSearch.visibility = View.VISIBLE
                showPlayableList(liveChannels, highlightActive = true)
                rvChannels.requestFocus()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Hata: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                btnLoad.isEnabled = true
                btnLoad.text = "KANALLARI YÜKLE"
            }
        }
    }

    private fun loadMoviesOnly() {
        lifecycleScope.launch {
            try {
                Toast.makeText(this@MainActivity, "Filmler yükleniyor...", Toast.LENGTH_SHORT).show()
                movieChannels = XtreamApi.fetchVodStreams(currentServer, currentUser, currentPass)
                if (currentSection == Section.MOVIES) {
                    showPlayableList(movieChannels, highlightActive = false)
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
                allSeries = XtreamApi.fetchSeriesList(currentServer, currentUser, currentPass)
                if (currentSection == Section.SERIES && seriesViewMode == SeriesViewMode.SERIES_LIST) {
                    showSeriesList(allSeries)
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
                val episodes = XtreamApi.fetchSeriesEpisodes(currentServer, currentUser, currentPass, series.seriesId)
                if (episodes.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Bu dizide bölüm bulunamadı", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                currentEpisodes = episodes
                seriesViewMode = SeriesViewMode.EPISODES_LIST
                btnBackToSeries.visibility = View.VISIBLE
                etSearch.setText("")
                showPlayableList(currentEpisodes, highlightActive = false)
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
                currentSection = Section.LIVE
                seriesViewMode = SeriesViewMode.SERIES_LIST
                updateTabStyles()
                tabBar.visibility = View.VISIBLE
                btnBackToSeries.visibility = View.GONE
                loginPanel.visibility = View.GONE
                etSearch.visibility = View.VISIBLE
                showPlayableList(liveChannels, highlightActive = true)
                rvChannels.requestFocus()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "M3U Hatası: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                btnLoad.isEnabled = true
                btnLoad.text = "KANALLARI YÜKLE"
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
            loadXtreamAll(payload.server, payload.username, payload.password)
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
        if (::adapter.isInitialized && currentSection == Section.LIVE && !isShowingSeriesItems && displayedPlayables.isNotEmpty()) {
            adapter.updateList(displayedPlayables, ChannelStore.activeIndex)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::remoteServer.isInitialized) {
            remoteServer.stop()
        }
    }
}
