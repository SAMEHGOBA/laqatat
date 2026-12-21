package com.laqatat.gallery

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class VaultAdapter(
    var entries: List<VaultEntry>,
    val onClick: (VaultEntry) -> Unit,
    val onLongClick: (VaultEntry) -> Unit
) : RecyclerView.Adapter<VaultAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val icon: ImageView = v.findViewById(R.id.vaultIcon)
        val name: TextView = v.findViewById(R.id.vaultName)
        val details: TextView = v.findViewById(R.id.vaultDetails)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_vault, parent, false)
        return VH(v)
    }

    override fun getItemCount() = entries.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val e = entries[position]
        h.name.text = e.name
        h.details.text = MediaRepo.formatSize(e.size) + " • " +
            MediaRepo.formatDate(e.addedAt / 1000)
        h.icon.setImageResource(
            when {
                e.isImage -> R.drawable.ic_image
                e.isVideo -> R.drawable.ic_play
                else -> R.drawable.ic_file
            }
        )
        h.itemView.setOnClickListener { onClick(e) }
        h.itemView.setOnLongClickListener { onLongClick(e); true }
    }
}
