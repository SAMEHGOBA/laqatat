package com.laqatat.gallery

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.concurrent.thread

class RecycleBinActivity : BaseActivity() {

    private lateinit var recycler: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var stats: TextView
    private lateinit var bottomBar: View
    private lateinit var adapter: ImagesAdapter
    private var entries: List<BinEntry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_recycle_bin)

        recycler = findViewById(R.id.binRecycler)
        emptyView = findViewById(R.id.binEmpty)
        stats = findViewById(R.id.binStats)
        bottomBar = findViewById(R.id.binBottomBar)

        adapter = ImagesAdapter(emptyList(),
            onClick = { pos ->
                if (adapter.selectionMode) {
                    toggleSelection(pos)
                } else {
                    ViewerData.paths = adapter.images.map { it.path }
                    val i = Intent(this, ViewerActivity::class.java)
                    i.putExtra(ViewerActivity.EXTRA_INDEX, pos)
                    i.putExtra(ViewerActivity.EXTRA_READONLY, true)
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

        findViewById<ImageButton>(R.id.btnBinBack).setOnClickListener { finish() }

        findViewById<TextView>(R.id.btnRestoreAllBin).setOnClickListener {
            val all = BinManager.list(this)
            if (all.isEmpty()) {
                Toast.makeText(this, "السلة فاضية", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            AlertDialog.Builder(this)
                .setTitle("استرجاع كل السلة")
                .setMessage(
                    "هيتنسخ ${all.size} ملف (${MediaRepo.formatSize(all.sumOf { it.size })}) لأماكنهم الأصلية اللي اتمسحوا منها.\n\n" +
                        "مفيش ملف بيتحط فوق ملف موجود (لو الاسم موجود بيترجع برقم جنب الاسم)، وكل نسخة بتتأكد بالهاش وبفتحها — والنسخ في السلة مش بتتمسح من العملية دي أبدًا، تمسحها بنفسك لما تتأكد."
                )
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("استرجاع الكل") { _, _ ->
                    val pd = android.app.ProgressDialog(this)
                    pd.setTitle("جاري الاسترجاع... متقفلش التطبيق")
                    pd.setProgressStyle(android.app.ProgressDialog.STYLE_HORIZONTAL)
                    pd.max = all.size
                    pd.setCancelable(false)
                    pd.setCanceledOnTouchOutside(false)
                    pd.show()
                    thread {
                        var ok = 0
                        all.forEachIndexed { i, e ->
                            runOnUiThread { pd.progress = i + 1; pd.setMessage(e.name) }
                            if (BinManager.restore(this, e)) ok++
                        }
                        val failed = all.size - ok
                        runOnUiThread {
                            pd.dismiss()
                            AlertDialog.Builder(this)
                                .setTitle("خلص الاسترجاع")
                                .setMessage(
                                    (if (failed == 0)
                                        "اتنسخ $ok ملف لمكانه الأصلي بنجاح."
                                    else
                                        "اتنسخ $ok ملف، وفشل $failed (نسخهم في السلة سليمة وموجودة).") +
                                        "\n\nالنسخ في السلة لسه موجودة — امسحها بنفسك بعد ما تتأكد إن كل حاجة رجعت."
                                )
                                .setPositiveButton("تمام", null)
                                .show()
                            loadBin()
                        }
                    }
                }
                .show()
        }

        findViewById<TextView>(R.id.btnEmptyBin).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("إفراغ السلة")
                .setMessage("كل العناصر هتتمسح نهائيًا من الجهاز ومش هتقدر ترجعها.")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("إفراغ") { _, _ ->
                    thread {
                        val n = BinManager.empty(this)
                        runOnUiThread {
                            Toast.makeText(this, "اتمسحت $n عنصر نهائيًا", Toast.LENGTH_SHORT).show()
                            loadBin()
                        }
                    }
                }
                .show()
        }

        findViewById<ImageButton>(R.id.opRestore).setOnClickListener {
            val items = selectedEntries()
            thread {
                var n = 0
                for (e in items) if (BinManager.restore(this, e)) n++
                runOnUiThread {
                    Toast.makeText(this, "اتنسخ $n عنصر لمكانه الأصلي (النسخ في السلة لسه موجودة)", Toast.LENGTH_SHORT).show()
                    loadBin()
                }
            }
        }

        findViewById<ImageButton>(R.id.opDeleteForever).setOnClickListener {
            val items = selectedEntries()
            if (items.isEmpty()) return@setOnClickListener
            AlertDialog.Builder(this)
                .setTitle("مسح نهائي")
                .setMessage("هيتمسح ${items.size} عنصر من السلة نهائيًا، ومش هيرجع. متأكد؟")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("امسح نهائيًا") { _, _ ->
                    thread {
                        val n = BinManager.deletePermanent(this, items)
                        runOnUiThread {
                            Toast.makeText(this, "اتمسح $n عنصر نهائيًا", Toast.LENGTH_SHORT).show()
                            loadBin()
                        }
                    }
                }
                .show()
        }

        findViewById<ImageButton>(R.id.opCancelBin).setOnClickListener {
            adapter.clearSelection()
            updateBottomBar()
        }

        loadBin()
    }

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized) loadBin()
    }

    private fun selectedEntries(): List<BinEntry> =
        adapter.selected.sorted().mapNotNull { entries.getOrNull(it) }

    private fun loadBin() {
        thread {
            entries = BinManager.list(this)
            val images = entries.map {
                val f = it.file(this)
                ImageItem(0, f.absolutePath, it.name, it.size, it.deletedAt / 1000, 0, 0)
            }
            val total = entries.sumOf { it.size }
            runOnUiThread {
                adapter.clearSelection()
                adapter.images = images
                adapter.notifyDataSetChanged()
                recycler.visibility = if (images.isEmpty()) View.GONE else View.VISIBLE
                emptyView.visibility = if (images.isEmpty()) View.VISIBLE else View.GONE
                stats.text = "${entries.size} عنصر • ${MediaRepo.formatSize(total)}"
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
    }
}
