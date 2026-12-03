package com.joe.iptv

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var loginContainer: LinearLayout
    private lateinit var browserContainer: LinearLayout
    private lateinit var etServerUrl: EditText
    private lateinit var etUsername: EditText
    private lateinit var etPassword: EditText
    private lateinit var btnConnect: Button
    private lateinit var progressLoading: ProgressBar
    private lateinit var tvStatus: TextView

    private lateinit var btnLive: Button
    private lateinit var btnVod: Button
    private lateinit var btnSeries: Button
    private lateinit var btnLogout: Button
    private lateinit var etSearch: EditText
    private lateinit var rvStreams: RecyclerView
    private lateinit var adapter: StreamAdapter

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private var currentServer = ""
    private var currentUser = ""
    private var currentPass = ""

    private var liveList: List<StreamItem> = emptyList()
    private var vodList: List<StreamItem> = emptyList()
    private var seriesList: List<StreamItem> = emptyList()
    private var activeTabList: List<StreamItem> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupRecycler()
        loadSavedCredentials()

        btnConnect.setOnClickListener {
            val rawUrl = etServerUrl.text.toString().trim()
            val user = etUsername.text.toString().trim()
            val pass = etPassword.text.toString().trim()

            if (rawUrl.isEmpty() || user.isEmpty() || pass.isEmpty()) {
                tvStatus.text = "Sunucu adresi, kullanıcı adı ve şifre zorunludur."
                return@setOnClickListener
            }

            val normalizedUrl = normalizeServerUrl(rawUrl)
            currentServer = normalizedUrl
            currentUser = user
            currentPass = pass
            saveCredentials(normalizedUrl, user, pass)
            fetchAllXtreamData(normalizedUrl, user, pass)
        }

        btnLive.setOnClickListener { switchTab("live") }
        btnVod.setOnClickListener { switchTab("vod") }
        btnSeries.setOnClickListener { switchTab("series") }

        btnLogout.setOnClickListener {
            browserContainer.visibility = View.GONE
            loginContainer.visibility = View.VISIBLE
            tvStatus.text = ""
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applySearchFilter(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun bindViews() {
        loginContainer = findViewById(R.id.loginContainer)
        browserContainer = findViewById(R.id.browserContainer)
        etServerUrl = findViewById(R.id.etServerUrl)
        etUsername = findViewById(R.id.etUsername)
        etPassword = findViewById(R.id.etPassword)
        btnConnect = findViewById(R.id.btnConnect)
        progressLoading = findViewById(R.id.progressLoading)
        tvStatus = findViewById(R.id.tvStatus)

        btnLive = findViewById(R.id.btnLive)
        btnVod = findViewById(R.id.btnVod)
        btnSeries = findViewById(R.id.btnSeries)
        btnLogout = findViewById(R.id.btnLogout)
        etSearch = findViewById(R.id.etSearch)
        rvStreams = findViewById(R.id.rvStreams)
    }

    private fun setupRecycler() {
        val spanCount = if (resources.configuration.screenWidthDp >= 600) 4 else 2
        rvStreams.layoutManager = GridLayoutManager(this, spanCount)
        rvStreams.setHasFixedSize(true)
        rvStreams.setItemViewCacheSize(24)

        adapter = StreamAdapter(emptyList()) { item ->
            val intent = Intent(this, PlayerActivity::class.java).apply {
                putExtra("STREAM_TITLE", item.name)
                putExtra("STREAM_URL", item.streamUrl)
            }
            startActivity(intent)
        }
        rvStreams.adapter = adapter
    }

    private fun normalizeServerUrl(url: String): String {
        val withScheme = if (url.startsWith("http://") || url.startsWith("https://")) {
            url
        } else {
            "http://$url"
        }
        return withScheme.trimEnd('/')
    }

    private fun saveCredentials(url: String, user: String, pass: String) {
        getSharedPreferences("joe_prefs", Context.MODE_PRIVATE).edit()
            .putString("server_url", url)
            .putString("username", user)
            .putString("password", pass)
            .apply()
    }

    private fun loadSavedCredentials() {
        val prefs = getSharedPreferences("joe_prefs", Context.MODE_PRIVATE)
        etServerUrl.setText(prefs.getString("server_url", "") ?: "")
        etUsername.setText(prefs.getString("username", "") ?: "")
        etPassword.setText(prefs.getString("password", "") ?: "")
    }

    private fun fetchAllXtreamData(server: String, user: String, pass: String) {
        progressLoading.visibility = View.VISIBLE
        btnConnect.isEnabled = false
        tvStatus.text = "Sunucuya bağlanılıyor..."

        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val liveJson = getJson("$server/player_api.php?username=$user&password=$pass&action=get_live_streams")
                    val vodJson = getJson("$server/player_api.php?username=$user&password=$pass&action=get_vod_streams")
                    val seriesJson = getJson("$server/player_api.php?username=$user&password=$pass&action=get_series")

                    val parsedLive = parseStreams(liveJson, "live", server, user, pass)
                    val parsedVod = parseStreams(vodJson, "vod", server, user, pass)
                    val parsedSeries = parseStreams(seriesJson, "series", server, user, pass)

                    Triple(parsedLive, parsedVod, parsedSeries)
                }

                liveList = result.first
                vodList = result.second
                seriesList = result.third

                progressLoading.visibility = View.GONE
                btnConnect.isEnabled = true
                tvStatus.text = ""

                loginContainer.visibility = View.GONE
                browserContainer.visibility = View.VISIBLE
                switchTab("live")
            } catch (e: Exception) {
                progressLoading.visibility = View.GONE
                btnConnect.isEnabled = true
                tvStatus.text = "Bağlantı hatası: ${e.localizedMessage ?: "Sunucuya ulaşılamadı"}"
            }
        }
    }

    private fun getJson(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) JOE-IPTV")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw Exception("HTTP ${response.code}")
            }
            return response.body?.string().orEmpty()
        }
    }

    private fun parseStreams(
        rawJson: String,
        type: String,
        server: String,
        user: String,
        pass: String
    ): List<StreamItem> {
        if (!rawJson.trim().startsWith("[")) return emptyList()
        val array = JSONArray(rawJson)
        val list = ArrayList<StreamItem>(array.length())

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name").ifBlank { obj.optString("title") }.trim()
            if (name.isEmpty()) continue

            val id = when (type) {
                "live" -> obj.optString("stream_id")
                "vod" -> obj.optString("stream_id")
                else -> obj.optString("series_id")
            }
            if (id.isEmpty()) continue

            val category = obj.optString("category_name").ifBlank { type.uppercase() }
            val ext = obj.optString("container_extension").ifBlank { "mp4" }

            val streamUrl = when (type) {
                "live" -> "$server/live/$user/$pass/$id.m3u8"
                "vod" -> "$server/movie/$user/$pass/$id.$ext"
                else -> "$server/series/$user/$pass/$id.$ext"
            }

            list.add(StreamItem(id = id, name = name, categoryName = category, streamUrl = streamUrl))
        }
        return list
    }

    private fun switchTab(tab: String) {
        etSearch.setText("")
        btnLive.setBackgroundColor(0xFF1E2538.toInt())
        btnVod.setBackgroundColor(0xFF1E2538.toInt())
        btnSeries.setBackgroundColor(0xFF1E2538.toInt())

        activeTabList = when (tab) {
            "vod" -> {
                btnVod.setBackgroundColor(0xFF6366F1.toInt())
                vodList
            }
            "series" -> {
                btnSeries.setBackgroundColor(0xFF6366F1.toInt())
                seriesList
            }
            else -> {
                btnLive.setBackgroundColor(0xFF6366F1.toInt())
                liveList
            }
        }
        adapter.updateList(activeTabList)
    }

    private fun applySearchFilter(query: String) {
        val trimmed = query.trim().lowercase()
        if (trimmed.isEmpty()) {
            adapter.updateList(activeTabList)
            return
        }
        val filtered = activeTabList.filter {
            it.name.lowercase().contains(trimmed) || it.categoryName.lowercase().contains(trimmed)
        }
        adapter.updateList(filtered)
    }
}
