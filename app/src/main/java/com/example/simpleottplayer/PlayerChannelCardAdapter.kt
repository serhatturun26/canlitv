package com.example.simpleottplayer

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class PlayerChannelCardAdapter(
    private val items: List<ChannelItem>,
    private val onSelect: (ChannelItem, Int) -> Unit
) : RecyclerView.Adapter<PlayerChannelCardAdapter.VH>() {

    private var activeUrl: String? = null

    fun setActiveUrl(url: String?) {
        activeUrl = url
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_player_channel_card, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(items[position], position)
    }

    override fun getItemCount(): Int = items.size

    inner class VH(view: View) : RecyclerView.ViewHolder(view) {
        private val container: View = view.findViewById(R.id.cardContainer)
        private val tvNumber: TextView = view.findViewById(R.id.tvCardNumber)
        private val ivLogo: ImageView = view.findViewById(R.id.ivCardLogo)
        private val tvLiveBadge: TextView = view.findViewById(R.id.tvCardLiveBadge)
        private val tvTitle: TextView = view.findViewById(R.id.tvCardTitle)
        private val tvSubtitle: TextView = view.findViewById(R.id.tvCardSubtitle)
        private val progressBar: ProgressBar = view.findViewById(R.id.pbCardProgress)

        fun bind(item: ChannelItem, position: Int) {
            val isSelected = activeUrl != null && activeUrl == item.streamUrl
            tvNumber.text = "${position + 1}"
            tvTitle.text = item.name
            tvSubtitle.text = "▶ ${item.group.ifBlank { "Canlı Yayın" }}"
            tvLiveBadge.visibility = if (isSelected) View.VISIBLE else View.GONE
            progressBar.progress = if (isSelected) 75 else 45

            container.setBackgroundColor(
                if (isSelected) Color.parseColor("#2A2115") else Color.parseColor("#151C28")
            )
            tvTitle.setTextColor(
                if (isSelected) Color.parseColor("#FDE68A") else Color.parseColor("#FFFFFF")
            )

            ivLogo.setImageResource(android.R.drawable.presence_video_online)
            ivLogo.setColorFilter(if (isSelected) Color.parseColor("#F59E0B") else Color.parseColor("#9CA3AF"))

            container.setOnClickListener { onSelect(item, position) }
        }
    }
}
