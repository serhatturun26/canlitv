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

class ChannelAdapter(
    private var channels: List<Channel>,
    private var activeChannelIndex: Int = -1,
    private val onClick: (Channel) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvNum: TextView = view.findViewById(R.id.tvChannelNumber)
        val ivCover: ImageView = view.findViewById(R.id.ivChannelCover)
        val tvName: TextView = view.findViewById(R.id.tvChannelName)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_channel, parent, false)
        return ViewHolder(v)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = channels[position]
        val isActive = activeChannelIndex >= 0 && (item.num - 1) == activeChannelIndex

        holder.tvNum.text = if (isActive) "▶ ${item.num}" else item.num.toString()
        holder.tvName.text = item.name

        if (item.iconUrl.isNotBlank()) {
            holder.ivCover.visibility = View.VISIBLE
            ImageLoaderHelper.loadInto(
                CoroutineScope(Dispatchers.Main),
                holder.ivCover,
                item.iconUrl
            )
        } else {
            holder.ivCover.visibility = View.GONE
        }

        fun applyNormalStyle() {
            if (isActive) {
                holder.itemView.setBackgroundColor(Color.parseColor("#2B2600"))
                holder.tvNum.setTextColor(Color.parseColor("#FFD600"))
                holder.tvName.setTextColor(Color.parseColor("#FFD600"))
            } else {
                holder.itemView.setBackgroundColor(Color.parseColor("#1E1E1E"))
                holder.tvNum.setTextColor(Color.parseColor("#FFD600"))
                holder.tvName.setTextColor(Color.parseColor("#FFFFFF"))
            }
        }

        applyNormalStyle()

        holder.itemView.setOnFocusChangeListener { v, hasFocus ->
            if (hasFocus) {
                v.setBackgroundColor(Color.parseColor("#3B3000"))
                holder.tvNum.setTextColor(Color.parseColor("#FFD600"))
                holder.tvName.setTextColor(Color.parseColor("#FFD600"))
                v.requestRectangleOnScreen(Rect(0, 0, v.width, v.height), false)
            } else {
                applyNormalStyle()
            }
        }

        holder.itemView.setOnClickListener { onClick(item) }
    }

    override fun getItemCount() = channels.size

    fun updateList(newList: List<Channel>, activeIdx: Int = activeChannelIndex) {
        channels = newList
        activeChannelIndex = activeIdx
        notifyDataSetChanged()
    }
}
