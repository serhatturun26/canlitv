package com.example.simpleottplayer

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.simpleottplayer.databinding.ItemChannelBinding

class ChannelAdapter(
    private val items: List<ChannelItem>,
    private val onClick: (ChannelItem) -> Unit,
    private val onFavoriteToggle: (ChannelItem) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.ChannelViewHolder>() {

    inner class ChannelViewHolder(val binding: ItemChannelBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChannelViewHolder {
        val binding = ItemChannelBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ChannelViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ChannelViewHolder, position: Int) {
        val item = items[position]
        holder.binding.tvChannelName.text = item.name
        holder.binding.tvChannelGroup.text = item.group

        val starIcon = if (item.isFavorite) {
            android.R.drawable.btn_star_big_on
        } else {
            android.R.drawable.btn_star_big_off
        }
        holder.binding.btnFavorite.setImageResource(starIcon)

        holder.itemView.setOnClickListener {
            onClick(item)
        }

        holder.binding.btnFavorite.setOnClickListener {
            onFavoriteToggle(item)
            notifyItemChanged(position)
        }
    }

    override fun getItemCount(): Int = items.size
}
