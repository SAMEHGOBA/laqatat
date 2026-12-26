package com.laqatat.gallery

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide

class AlbumsAdapter(
    var albums: List<Album>,
    val onClick: (Album) -> Unit,
    val onLongClick: (Album) -> Unit
) : RecyclerView.Adapter<AlbumsAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val cover: ImageView = v.findViewById(R.id.albumCover)
        val name: TextView = v.findViewById(R.id.albumName)
        val count: TextView = v.findViewById(R.id.albumCount)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_album, parent, false)
        return VH(v)
    }

    override fun getItemCount() = albums.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val a = albums[position]
        h.name.text = a.name
        h.count.text = "${a.count} صورة"
        if (a.coverPath != null && Prefs.thumbsEnabled(h.cover.context)) {
            Glide.with(h.cover).load(a.coverPath).centerCrop().override(500)
                .placeholder(R.drawable.ic_image).into(h.cover)
        } else {
            Glide.with(h.cover).clear(h.cover)
            h.cover.setImageResource(R.drawable.ic_image)
        }
        h.itemView.setOnClickListener { onClick(a) }
        h.itemView.setOnLongClickListener { onLongClick(a); true }
    }
}
