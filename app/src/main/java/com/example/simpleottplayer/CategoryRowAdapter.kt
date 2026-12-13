package com.example.simpleottplayer

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

class CategoryRowAdapter(
    private val rows: List<CategoryRow>,
    private val onItemClick: (ChannelItem) -> Unit,
    private val onFavoriteToggle: (ChannelItem) -> Unit,
    private val onCategoryHeaderClick: ((CategoryRow) -> Unit)? = null
) : RecyclerView.Adapter<CategoryRowAdapter.CategoryRowViewHolder>() {

    private var activeStreamUrl: String? = null
    private val viewPool = RecyclerView.RecycledViewPool()

    fun setActiveStreamUrl(url: String?) {
        activeStreamUrl = url
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CategoryRowViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_category_row, parent, false)
        return CategoryRowViewHolder(view)
    }

    override fun onBindViewHolder(holder: CategoryRowViewHolder, position: Int) {
        holder.bind(rows[position])
    }

    override fun getItemCount(): Int = rows.size

    inner class CategoryRowViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvTitle: TextView = itemView.findViewById(R.id.tvCategoryTitle)
        private val tvCount: TextView = itemView.findViewById(R.id.tvCategoryCount)
        private val rvCards: RecyclerView = itemView.findViewById(R.id.rvHorizontalCards)
        private val cardAdapter = MediaCardAdapter(
            onClick = onItemClick,
            onFavoriteToggle = { item, pos ->
                onFavoriteToggle(item)
                rvCards.adapter?.notifyItemChanged(pos)
            }
        )

        init {
            rvCards.layoutManager =
                LinearLayoutManager(itemView.context, LinearLayoutManager.HORIZONTAL, false)
            rvCards.setRecycledViewPool(viewPool)
            rvCards.isNestedScrollingEnabled = false
            rvCards.adapter = cardAdapter
        }

        fun bind(row: CategoryRow) {
            tvTitle.text = row.title
            tvCount.text = row.countLabel
            val headerClickListener = View.OnClickListener {
                onCategoryHeaderClick?.invoke(row)
            }
            tvTitle.setOnClickListener(headerClickListener)
            tvCount.setOnClickListener(headerClickListener)
            cardAdapter.submit(row.items, activeStreamUrl)
        }
    }

    private class MediaCardAdapter(
        private val onClick: (ChannelItem) -> Unit,
        private val onFavoriteToggle: (ChannelItem, Int) -> Unit
    ) : RecyclerView.Adapter<MediaCardAdapter.CardViewHolder>() {

        private var items: List<ChannelItem> = emptyList()
        private var activeUrl: String? = null

        fun submit(newItems: List<ChannelItem>, activeStream: String?) {
            items = newItems
            activeUrl = activeStream
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_media_card, parent, false)
            return CardViewHolder(view)
        }

        override fun onBindViewHolder(holder: CardViewHolder, position: Int) {
            holder.bind(items[position], position)
        }

        override fun getItemCount(): Int = items.size

        inner class CardViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val cardRoot: View = itemView.findViewById(R.id.cardRoot)
            private val tvTitle: TextView = itemView.findViewById(R.id.tvCardTitle)
            private val ivPoster: ImageView = itemView.findViewById(R.id.ivPoster)
            private val ivHeart: ImageView = itemView.findViewById(R.id.ivFavoriteHeart)
            private var imageJob: Job? = null

            fun bind(item: ChannelItem, position: Int) {
                tvTitle.text = item.name
                val isPlaying = activeUrl != null && activeUrl == item.streamUrl
                cardRoot.isSelected = isPlaying
                cardRoot.isClickable = true
                cardRoot.isFocusable = true
                tvTitle.setTextColor(
                    if (isPlaying) Color.parseColor("#38BDF8") else Color.parseColor("#E6EDF3")
                )

                updateHeartVisual(item.isFavorite)
                ivHeart.isClickable = true
                ivHeart.isFocusable = false
                ivHeart.setOnClickListener {
                    onFavoriteToggle(item, position)
                }

                cardRoot.setOnClickListener {
                    onClick(item)
                }

                imageJob?.cancel()
                ivPoster.setImageResource(android.R.drawable.presence_video_online)
                ivPoster.setColorFilter(Color.parseColor("#64748B"))

                val url = item.posterUrl?.trim().orEmpty()
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    imageJob = CoroutineScope(Dispatchers.IO).launch {
                        val bmp = try {
                            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                                connectTimeout = 4_000
                                readTimeout = 6_000
                                instanceFollowRedirects = true
                            }
                            conn.inputStream.use { stream ->
                                android.graphics.BitmapFactory.decodeStream(stream)
                            }.also { conn.disconnect() }
                        } catch (_: Throwable) {
                            null
                        }
                        withContext(Dispatchers.Main) {
                            if (bmp != null) {
                                ivPoster.clearColorFilter()
                                ivPoster.setImageBitmap(bmp)
                            }
                        }
                    }
                }
            }

            private fun updateHeartVisual(fav: Boolean) {
                if (fav) {
                    ivHeart.setImageResource(android.R.drawable.btn_star_big_on)
                    ivHeart.setColorFilter(Color.parseColor("#F43F5E"))
                } else {
                    ivHeart.setImageResource(android.R.drawable.btn_star_big_off)
                    ivHeart.setColorFilter(Color.parseColor("#8B949E"))
                }
            }
        }
    }
}
