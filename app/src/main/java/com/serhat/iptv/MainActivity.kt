package com.serhat.iptv

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private var allChannels: List<Channel> = emptyList()
    private lateinit var adapter: ChannelAdapter

    private lateinit var etServer: EditText
    private lateinit var etUsername: EditText
    private lateinit var etPassword: EditText
    private lateinit var etM3uUrl: EditText
    private lateinit var btnLoad: Button
    private lateinit var etSearch: EditText
    private lateinit var rvChannels: RecyclerView
    private lateinit var loginPanel: LinearLayout

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchQrScanner()
        } else {
            Toast.makeText(this, "QR kod okutmak için kamera izni gerekli", Toast.LENGTH_SHORT).show()
        }
    }

    private val qrScannerLauncher = registerForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (contents.isNullOrBlank()) return@registerForActivityResult

        val parsed = XtreamApi.parseQrContent(contents)
        val prefs = getSharedPreferences("iptv_prefs", Context.MODE_PRIVATE)

        if (!parsed.server.isNullOrBlank() && !parsed.username.isNullOrBlank() && !parsed.password.isNullOrBlank()) {
            etServer.setText(parsed.server)
            etUsername.setText(parsed.username)
            etPassword.setText(parsed.password)
            prefs.edit()
                .putString("server", parsed.server)
                .putString("user", parsed.username)
                .putString("pass", parsed.password)
                .apply()
            loadXtreamChannels(parsed.server, parsed.username, parsed.password)
        } else if (!parsed.m3uUrl.isNullOrBlank()) {
            etM3uUrl.setText(parsed.m3uUrl)
            prefs.edit().putString("m3u_url", parsed.m3uUrl).apply()
            loadM3uChannels(parsed.m3uUrl)
        } else {
            Toast.makeText(this, "QR içerik tanınamadı: $contents", Toast.LENGTH_LONG).show()
        }
    }

    private fun launchQrScanner() {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("Xtream veya M3U8 QR kodunu okutun")
            setBeepEnabled(true)
            setOrientationLocked(false)
        }
        qrScannerLauncher.launch(options)
    }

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
            etSearch = findViewById(R.id.etSearch)
            rvChannels = findViewById(R.id.rvChannels)
            loginPanel = findViewById(R.id.loginPanel)
            val btnScanQr = findViewById<Button>(R.id.btnScanQr)

            etServer.setText(prefs.getString("server", ""))
            etUsername.setText(prefs.getString("user", ""))
            etPassword.setText(prefs.getString("pass", ""))
            etM3uUrl.setText(prefs.getString("m3u_url", ""))

            adapter = ChannelAdapter(emptyList(), ChannelStore.activeIndex) { selectedChannel ->
                try {
                    val sourceList = if (allChannels.isNotEmpty()) allChannels else listOf(selectedChannel)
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

            btnScanQr.setOnClickListener {
                val hasPerm = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED

                if (hasPerm) {
                    launchQrScanner()
                } else {
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
            }

            btnLoad.setOnClickListener {
                val s = etServer.text.toString().trim()
                val u = etUsername.text.toString().trim()
                val p = etPassword.text.toString().trim()
                val m3u = etM3uUrl.text.toString().trim()

                if (s.isNotEmpty() && u.isNotEmpty() && p.isNotEmpty()) {
                    prefs.edit().putString("server", s).putString("user", u).putString("pass", p).apply()
                    loadXtreamChannels(s, u, p)
                } else if (m3u.isNotEmpty()) {
                    prefs.edit().putString("m3u_url", m3u).apply()
                    loadM3uChannels(m3u)
                } else {
                    Toast.makeText(this, "Xtream bilgileri veya M3U8 URL girin ya da QR okutun", Toast.LENGTH_SHORT).show()
                }
            }

            etSearch.addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val query = s?.toString()?.lowercase().orEmpty()
                    val filtered = allChannels.filter { it.name.lowercase().contains(query) }
                    adapter.updateList(filtered, ChannelStore.activeIndex)
                }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            })
        } catch (e: Exception) {
            Toast.makeText(this, "Başlatma hatası: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun loadXtreamChannels(server: String, user: String, pass: String) {
        btnLoad.isEnabled = false
        btnLoad.text = "YÜKLENİYOR..."
        lifecycleScope.launch {
            try {
                allChannels = XtreamApi.fetchLiveStreams(server, user, pass)
                ChannelStore.channels = allChannels
                adapter.updateList(allChannels, ChannelStore.activeIndex)
                loginPanel.visibility = View.GONE
                etSearch.visibility = View.VISIBLE
                rvChannels.requestFocus()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Hata: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                btnLoad.isEnabled = true
                btnLoad.text = "KANALLARI YÜKLE"
            }
        }
    }

    private fun loadM3uChannels(m3uUrl: String) {
        btnLoad.isEnabled = false
        btnLoad.text = "M3U YÜKLENİYOR..."
        lifecycleScope.launch {
            try {
                allChannels = XtreamApi.fetchM3uPlaylist(m3uUrl)
                ChannelStore.channels = allChannels
                adapter.updateList(allChannels, ChannelStore.activeIndex)
                loginPanel.visibility = View.GONE
                etSearch.visibility = View.VISIBLE
                rvChannels.requestFocus()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "M3U Hatası: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                btnLoad.isEnabled = true
                btnLoad.text = "KANALLARI YÜKLE"
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized && allChannels.isNotEmpty()) {
            adapter.updateList(allChannels, ChannelStore.activeIndex)
        }
    }
}
