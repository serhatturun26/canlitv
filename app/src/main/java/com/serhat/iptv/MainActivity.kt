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
                    loadXtreamChannels(s, u, p)
                } else if (m3u.isNotEmpty()) {
                    prefs.edit().putString("m3u_url", m3u).apply()
                    loadM3uChannels(m3u)
                } else {
                    Toast.makeText(this, "Xtream bilgileri veya M3U8 URL girin ya da QR ile yükleyin", Toast.LENGTH_SHORT).show()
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
            loadXtreamChannels(payload.server, payload.username, payload.password)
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

    override fun onDestroy() {
        super.onDestroy()
        if (::remoteServer.isInitialized) {
            remoteServer.stop()
        }
    }
}
