package com.laqatat.gallery

import android.os.Bundle
import android.os.Environment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import kotlin.concurrent.thread

class VaultPickerActivity : BaseActivity() {

    private lateinit var pathLabel: TextView
    private lateinit var recycler: RecyclerView
    private lateinit var importBtn: Button
    private lateinit var adapter: PickAdapter
    private var current: File = Environment.getExternalStorageDirectory()
    private val selected = HashSet<String>()
    private var browseMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_vault_picker)

        pathLabel = findViewById(R.id.pickerPath)
        recycler = findViewById(R.id.pickerRecycler)
        importBtn = findViewById(R.id.btnImport)
        browseMode = intent.getStringExtra("mode") == "browse"

        adapter = PickAdapter()
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        findViewById<ImageButton>(R.id.btnPickerBack).setOnClickListener { goUpOrFinish() }

        if (browseMode) {
            importBtn.text = "عرض صور المجلد ده"
            importBtn.isEnabled = true
            importBtn.setOnClickListener {
                val i = android.content.Intent(this, AlbumActivity::class.java)
                i.putExtra(AlbumActivity.EXTRA_FOLDER, current.absolutePath)
                i.putExtra(AlbumActivity.EXTRA_NAME, current.name)
                i.putExtra(AlbumActivity.EXTRA_FILESYSTEM, true)
                startActivity(i)
            }
        } else {
            importBtn.setOnClickListener { doImport() }
        }

        loadDir(current)
    }

    private fun loadDir(dir: File) {
        current = dir
        pathLabel.text = dir.absolutePath
        val items = try {
            val all = dir.listFiles()?.toList() ?: emptyList()
            all.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        } catch (e: Exception) {
            emptyList()
        }
        adapter.items = items
        adapter.notifyDataSetChanged()
        recycler.scrollToPosition(0)
    }

    private fun goUpOrFinish() {
        val parent = current.parentFile
        if (parent != null && parent.canRead() && current != Environment.getExternalStorageDirectory()) {
            loadDir(parent)
        } else {
            finish()
        }
    }

    override fun onBackPressed() {
        goUpOrFinish()
    }

    private fun updateImportBtn() {
        importBtn.text = "نقل للخزنة (${selected.size})"
        importBtn.isEnabled = selected.isNotEmpty()
    }

    private fun doImport() {
        if (selected.isEmpty()) return
        importBtn.isEnabled = false
        importBtn.text = "جاري التشفير والنقل..."
        val paths = selected.toSet()
        thread {
            val n = VaultManager.importPaths(this, paths)
            runOnUiThread {
                Toast.makeText(this, "اتنقلت $n ملف للخزنة المشفرة", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    inner class PickAdapter : RecyclerView.Adapter<PickAdapter.VH>() {
        var items: List<File> = emptyList()

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val check: CheckBox = v.findViewById(R.id.pickCheck)
            val icon: ImageView = v.findViewById(R.id.pickIcon)
            val name: TextView = v.findViewById(R.id.pickName)
            val details: TextView = v.findViewById(R.id.pickDetails)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_pick_file, parent, false)
            return VH(v)
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(h: VH, position: Int) {
            val f = items[position]
            val isDir = f.isDirectory
            h.name.text = f.name
            h.details.text = if (isDir) "مجلد" else MediaRepo.formatSize(f.length())
            h.icon.setImageResource(if (isDir) R.drawable.ic_folder else R.drawable.ic_file)
            if (!isDir) {
                val ext = f.extension.lowercase()
                h.icon.setImageResource(
                    when (ext) {
                        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif" -> R.drawable.ic_image
                        "mp4", "3gp", "mkv", "webm", "avi", "mov", "ts" -> R.drawable.ic_play
                        else -> R.drawable.ic_file
                    }
                )
            }
            h.check.setOnCheckedChangeListener(null)
            h.check.isChecked = selected.contains(f.absolutePath)
            h.check.visibility = if (browseMode) View.GONE else View.VISIBLE
            val toggle = View.OnClickListener {
                if (isDir && it === h.itemView) {
                    loadDir(f)
                } else {
                    if (selected.contains(f.absolutePath)) selected.remove(f.absolutePath)
                    else selected.add(f.absolutePath)
                    h.check.isChecked = selected.contains(f.absolutePath)
                    updateImportBtn()
                }
            }
            h.itemView.setOnClickListener(toggle)
            h.check.setOnClickListener(toggle)
        }
    }
}
