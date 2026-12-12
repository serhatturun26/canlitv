package com.serhat.joeiptv

import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.serhat.joeiptv.databinding.ItemChannelBinding

class ChannelAdapter(
    private val onChannelClick: (Channel) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.ChannelViewHolder>() {

    private var channels: List<Channel> = emptyList()
    private var selectedUrl: String? = null

    fun submitList(newList: List<Channel>) {
        channels = newList
        notifyDataSetChanged()
    }

    fun setSelectedChannel(url: String) {
        selectedUrl = url
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChannelViewHolder {
        val binding = ItemChannelBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ChannelViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ChannelViewHolder, position: Int) {
        holder.bind(channels[position], position)
    }

    override fun getItemCount(): Int = channels.size

    inner class ChannelViewHolder(
        private val binding: ItemChannelBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(channel: Channel, position: Int) {
            binding.tvIndex.text = (position + 1).toString()
            binding.tvChannelName.text = channel.name
            binding.tvChannelMeta.text = channel.tvgId
            binding.tvSourceBadge.text = channel.source

            val isSelected = channel.url == selectedUrl
            if (isSelected) {
                binding.itemRoot.setBackgroundColor(
                    ContextCompat.getColor(binding.root.context, R.color.surface_selected)
                )
                binding.tvChannelName.setTextColor(
                    ContextCompat.getColor(binding.root.context, R.color.accent_red)
                )
            } else {
                binding.itemRoot.setBackgroundColor(Color.TRANSPARENT)
                binding.tvChannelName.setTextColor(
                    ContextCompat.getColor(binding.root.context, R.color.text_primary)
                )
            }

            binding.root.setOnClickListener {
                onChannelClick(channel)
            }
        }
    }
}
