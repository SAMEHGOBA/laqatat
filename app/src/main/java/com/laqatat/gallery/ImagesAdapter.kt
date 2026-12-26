package com.laqatat.gallery

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide

class ImagesAdapter(
    var images: List<ImageItem>,
    val onClick: (Int) -> Unit,
    val onLongClick: (Int) -> Unit
) : RecyclerView.Adapter<ImagesAdapter.VH>() {

    val selected = HashSet<Int>()
    var selectionMode = false

    fun clearSelection() {
        selected.clear()
        selectionMode = false
        notifyDataSetChanged()
    }

    fun selectedItems(): List<ImageItem> = selected.sorted().map { images[it] }

    fun selectAll() {
        selected.clear()
        selected.addAll(images.indices)
        selectionMode = images.isNotEmpty()
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val image: ImageView = v.findViewById(R.id.gridImage)
        val overlay: View = v.findViewById(R.id.gridOverlay)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_image, parent, false)
        return VH(v)
    }

    override fun getItemCount() = images.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val img = images[position]
        if (Prefs.thumbsEnabled(h.image.context)) {
            Glide.with(h.image).load(img.path).centerCrop().override(400)
                .placeholder(R.drawable.ic_image).into(h.image)
        } else {
            Glide.with(h.image).clear(h.image)
            h.image.setImageResource(R.drawable.ic_image)
        }
        h.overlay.visibility = if (selected.contains(position)) View.VISIBLE else View.GONE
        h.itemView.setOnClickListener { onClick(position) }
        h.itemView.setOnLongClickListener { onLongClick(position); true }
    }
}
