package com.example.simpleottplayer

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class BottomChannelStripAdapter(
    private val items: List<ChannelItem>,
    private val onChannelSelected: (ChannelItem, Int) -> Unit
) : RecyclerView.Adapter<BottomChannelStripAdapter.StripViewHolder>() {

    private var activeStreamUrl: String? = null

    fun setActiveStreamUrl(url: String?) {
        if (activeStreamUrl == url) return
        activeStreamUrl = url
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StripViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_bottom_channel, parent, false)
        return StripViewHolder(view)
    }

    override fun onBindViewHolder(holder: StripViewHolder, position: Int) {
        val item = items[position]
        val isSelected = !activeStreamUrl.isNullOrBlank() && item.streamUrl == activeStreamUrl

        holder.tvTitle.text = "${position + 1}. ${item.name}"
        if (isSelected) {
            holder.tvStatus.text = "● İZLENİYOR"
            holder.tvStatus.setTextColor(Color.parseColor("#58A6FF"))
            holder.tvTitle.setTextColor(Color.WHITE)
        } else {
            holder.tvStatus.text = item.group.ifBlank { "Canlı TV" }
            holder.tvStatus.setTextColor(Color.parseColor("#8B949E"))
            holder.tvTitle.setTextColor(Color.parseColor("#E6EDF3"))
        }

        val bg = GradientDrawable().apply {
            cornerRadius = 14f
            if (isSelected) {
                setColor(Color.parseColor("#E61F6FEB"))
                setStroke(4, Color.parseColor("#79C0FF"))
            } else {
                setColor(Color.parseColor("#CC161B22"))
                setStroke(2, Color.parseColor("#30363D"))
            }
        }
        holder.root.background = bg

        holder.root.setOnFocusChangeListener { _, hasFocus ->
            val focusBg = GradientDrawable().apply {
                cornerRadius = 14f
                if (isSelected) {
                    setColor(Color.parseColor("#FF1F6FEB"))
                    setStroke(if (hasFocus) 6 else 4, Color.WHITE)
                } else {
                    setColor(if (hasFocus) Color.parseColor("#E621262D") else Color.parseColor("#CC161B22"))
                    setStroke(if (hasFocus) 4 else 2, if (hasFocus) Color.parseColor("#58A6FF") else Color.parseColor("#30363D"))
                }
            }
            holder.root.background = focusBg
        }

        holder.root.setOnClickListener {
            onChannelSelected(item, position)
        }
    }

    override fun getItemCount(): Int = items.size

    class StripViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val root: LinearLayout = view.findViewById(R.id.bottomCardRoot)
        val tvTitle: TextView = view.findViewById(R.id.tvBottomChannelTitle)
        val tvStatus: TextView = view.findViewById(R.id.tvBottomChannelStatus)
    }
}
