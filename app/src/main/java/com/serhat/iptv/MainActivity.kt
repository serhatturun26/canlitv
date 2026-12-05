package com.serhat.iptv

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private var allChannels: List<Channel> = emptyList()
    private lateinit var adapter: ChannelAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            setContentView(R.layout.activity_main)

            val prefs = getSharedPreferences("iptv_prefs", Context.MODE_PRIVATE)
            val etServer = findViewById<EditText>(R.id.etServer)
            val etUsername = findViewById<EditText>(R.id.etUsername)
            val etPassword = findViewById<EditText>(R.id.etPassword)
            val btnLoad = findViewById<Button>(R.id.btnLoad)
            val etSearch = findViewById<EditText>(R.id.etSearch)
            val rvChannels = findViewById<RecyclerView>(R.id.rvChannels)
            val loginPanel = findViewById<LinearLayout>(R.id.loginPanel)

            etServer.setText(prefs.getString("server", ""))
            etUsername.setText(prefs.getString("user", ""))
            etPassword.setText(prefs.getString("pass", ""))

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

            fun loadChannels(server: String, user: String, pass: String) {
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

            btnLoad.setOnClickListener {
                val s = etServer.text.toString().trim()
                val u = etUsername.text.toString().trim()
                val p = etPassword.text.toString().trim()
                if (s.isNotEmpty() && u.isNotEmpty() && p.isNotEmpty()) {
                    prefs.edit().putString("server", s).putString("user", u).putString("pass", p).apply()
                    loadChannels(s, u, p)
                } else {
                    Toast.makeText(this, "Sunucu, kullanıcı adı ve şifre girin", Toast.LENGTH_SHORT).show()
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

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized && allChannels.isNotEmpty()) {
            adapter.updateList(allChannels, ChannelStore.activeIndex)
        }
    }
}
