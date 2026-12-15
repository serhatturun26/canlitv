holder.itemView.setOnFocusChangeListener { v, hasFocus ->
    if (hasFocus) {
        v.scaleX = 1.07f
        v.scaleY = 1.07f
        v.translationZ = 8f
        holder.title.setTextColor(android.graphics.Color.parseColor("#111111"))
        holder.sub.setTextColor(android.graphics.Color.parseColor("#3E2723"))
    } else {
        v.scaleX = 1.0f
        v.scaleY = 1.0f
        v.translationZ = 0f
        holder.title.setTextColor(android.graphics.Color.parseColor("#1C1E21"))
        holder.sub.setTextColor(android.graphics.Color.parseColor("#455A64"))
    }
}
