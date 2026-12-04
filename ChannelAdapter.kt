package com.serhat.iptv

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class ChannelAdapter(
    private var channels: List<Channel>,
    private val onClick: (Channel) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvNum: TextView = view.findViewById(R.id.tvChannelNumber)
        val tvName: TextView = view.findViewById(R.id.tvChannelName)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_channel, parent, false)
        return ViewHolder(v)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = channels[position]
        holder.tvNum.text = item.num.toString()
        holder.tvName.text = item.name

        // TV Kumandası ile üzerine gelindiğinde vurgu rengi
        holder.itemView.setOnFocusChangeListener { v, hasFocus ->
            if (hasFocus) {
                v.setBackgroundColor(Color.parseColor("#333333"))
                holder.tvName.setTextColor(Color.parseColor("#FFD600"))
            } else {
                v.setBackgroundColor(Color.parseColor("#1E1E1E"))
                holder.tvName.setTextColor(Color.parseColor("#FFFFFF"))
            }
        }

        holder.itemView.setOnClickListener { onClick(item) }
    }

    override fun getItemCount() = channels.size

    fun updateList(newList: List<Channel>) {
        channels = newList
        notifyDataSetChanged()
    }
}
