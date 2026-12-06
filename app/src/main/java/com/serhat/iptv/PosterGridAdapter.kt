package com.serhat.iptv

import android.graphics.Color
import android.graphics.Rect
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

sealed class MediaGridRow {
    data class CategoryHeader(
        val categoryId: String,
        val title: String,
        val totalCount: Int,
        val isCollapsed: Boolean
    ) : MediaGridRow()

    data class PosterItem(
        val channel: Channel
    ) : MediaGridRow()
}

class PosterGridAdapter(
    private var rows: List<MediaGridRow>,
    private val onHeaderClick: (String) -> Unit,
    private val onPosterClick: (Channel) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val VIEW_TYPE_HEADER = 1
        private const val VIEW_TYPE_POSTER = 2
    }

    class HeaderViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvTitle: TextView = view.findViewById(R.id.tvCategoryHeaderTitle)
        val tvCount: TextView = view.findViewById(R.id.tvCategoryHeaderCount)
    }

    class PosterViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivPoster: ImageView = view.findViewById(R.id.ivPoster)
        val tvTitle: TextView = view.findViewById(R.id.tvPosterTitle)
    }

    override fun getItemViewType(position: Int): Int {
        return when (rows[position]) {
            is MediaGridRow.CategoryHeader -> VIEW_TYPE_HEADER
            is MediaGridRow.PosterItem -> VIEW_TYPE_POSTER
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == VIEW_TYPE_HEADER) {
            HeaderViewHolder(inflater.inflate(R.layout.item_category_header, parent, false))
        } else {
            PosterViewHolder(inflater.inflate(R.layout.item_poster_card, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is MediaGridRow.CategoryHeader -> {
                val h = holder as HeaderViewHolder
                val arrow = if (row.isCollapsed) "▸" else "▾"
                h.tvTitle.text = "$arrow  ${row.title}"
                h.tvCount.text = "${row.totalCount}"

                h.itemView.setOnFocusChangeListener { v, hasFocus ->
                    if (hasFocus) {
                        h.tvTitle.setTextColor(Color.parseColor("#FFD600"))
                        v.requestRectangleOnScreen(Rect(0, 0, v.width, v.height), false)
                    } else {
                        h.tvTitle.setTextColor(Color.parseColor("#FFA000"))
                    }
                }
                h.itemView.setOnClickListener { onHeaderClick(row.categoryId) }
            }

            is MediaGridRow.PosterItem -> {
                val p = holder as PosterViewHolder
                val item = row.channel
                p.tvTitle.text = item.name
                p.ivPoster.scaleType = ImageView.ScaleType.FIT_XY
                p.ivPoster.adjustViewBounds = false

                p.ivPoster.post {
                    val w = p.ivPoster.width
                    if (w > 0) {
                        val targetHeight = (w * 1.48f).toInt().coerceAtLeast(120)
                        if (p.ivPoster.layoutParams.height != targetHeight) {
                            p.ivPoster.layoutParams = p.ivPoster.layoutParams.apply {
                                height = targetHeight
                            }
                        }
                    }
                }

                ImageLoaderHelper.loadInto(
                    CoroutineScope(Dispatchers.Main),
                    p.ivPoster,
                    item.iconUrl
                )

                p.itemView.scaleX = 1.0f
                p.itemView.scaleY = 1.0f
                p.tvTitle.setTextColor(Color.parseColor("#EDEDED"))

                p.itemView.setOnFocusChangeListener { v, hasFocus ->
                    if (hasFocus) {
                        v.scaleX = 1.03f
                        v.scaleY = 1.03f
                        p.tvTitle.setTextColor(Color.parseColor("#FFD600"))
                        v.requestRectangleOnScreen(Rect(0, 0, v.width, v.height), false)
                    } else {
                        v.scaleX = 1.0f
                        v.scaleY = 1.0f
                        p.tvTitle.setTextColor(Color.parseColor("#EDEDED"))
                    }
                }

                p.itemView.setOnClickListener { onPosterClick(item) }
            }
        }
    }

    override fun getItemCount() = rows.size

    fun updateRows(newRows: List<MediaGridRow>) {
        rows = newRows
        notifyDataSetChanged()
    }
}
