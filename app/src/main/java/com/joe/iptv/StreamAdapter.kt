package com.joe.iptv

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class StreamAdapter(
    private var items: List<StreamItem>,
    private val onItemClick: (StreamItem) -> Unit
) : RecyclerView.Adapter<StreamAdapter.StreamViewHolder>() {

    class StreamViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvName: TextView = view.findViewById(R.id.tvStreamName)
        val tvMeta: TextView = view.findViewById(R.id.tvStreamMeta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StreamViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_stream, parent, false)
        return StreamViewHolder(view)
    }

    override fun onBindViewHolder(holder: StreamViewHolder, position: Int) {
        val item = items[position]
        holder.tvName.text = item.name
        holder.tvMeta.text = if (item.categoryName.isNotBlank()) item.categoryName else "Yayın"
        holder.itemView.setOnClickListener { onItemClick(item) }
    }

    override fun getItemCount(): Int = items.size

    fun updateList(newItems: List<StreamItem>) {
        items = newItems
        notifyDataSetChanged()
    }
}
