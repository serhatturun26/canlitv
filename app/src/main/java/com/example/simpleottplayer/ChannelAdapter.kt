package com.example.simpleottplayer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class ChannelAdapter(
    private val items: List<ChannelItem>,
    private val onClick: (ChannelItem) -> Unit,
    private val onFavoriteToggle: (ChannelItem) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.ChannelViewHolder>() {

    companion object {
        private val posterCache = object : LruCache<String, Bitmap>(
            ((Runtime.getRuntime().maxMemory() / 1024) / 8).toInt().coerceAtLeast(4096)
        ) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return value.byteCount / 1024
            }
        }
        private val posterExecutor = Executors.newFixedThreadPool(3)
        private val mainHandler = Handler(Looper.getMainLooper())
    }

    private var activeStreamUrl: String? = null

    fun setActiveStreamUrl(url: String?) {
        val oldUrl = activeStreamUrl
        if (oldUrl == url) return
        activeStreamUrl = url

        items.forEachIndexed { index, item ->
            if (item.streamUrl == oldUrl || item.streamUrl == url) {
                notifyItemChanged(index)
            }
        }
    }

    private fun findViewByName(root: View, name: String): View? {
        val id = root.resources.getIdentifier(name, "id", root.context.packageName)
        return if (id != 0) root.findViewById(id) else null
    }

    inner class ChannelViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val ivPoster: ImageView? = (findViewByName(itemView, "ivPoster")
            ?: findViewByName(itemView, "imgPoster")
            ?: findViewByName(itemView, "ivChannelLogo")
            ?: findViewByName(itemView, "ivLogo")) as? ImageView
        val tvNumber: TextView? = (findViewByName(itemView, "tvChannelNumber")
            ?: findViewByName(itemView, "tvNumber")) as? TextView
        val tvName: TextView? = (findViewByName(itemView, "tvChannelName")
            ?: findViewByName(itemView, "tvName")) as? TextView
        val tvGroup: TextView? = (findViewByName(itemView, "tvChannelGroup")
            ?: findViewByName(itemView, "tvGroup")) as? TextView
        val btnFav: View? = findViewByName(itemView, "btnFavorite")
            ?: findViewByName(itemView, "btnFav")
            ?: findViewByName(itemView, "ivFavorite")
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChannelViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_channel, parent, false)
        return ChannelViewHolder(view)
    }

    override fun onBindViewHolder(holder: ChannelViewHolder, position: Int) {
        val item = items[position]
        val isPlaying = !activeStreamUrl.isNullOrBlank() && item.streamUrl == activeStreamUrl

        holder.tvNumber?.apply {
            text = if (isPlaying) "▶ ${position + 1}" else "${position + 1}"
            setTextColor(
                if (isPlaying) Color.parseColor("#79C0FF") else Color.parseColor("#8B949E")
            )
        }

        holder.tvName?.apply {
            text = if (isPlaying) "${item.name}  •  İZLENİYOR" else item.name
            setTextColor(
                if (isPlaying) Color.WHITE else Color.parseColor("#E6EDF3")
            )
        }

        holder.tvGroup?.apply {
            text = item.group
            setTextColor(
                if (isPlaying) Color.parseColor("#A5D6FF") else Color.parseColor("#79C0FF")
            )
        }

        (holder.btnFav as? ImageView)?.setImageResource(
            if (item.isFavorite) android.R.drawable.btn_star_big_on
            else android.R.drawable.btn_star_big_off
        )

        bindPoster(holder.ivPoster, item.posterUrl, item.streamUrl)

        holder.itemView.isSelected = isPlaying
        holder.itemView.setBackgroundResource(
            if (isPlaying) R.drawable.bg_active_channel_item else R.drawable.bg_focus_item
        )

        holder.itemView.setOnClickListener { onClick(item) }
        holder.btnFav?.setOnClickListener {
            onFavoriteToggle(item)
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                notifyItemChanged(pos)
            }
        }
    }

    private fun bindPoster(imageView: ImageView?, posterUrl: String?, tagKey: String) {
        if (imageView == null) return
        val cleanUrl = posterUrl?.trim().orEmpty()
        imageView.tag = tagKey

        if (cleanUrl.isEmpty()) {
            imageView.setImageResource(android.R.drawable.ic_menu_gallery)
            imageView.setBackgroundColor(Color.parseColor("#161B22"))
            return
        }

        posterCache.get(cleanUrl)?.let { cached ->
            imageView.setBackgroundColor(Color.TRANSPARENT)
            imageView.setImageBitmap(cached)
            return
        }

        imageView.setImageResource(android.R.drawable.ic_menu_gallery)
        imageView.setBackgroundColor(Color.parseColor("#161B22"))

        posterExecutor.execute {
            val bitmap = downloadBitmap(cleanUrl) ?: return@execute
            posterCache.put(cleanUrl, bitmap)
            mainHandler.post {
                if (imageView.tag == tagKey) {
                    imageView.setBackgroundColor(Color.TRANSPARENT)
                    imageView.setImageBitmap(bitmap)
                }
            }
        }
    }

    private fun downloadBitmap(urlStr: String): Bitmap? {
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 8_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", "IPTVProPlayer/1.0 (Android TV)")
            }
            conn.inputStream.use { stream ->
                val options = BitmapFactory.Options().apply {
                    inSampleSize = 2
                }
                BitmapFactory.decodeStream(stream, null, options)
            }.also {
                conn.disconnect()
            }
        } catch (_: Throwable) {
            null
        }
    }

    override fun getItemCount(): Int = items.size
}
