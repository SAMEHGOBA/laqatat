package com.laqatat.gallery

import android.app.AlertDialog
import android.app.DatePickerDialog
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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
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
    private lateinit var filterButton: TextView
    private var allImages: List<ImageItem> = emptyList()

    // Date filter (screenshots album). 0 = no limit. Epoch millis, day-aligned.
    private var filterFrom: Long = 0L
    private var filterTo: Long = 0L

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
        filterButton = findViewById(R.id.btnDateFilter)
        if (isScreenshotsAlbum()) {
            filterButton.visibility = View.VISIBLE
            filterButton.setOnClickListener { showDateFilterDialog() }
        }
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
                allImages = images
                applyFilter()
            }
        }
    }

    private fun isScreenshotsAlbum(): Boolean {
        val n = intent.getStringExtra(EXTRA_NAME) ?: File(folder).name
        val low = n.lowercase(Locale.ROOT)
        return low.contains("screenshot") || n == "لقطات الشاشة" || n == "صور الشاشة"
    }

    private fun applyFilter() {
        val list = allImages.filter { it ->
            val d = it.dateModified * 1000L
            if (filterFrom == 0L && filterTo == 0L) true
            else if (d <= 0L) false
            else (filterFrom == 0L || d >= filterFrom) && (filterTo == 0L || d <= filterTo)
        }
        adapter.clearSelection()
        adapter.images = list
        adapter.notifyDataSetChanged()
        updateBottomBar()
        filterButton.alpha = if (filterFrom == 0L && filterTo == 0L) 0.6f else 1f
    }

    private fun fmtDate(ms: Long): String =
        SimpleDateFormat("d MMM yyyy", Locale("ar", "EG")).format(java.util.Date(ms))

    private fun showDateFilterDialog() {
        val items = arrayOf(
            if (filterFrom == 0L) "من تاريخ" else "من تاريخ: " + fmtDate(filterFrom),
            if (filterTo == 0L) "إلى تاريخ" else "إلى تاريخ: " + fmtDate(filterTo),
            "مسح الفلتر"
        )
        AlertDialog.Builder(this)
            .setTitle("فلتر التاريخ")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> pickDate(filterFrom) { ms ->
                        filterFrom = ms
                        normalizeRange()
                        applyFilter()
                        showDateFilterDialog()
                    }
                    1 -> pickDate(filterTo) { ms ->
                        filterTo = ms + 86399999L
                        normalizeRange()
                        applyFilter()
                        showDateFilterDialog()
                    }
                    else -> {
                        filterFrom = 0L
                        filterTo = 0L
                        applyFilter()
                    }
                }
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun pickDate(initialMs: Long, onPick: (Long) -> Unit) {
        val cal = Calendar.getInstance()
        if (initialMs > 0L) cal.timeInMillis = initialMs
        DatePickerDialog(
            this,
            { _, y, m, d ->
                val c = Calendar.getInstance()
                c.set(y, m, d, 0, 0, 0)
                c.set(Calendar.MILLISECOND, 0)
                onPick(c.timeInMillis)
            },
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    private fun normalizeRange() {
        if (filterFrom != 0L && filterTo != 0L && filterFrom > filterTo) {
            val a = filterFrom
            filterFrom = filterTo
            filterTo = a + 86399999L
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
        showDest(title) { chosen ->
            val dest = chosen.firstOrNull() ?: return@showDest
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
