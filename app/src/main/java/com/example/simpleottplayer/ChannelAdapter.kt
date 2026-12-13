package com.example.simpleottplayer

import android.graphics.Color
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

    override fun getItemCount(): Int = items.size
}
