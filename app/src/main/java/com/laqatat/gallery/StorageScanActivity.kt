package com.laqatat.gallery

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import kotlin.concurrent.thread

class StorageScanActivity : BaseActivity() {

    private lateinit var appStorageList: LinearLayout
    private lateinit var appStorageNote: TextView
    private lateinit var scanProgress: TextView
    private lateinit var scanAdapter: ScanAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_storage_scan)

        appStorageList = findViewById(R.id.appStorageList)
        appStorageNote = findViewById(R.id.appStorageNote)
        scanProgress = findViewById(R.id.scanProgress)

        findViewById<ImageButton>(R.id.btnStorageBack).setOnClickListener { finish() }

        scanAdapter = ScanAdapter(emptyList()) { fs -> showFolderOptions(fs) }
        val recycler = findViewById<RecyclerView>(R.id.scanRecycler)
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = scanAdapter

        findViewById<Button>(R.id.btnClearCache).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("مسح الكاش المؤقت")
                .setMessage("ده بيمسح نسخ المصغرات المؤقتة بس — مفيش أي صورة أصلية بتتمسح. ممكن المعرض يبطأ شوية أول مرة بعدها وهو بيبني المصغرات تاني.")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("امسح الكاش") { _, _ ->
                    thread {
                        MediaRepo.clearCaches(this)
                        runOnUiThread {
                            Toast.makeText(this, "اتمسح الكاش", Toast.LENGTH_SHORT).show()
                            loadAppStorage()
                        }
                    }
                }
                .show()
        }

        findViewById<Button>(R.id.btnStartScan).setOnClickListener { startDeepScan() }

        findViewById<Button>(R.id.btnSortRecovered).setOnClickListener { sortRecovered() }

        loadAppStorage()
    }

    private fun loadAppStorage() {
        thread {
            val stats = MediaRepo.appStorageReport(this)
            val total = stats.sumOf { it.size }
            runOnUiThread {
                appStorageList.removeAllViews()
                for (s in stats) {
                    val tv = TextView(this)
                    tv.text = "${s.label}: ${s.files} ملف — ${MediaRepo.formatSize(s.size)}"
                    tv.setTextColor(resources.getColor(R.color.text_secondary, theme))
                    tv.textSize = 12.5f
                    tv.setPadding(0, 6, 0, 6)
                    appStorageList.addView(tv)
                }
                appStorageNote.text =
                    "الإجمالي: ${MediaRepo.formatSize(total)}. مجلد «cache» (الكاش المؤقت) هو اللي بيكبر مع الاستخدام — المصغرات بتتخزن فيه، ومسحه آمن تمامًا. مجلدات «files» فيها سلة المحذوفات والخزنة القديمة بس."
            }
        }
    }

    private fun startDeepScan() {
        scanProgress.text = "جاري الفحص..."
        thread {
            val results = MediaRepo.deepScanImages(this) { current ->
                runOnUiThread { scanProgress.text = "بيفحص: $current" }
            }
            runOnUiThread {
                val hiddenCount = results.count { it.hasNomedia || it.hiddenByApp || !it.inMediaStore }
                scanProgress.text =
                    "اتلاقت ${results.sumOf { it.count }} صورة في ${results.size} مجلد" +
                        if (hiddenCount > 0) " — منهم $hiddenCount مجلد مخفي أو مش ظاهر للنظام 👇" else ""
                scanAdapter.items = results
                scanAdapter.notifyDataSetChanged()
            }
        }
    }

    private fun sortRecovered() {
        val root = RecoveredSorter.recoveredRoot()
        val count = RecoveredSorter.countMedia(root)
        if (!root.exists() || count == 0) {
            Toast.makeText(this, "مفيش صور أو فيديو في Pictures/Recovered", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("ترتيب المسترجع")
            .setMessage(
                "هيتنسخ $count ملف جوه Pictures/Recovered في فولدرات مرتبة حسب النوع (سكرين شوت / واتساب / كاميرا / فيديو / أخرى) وبعدين حسب شهر الالتقاط من بيانات الصورة.\n\n" +
                    "نسخ فقط: مفيش أي ملف أصلي بيتحرك أو بيتمسح أو بيتحط فوقه حاجة، وكل نسخة بتتأكد بالهاش وبفتحها. هتحتاج مساحة إضافية قد حجم الصور مؤقتًا — بعد ما تتأكد تقدر تمسح النسخ القديمة بنفسك."
            )
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("انسخ ورتب") { _, _ ->
                val pd = android.app.ProgressDialog(this)
                pd.setTitle("جاري الترتيب... متقفلش التطبيق")
                pd.setProgressStyle(android.app.ProgressDialog.STYLE_HORIZONTAL)
                pd.max = count
                pd.setCancelable(false)
                pd.setCanceledOnTouchOutside(false)
                pd.show()
                thread {
                    val res = RecoveredSorter.sort(this, root) { done, total ->
                        runOnUiThread { pd.progress = done; pd.max = total }
                    }
                    runOnUiThread {
                        pd.dismiss()
                        val breakdown = res.byCategory.entries.joinToString("\n") { "• ${it.key}: ${it.value}" }
                        AlertDialog.Builder(this)
                            .setTitle("خلص الترتيب")
                            .setMessage(
                                "اتنسخ واترتب ${res.moved} ملف" +
                                    (if (res.skippedSorted > 0) " (${res.skippedSorted} كانوا موجودين بنفس المحتوى أصلًا)" else "") +
                                    (if (res.failed > 0) " — فشل ${res.failed} (الأصول سليمة ومكانها)" else "") +
                                    "\n\n$breakdown\n\nالمكان: ${root.absolutePath}\n\nالأصول لسه مكانها — امسحها بنفسك بعد ما تتأكد."
                            )
                            .setPositiveButton("تمام", null)
                            .show()
                    }
                }
            }
            .show()
    }

    private fun showFolderOptions(fs: MediaRepo.FolderScan) {
        val flags = ArrayList<String>()
        if (fs.hasNomedia) flags.add("مخفي بملف .nomedia")
        if (fs.hiddenByApp) flags.add("مخفي من العرض الرئيسي للتطبيق")
        if (fs.securedByApp) flags.add("محمي بالرقم السري")
        if (!fs.inMediaStore) flags.add("مش ظاهر في مكتبة وسائط النظام")

        val msg = StringBuilder()
        msg.append("${fs.count} صورة — ${MediaRepo.formatSize(fs.size)}\n")
        msg.append(fs.path)
        if (flags.isNotEmpty()) msg.append("\n\nالحالة: ${flags.joinToString("، ")}")
        if (fs.securedByApp) msg.append("\n\nالمجلد ده محمي بالرقم السري: إلغاء حمايته من القسم الخاص > إلغاء حماية.")

        val needsReveal = fs.hasNomedia || fs.hiddenByApp || !fs.inMediaStore
        val builder = AlertDialog.Builder(this)
            .setTitle(File(fs.path).name)
            .setMessage(msg.toString())
            .setNegativeButton("قفل", null)
            .setNeutralButton("فتح المجلد") { _, _ ->
                val i = Intent(this, AlbumActivity::class.java)
                i.putExtra(AlbumActivity.EXTRA_FOLDER, fs.path)
                i.putExtra(AlbumActivity.EXTRA_NAME, File(fs.path).name)
                i.putExtra(AlbumActivity.EXTRA_FILESYSTEM, true)
                startActivity(i)
            }
        if (needsReveal && !fs.securedByApp) {
            builder.setPositiveButton("إظهار المجلد") { _, _ ->
                thread {
                    MediaRepo.revealFolder(this, fs.path)
                    runOnUiThread {
                        fs.hasNomedia = false
                        fs.hiddenByApp = false
                        fs.inMediaStore = true
                        scanAdapter.notifyDataSetChanged()
                        Toast.makeText(
                            this,
                            "اتظهر «${File(fs.path).name}» — صوره بقت ظاهرة لكل التطبيقات",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
        builder.show()
    }

    inner class ScanAdapter(
        var items: List<MediaRepo.FolderScan>,
        val onClick: (MediaRepo.FolderScan) -> Unit
    ) : RecyclerView.Adapter<ScanAdapter.VH>() {

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val name: TextView = v.findViewById(R.id.folderName)
            val path: TextView = v.findViewById(R.id.folderPath)
            val info: TextView = v.findViewById(R.id.folderInfo)
            val flags: TextView = v.findViewById(R.id.folderFlags)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_folder_scan, parent, false)
            return VH(v)
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(h: VH, position: Int) {
            val fs = items[position]
            h.name.text = File(fs.path).name
            h.path.text = fs.path
            h.info.text = "${fs.count} صورة — ${MediaRepo.formatSize(fs.size)}"
            val flags = ArrayList<String>()
            if (fs.hasNomedia) flags.add("مخفي بـ .nomedia")
            if (fs.hiddenByApp) flags.add("مخفي من التطبيق")
            if (fs.securedByApp) flags.add("محمي بالرقم السري")
            if (!fs.inMediaStore) flags.add("مش ظاهر للنظام")
            if (flags.isEmpty()) {
                h.flags.visibility = View.GONE
            } else {
                h.flags.visibility = View.VISIBLE
                h.flags.text = "⚠️ ${flags.joinToString(" • ")} — دوس للإظهار"
            }
            h.itemView.setOnClickListener { onClick(fs) }
        }
    }
}
