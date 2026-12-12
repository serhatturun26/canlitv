package com.example.simpleottplayer

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class ChannelAdapter(
    private val items: List<ChannelItem>,
    private val onClick: (ChannelItem) -> Unit,
    private val onFavoriteToggle: (ChannelItem) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.ChannelViewHolder>() {

    class ChannelViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvIndex: TextView = itemView.findViewById(R.id.tvIndex)
        val tvChannelName: TextView = itemView.findViewById(R.id.tvChannelName)
        val tvChannelGroup: TextView = itemView.findViewById(R.id.tvChannelGroup)
        val tvFavStar: TextView = itemView.findViewById(R.id.tvFavStar)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChannelViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_channel, parent, false)
        return ChannelViewHolder(view)
    }

    override fun onBindViewHolder(holder: ChannelViewHolder, position: Int) {
        val item = items[position]
        holder.tvIndex.text = "${position + 1}"
        holder.tvChannelName.text = item.name
        holder.tvChannelGroup.text = item.group.ifBlank { "Genel" }
        holder.tvFavStar.text = if (item.isFavorite) "★" else "☆"

        holder.itemView.setOnClickListener { onClick(item) }
        holder.tvFavStar.setOnClickListener {
            onFavoriteToggle(item)
            holder.tvFavStar.text = if (item.isFavorite) "★" else "☆"
        }
    }

    override fun getItemCount(): Int = items.size
}
