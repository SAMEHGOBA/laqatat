package com.laqatat.gallery

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import kotlin.concurrent.thread

class AlbumActivity : BaseActivity() {

    companion object {
        const val EXTRA_FOLDER = "folder"
        const val EXTRA_NAME = "name"
        const val EXTRA_FILESYSTEM = "filesystem"
    }

    private lateinit var folder: String
    private var filesystemMode = false
    private lateinit var recycler: RecyclerView
    private lateinit var bottomBar: View
    private lateinit var titleView: TextView
    private lateinit var adapter: ImagesAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_album)

        folder = intent.getStringExtra(EXTRA_FOLDER) ?: ""
        filesystemMode = intent.getBooleanExtra(EXTRA_FILESYSTEM, false)
        titleView = findViewById(R.id.albumTitle)
        titleView.text = intent.getStringExtra(EXTRA_NAME) ?: File(folder).name

        recycler = findViewById(R.id.imagesRecycler)
        bottomBar = findViewById(R.id.bottomBar)

        adapter = ImagesAdapter(emptyList(),
            onClick = { pos ->
                if (adapter.selectionMode) {
                    toggleSelection(pos)
                } else {
                    ViewerData.paths = adapter.images.map { it.path }
                    val i = Intent(this, ViewerActivity::class.java)
                    i.putExtra(ViewerActivity.EXTRA_INDEX, pos)
                    startActivity(i)
                }
            },
            onLongClick = { pos ->
                if (!adapter.selectionMode) adapter.selectionMode = true
                toggleSelection(pos)
            }
        )
        recycler.layoutManager = GridLayoutManager(this, 3)
        recycler.adapter = adapter

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.btnSelectAll).setOnClickListener {
            adapter.selectAll()
            updateBottomBar()
        }

        findViewById<ImageButton>(R.id.opDelete).setOnClickListener { deleteSelected() }
        findViewById<ImageButton>(R.id.opMove).setOnClickListener { moveOrCopySelected(true) }
        findViewById<ImageButton>(R.id.opCopy).setOnClickListener { moveOrCopySelected(false) }
        findViewById<ImageButton>(R.id.opShare).setOnClickListener { shareSelected() }
        findViewById<ImageButton>(R.id.opCancel).setOnClickListener {
            adapter.clearSelection()
            updateBottomBar()
        }

        loadImages()
    }

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized) loadImages()
    }

    private fun loadImages() {
        thread {
            val images = if (filesystemMode) {
                (java.io.File(folder).listFiles()?.filter {
                    it.isFile && MediaRepo.IMAGE_EXTENSIONS.contains(it.extension.lowercase())
                }?.sortedByDescending { it.lastModified() }?.map {
                    ImageItem(0, it.absolutePath, it.name, it.length(),
                        it.lastModified() / 1000, 0, 0)
                } ?: emptyList())
            } else {
                MediaRepo.imagesInFolder(this, folder)
            }
            runOnUiThread {
                adapter.clearSelection()
                adapter.images = images
                adapter.notifyDataSetChanged()
                updateBottomBar()
            }
        }
    }

    private fun toggleSelection(pos: Int) {
        if (adapter.selected.contains(pos)) adapter.selected.remove(pos)
        else adapter.selected.add(pos)
        if (adapter.selected.isEmpty()) adapter.selectionMode = false
        adapter.notifyDataSetChanged()
        updateBottomBar()
    }

    private fun updateBottomBar() {
        bottomBar.visibility =
            if (adapter.selectionMode && adapter.selected.isNotEmpty()) View.VISIBLE else View.GONE
        titleView.text = if (adapter.selectionMode && adapter.selected.isNotEmpty()) {
            "${adapter.selected.size} مختارة"
        } else {
            intent.getStringExtra(EXTRA_NAME) ?: File(folder).name
        }
    }

    private fun deleteSelected() {
        val items = adapter.selectedItems()
        thread {
            val n = BinManager.moveToBin(this, items.map { it.path })
            runOnUiThread {
                Toast.makeText(this, "اتنقلت $n صورة لسلة المحذوفات", Toast.LENGTH_SHORT).show()
                loadImages()
            }
        }
    }

    private fun moveOrCopySelected(move: Boolean) {
        val items = adapter.selectedItems()
        val title = if (move) "نقل إلى" else "نسخ إلى"
        FolderPickerDialog.show(this, title, multi = false, prechecked = emptySet(),
            allowNewFolder = true) { chosen ->
            val dest = chosen.firstOrNull() ?: return@show
            thread {
                val n = MediaRepo.copyOrMove(this, items, File(dest), move)
                runOnUiThread {
                    Toast.makeText(
                        this,
                        if (move) "اتنقلت $n صورة" else "اتنسخت $n صورة",
                        Toast.LENGTH_SHORT
                    ).show()
                    loadImages()
                }
            }
        }
    }

    private fun shareSelected() {
        val items = adapter.selectedItems()
        try {
            val uris = ArrayList<Uri>()
            for (it in items) {
                uris.add(
                    FileProvider.getUriForFile(
                        this, "com.laqatat.gallery.fileprovider", File(it.path)
                    )
                )
            }
            val i = Intent(Intent.ACTION_SEND_MULTIPLE)
            i.type = "image/*"
            i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, "مشاركة"))
        } catch (e: Exception) {
            Toast.makeText(this, "مش قادر أشارك الملفات دي", Toast.LENGTH_SHORT).show()
        }
    }
}
