package com.serhat.iptv

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MediaDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TYPE = "EXTRA_TYPE"
        const val TYPE_MOVIE = "TYPE_MOVIE"
        const val TYPE_SERIES = "TYPE_SERIES"

        const val EXTRA_TITLE = "EXTRA_TITLE"
        const val EXTRA_COVER_URL = "EXTRA_COVER_URL"
        const val EXTRA_META = "EXTRA_META"
        const val EXTRA_PLOT = "EXTRA_PLOT"
        const val EXTRA_STREAM_URL = "EXTRA_STREAM_URL"
        const val EXTRA_PLAYER_INDEX = "EXTRA_PLAYER_INDEX"
        const val EXTRA_SERIES_ID = "EXTRA_SERIES_ID"
        const val EXTRA_CATEGORY_ID = "EXTRA_CATEGORY_ID"

        const val RESULT_OPEN_SERIES_EPISODES = 1001
        const val RESULT_SERIES_ID = "RESULT_SERIES_ID"
        const val RESULT_SERIES_NAME = "RESULT_SERIES_NAME"
        const val RESULT_SERIES_COVER = "RESULT_SERIES_COVER"
        const val RESULT_SERIES_PLOT = "RESULT_SERIES_PLOT"
        const val RESULT_SERIES_META = "RESULT_SERIES_META"
        const val RESULT_SERIES_CATEGORY_ID = "RESULT_SERIES_CATEGORY_ID"

        private const val PREFS_NAME = "iptv_prefs"
    }

    private lateinit var ivBackdrop: ImageView
    private lateinit var ivPosterCover: ImageView
    private lateinit var btnBack: TextView
    private lateinit var tvTitle: TextView
    private lateinit var tvMetaBadge: TextView
    private lateinit var btnAction: TextView
    private lateinit var tvPlot: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_media_detail)

        ivBackdrop = findViewById(R.id.ivBackdrop)
        ivPosterCover = findViewById(R.id.ivPosterCover)
        btnBack = findViewById(R.id.btnBack)
        tvTitle = findViewById(R.id.tvTitle)
        tvMetaBadge = findViewById(R.id.tvMetaBadge)
        btnAction = findViewById(R.id.btnAction)
        tvPlot = findViewById(R.id.tvPlot)

        val mediaType = intent.getStringExtra(EXTRA_TYPE) ?: TYPE_MOVIE
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val coverUrl = intent.getStringExtra(EXTRA_COVER_URL).orEmpty()
        val initialMeta = intent.getStringExtra(EXTRA_META).orEmpty()
        val initialPlot = intent.getStringExtra(EXTRA_PLOT).orEmpty()
        val streamUrl = intent.getStringExtra(EXTRA_STREAM_URL).orEmpty()
        val playerIndex = intent.getIntExtra(EXTRA_PLAYER_INDEX, 0)
        val seriesId = intent.getStringExtra(EXTRA_SERIES_ID).orEmpty()
        val categoryId = intent.getStringExtra(EXTRA_CATEGORY_ID).orEmpty()

        tvTitle.text = title
        bindMeta(initialMeta)
        bindArtwork(coverUrl)

        btnBack.setOnFocusChangeListener { _, hasFocus ->
            btnBack.setTextColor(if (hasFocus) Color.parseColor("#FFD600") else Color.WHITE)
        }
        btnAction.setOnFocusChangeListener { v, hasFocus ->
            v.scaleX = if (hasFocus) 1.05f else 1.0f
            v.scaleY = if (hasFocus) 1.05f else 1.0f
        }

        btnBack.setOnClickListener { finish() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finish()
            }
        })

        if (mediaType == TYPE_SERIES) {
            tvPlot.text = if (initialPlot.isNotBlank()) initialPlot else "Bu dizi için açıklama bulunmuyor."
            btnAction.text = "Bölümleri Aç"
            btnAction.setOnClickListener {
                val resultIntent = Intent().apply {
                    putExtra(RESULT_SERIES_ID, seriesId)
                    putExtra(RESULT_SERIES_NAME, title)
                    putExtra(RESULT_SERIES_COVER, coverUrl)
                    putExtra(RESULT_SERIES_PLOT, initialPlot)
                    putExtra(RESULT_SERIES_META, initialMeta)
                    putExtra(RESULT_SERIES_CATEGORY_ID, categoryId)
                }
                setResult(RESULT_OPEN_SERIES_EPISODES, resultIntent)
                finish()
            }
        } else {
            tvPlot.text = if (initialPlot.isNotBlank()) initialPlot else "Bu film için açıklama yükleniyor..."
            btnAction.text = "Oynat"
            btnAction.setOnClickListener {
                if (ChannelStore.channels.isNotEmpty()) {
                    val intent = Intent(this, PlayerActivity::class.java).apply {
                        putExtra("INDEX", playerIndex.coerceAtLeast(0))
                    }
                    startActivity(intent)
                }
            }

            if (initialPlot.isBlank() && streamUrl.isNotBlank()) {
                val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                val server = prefs.getString("server", "").orEmpty()
                val user = prefs.getString("user", "").orEmpty()
                val pass = prefs.getString("pass", "").orEmpty()
                if (server.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) {
                    val streamId = streamUrl.substringAfterLast("/").substringBeforeLast(".")
                    lifecycleScope.launch {
                        val (fetchedPlot, fetchedMeta) = XtreamApi.fetchVodInfo(server, user, pass, streamId)
                        tvPlot.text = if (fetchedPlot.isNotBlank()) fetchedPlot else "Bu film için açıklama bulunmuyor."
                        if (fetchedMeta.isNotBlank()) {
                            bindMeta(fetchedMeta)
                        }
                    }
                }
            }
        }

        btnAction.post { btnAction.requestFocus() }
    }

    private fun bindMeta(meta: String) {
        if (meta.isNotBlank()) {
            tvMetaBadge.text = meta
            tvMetaBadge.visibility = View.VISIBLE
        } else {
            tvMetaBadge.visibility = View.GONE
        }
    }

    private fun bindArtwork(imageUrl: String) {
        if (imageUrl.isNotBlank()) {
            ivPosterCover.visibility = View.VISIBLE
            ivBackdrop.visibility = View.VISIBLE
            ImageLoaderHelper.loadInto(lifecycleScope, ivPosterCover, imageUrl)
            ImageLoaderHelper.loadInto(lifecycleScope, ivBackdrop, imageUrl)
        } else {
            ivPosterCover.visibility = View.GONE
            ivBackdrop.visibility = View.GONE
        }
    }
}
