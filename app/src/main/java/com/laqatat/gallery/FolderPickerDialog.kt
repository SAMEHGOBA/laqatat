package com.laqatat.gallery

import android.app.AlertDialog
import android.content.Context
import android.os.Environment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File

object FolderPickerDialog {

    /**
     * multi=true: checkboxes, returns all checked paths.
     * multi=false: single choice, returns set with one path.
     */
    fun show(
        context: Context,
        title: String,
        multi: Boolean,
        prechecked: Set<String>,
        allowNewFolder: Boolean,
        onResult: (Set<String>) -> Unit
    ) {
        val folders = ArrayList<Album>()
        folders.addAll(MediaRepo.allImageFolders(context))
        val roots = listOf(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
            File(Environment.getExternalStorageDirectory(), "Screenshots")
        )
        for (r in roots) {
            if (r.exists() && folders.none { it.path == r.absolutePath }) {
                folders.add(Album(r.name, r.absolutePath, 0, null))
            }
        }

        val checked = prechecked.toMutableSet()

        val view = LayoutInflater.from(context).inflate(R.layout.dialog_folders, null)
        val titleView = view.findViewById<TextView>(R.id.folderDialogTitle)
        val list = view.findViewById<RecyclerView>(R.id.folderDialogList)
        val newBtn = view.findViewById<Button>(R.id.folderDialogNew)
        titleView.text = title

        val adapter = FolderRowAdapter(folders, checked, multi)
        list.layoutManager = LinearLayoutManager(context)
        list.adapter = adapter

        val dialog = AlertDialog.Builder(context)
            .setView(view)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("تم", null)
            .create()

        newBtn.visibility = if (allowNewFolder) View.VISIBLE else View.GONE
        newBtn.setOnClickListener {
            val input = EditText(context)
            input.hint = "اسم المجلد الجديد"
            AlertDialog.Builder(context)
                .setTitle("مجلد جديد داخل Pictures")
                .setView(input)
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("إنشاء") { _, _ ->
                    val name = input.text.toString().trim()
                    if (name.isEmpty()) return@setPositiveButton
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        name
                    )
                    if (dir.mkdirs() || dir.exists()) {
                        val album = Album(dir.name, dir.absolutePath, 0, null)
                        folders.add(0, album)
                        adapter.notifyItemInserted(0)
                        checked.clear()
                        checked.add(dir.absolutePath)
                        adapter.notifyDataSetChanged()
                    } else {
                        Toast.makeText(context, "مش قادر أنشئ المجلد", Toast.LENGTH_SHORT).show()
                    }
                }
                .show()
        }

        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (checked.isEmpty()) {
                Toast.makeText(context, "اختار مجلد الأول", Toast.LENGTH_SHORT).show()
            } else {
                dialog.dismiss()
                onResult(checked.toSet())
            }
        }
    }

    private class FolderRowAdapter(
        val folders: List<Album>,
        val checked: MutableSet<String>,
        val multi: Boolean
    ) : RecyclerView.Adapter<FolderRowAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val box: CheckBox = v.findViewById(R.id.folderCheck)
            val name: TextView = v.findViewById(R.id.folderName)
            val path: TextView = v.findViewById(R.id.folderPath)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_folder, parent, false)
            return VH(v)
        }

        override fun getItemCount() = folders.size

        override fun onBindViewHolder(h: VH, position: Int) {
            val a = folders[position]
            h.name.text = if (a.count > 0) "${a.name} (${a.count})" else a.name
            h.path.text = a.path
            h.box.setOnCheckedChangeListener(null)
            h.box.isChecked = checked.contains(a.path)
            val toggle = View.OnClickListener {
                if (multi) {
                    if (checked.contains(a.path)) checked.remove(a.path) else checked.add(a.path)
                } else {
                    checked.clear()
                    checked.add(a.path)
                }
                notifyDataSetChanged()
            }
            h.itemView.setOnClickListener(toggle)
            h.box.setOnClickListener(toggle)
        }
    }
}
