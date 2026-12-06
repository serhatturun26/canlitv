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

class PosterGridAdapter(
    private var items: List<Channel>,
    private val onClick: (Channel) -> Unit
) : RecyclerView.Adapter<PosterGridAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivPoster: ImageView = view.findViewById(R.id.ivPoster)
        val tvTitle: TextView = view.findViewById(R.id.tvPosterTitle)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_poster_card, parent, false)
        return ViewHolder(v)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        holder.tvTitle.text = item.name

        holder.ivPoster.post {
            val w = holder.ivPoster.width
            if (w > 0) {
                val targetHeight = (w * 1.45f).toInt()
                if (holder.ivPoster.layoutParams.height != targetHeight) {
                    holder.ivPoster.layoutParams = holder.ivPoster.layoutParams.apply {
                        height = targetHeight
                    }
                }
            }
        }

        ImageLoaderHelper.loadInto(
            CoroutineScope(Dispatchers.Main),
            holder.ivPoster,
            item.iconUrl
        )

        holder.itemView.scaleX = 1.0f
        holder.itemView.scaleY = 1.0f
        holder.tvTitle.setTextColor(Color.parseColor("#FFFFFF"))

        holder.itemView.setOnFocusChangeListener { v, hasFocus ->
            if (hasFocus) {
                v.animate().scaleX(1.03f).scaleY(1.03f).setDuration(120L).start()
                holder.tvTitle.setTextColor(Color.parseColor("#FFD600"))
                v.requestRectangleOnScreen(Rect(0, 0, v.width, v.height), false)
            } else {
                v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(120L).start()
                holder.tvTitle.setTextColor(Color.parseColor("#FFFFFF"))
            }
        }

        holder.itemView.setOnClickListener { onClick(item) }
    }

    override fun getItemCount() = items.size

    fun updateList(newItems: List<Channel>) {
        items = newItems
        notifyDataSetChanged()
    }
}
