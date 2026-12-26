package com.laqatat.gallery

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import kotlin.concurrent.thread

/**
 * Reads every file inside the app's private storage and copies whatever can be
 * recovered into Pictures/Recovered. Copy-only: nothing in the app's storage is
 * deleted, moved or modified here.
 */
class RecoveryActivity : BaseActivity() {

    private lateinit var summaryView: TextView
    private lateinit var progressView: TextView
    private lateinit var scanBtn: Button
    private lateinit var exportBtn: Button
    private lateinit var cacheCheck: CheckBox
    private lateinit var adapter: FileAdapter

    private var entries: List<RecoveryEngine.Entry> = emptyList()
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_recovery)

        summaryView = findViewById(R.id.recoverySummary)
        progressView = findViewById(R.id.recoveryProgress)
        scanBtn = findViewById(R.id.btnRecoveryScan)
        exportBtn = findViewById(R.id.btnRecoveryExport)
        cacheCheck = findViewById(R.id.chkRecoveryCache)

        findViewById<ImageButton>(R.id.btnRecoveryBack).setOnClickListener { finish() }

        adapter = FileAdapter()
        val list = findViewById<RecyclerView>(R.id.recoveryList)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        scanBtn.setOnClickListener { startScan() }
        exportBtn.setOnClickListener { confirmExport() }

        findViewById<Button>(R.id.btnRecoveryOpen).setOnClickListener {
            val root = RecoveryEngine.destRoot()
            if (!root.exists()) {
                Toast.makeText(this, "مفيش مجلد استعادة لسه — دوس «استعادة الكل» الأول", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val i = Intent(this, AlbumActivity::class.java)
            i.putExtra(AlbumActivity.EXTRA_FOLDER, root.absolutePath)
            i.putExtra(AlbumActivity.EXTRA_NAME, "Recovered")
            i.putExtra(AlbumActivity.EXTRA_FILESYSTEM, true)
            startActivity(i)
        }

        summaryView.text = "لسه ما اتعملش فحص. دوس «فحص تخزين التطبيق»."
        exportBtn.isEnabled = false
        startScan()
    }

    private fun startScan() {
        if (busy) return
        busy = true
        scanBtn.isEnabled = false
        exportBtn.isEnabled = false
        progressView.text = "بيلف على ملفات التطبيق..."
        val includeCache = cacheCheck.isChecked
        thread {
            val found = RecoveryEngine.scan(this, includeCache) { rel ->
                runOnUiThread { progressView.text = "بيفحص: $rel" }
            }
            val s = RecoveryEngine.summarize(found)
            runOnUiThread {
                entries = found
                adapter.items = found
                adapter.notifyDataSetChanged()
                summaryView.text = buildSummary(s, null)
                progressView.text = "خلص الفحص."
                busy = false
                scanBtn.isEnabled = true
                exportBtn.isEnabled = found.any { it.size > 0 }
            }
        }
    }

    private fun confirmExport() {
        if (busy) return
        if (entries.isEmpty()) {
            Toast.makeText(this, "اعمل فحص الأول", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("استعادة الملفات")
            .setMessage(
                "هيتم نسخ كل اللي ينفع استرجاعه إلى:\nPictures/Recovered\n\n" +
                    "الملفات المشفرة هيتجرب فك تشفيرها بمفتاح التطبيق. " +
                    "مفيش أي ملف جوه التطبيق هيتمسح أو يتغير — نسخ بس."
            )
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("ابدأ الاستعادة") { _, _ -> startExport() }
            .show()
    }

    private fun startExport() {
        busy = true
        exportBtn.isEnabled = false
        scanBtn.isEnabled = false
        progressView.text = "بيستعيد..."
        val snapshot = entries
        thread {
            var last = 0L
            val s = RecoveryEngine.export(
                this,
                snapshot,
                onProgress = { msg ->
                    val now = System.currentTimeMillis()
                    if (now - last > 400) {
                        last = now
                        runOnUiThread { progressView.text = msg }
                    }
                },
                onEntryDone = { e ->
                    runOnUiThread { adapter.notifyDataSetChanged() }
                }
            )
            val base = RecoveryEngine.summarize(snapshot)
            runOnUiThread {
                summaryView.text = buildSummary(base, s)
                progressView.text = if (s.exportedFiles > 0)
                    "خلصت. الملفات المستعادة في Pictures/Recovered"
                else
                    "خلصت — مفيش ملف اتصدّر. شوف السبب في القايمة تحت."
                busy = false
                scanBtn.isEnabled = true
                exportBtn.isEnabled = true
                adapter.notifyDataSetChanged()
            }
        }
    }

    private fun buildSummary(base: RecoveryEngine.Summary, result: RecoveryEngine.Summary?): String {
        val sb = StringBuilder()
        sb.append("اتفحص: ${base.scannedFiles} ملف — ${MediaRepo.formatSize(base.scannedBytes)}\n")
        if (base.vaultFiles > 0)
            sb.append("خزنة مشفرة: ${base.vaultFiles} ملف — ${MediaRepo.formatSize(base.vaultBytes)}\n")
        if (base.binFiles > 0)
            sb.append("سلة المحذوفات: ${base.binFiles} ملف — ${MediaRepo.formatSize(base.binBytes)}\n")
        if (base.cacheFiles > 0)
            sb.append("كاش: ${base.cacheFiles} ملف — ${MediaRepo.formatSize(base.cacheBytes)}\n")
        sb.append("قابل للاستعادة: ${base.candidates} ملف — ${MediaRepo.formatSize(base.candidateBytes)}")
        if (result != null) {
            sb.append("\n\nاتصدّر: ${result.exportedFiles} ملف — ${MediaRepo.formatSize(result.exportedBytes)}")
            sb.append("\nمنهم بفك تشفير: ${result.decryptedFiles} — ملفات عادية: ${result.plainFiles}")
            sb.append("\nصور: ${result.images} — فيديو: ${result.videos} — ملفات تانية: ${result.others}")
            if (result.failedFiles > 0)
                sb.append("\nفشل: ${result.failedFiles} ملف — ${MediaRepo.formatSize(result.failedBytes)} (المصدر زي ما هو)")
        }
        return sb.toString()
    }

    inner class FileAdapter : RecyclerView.Adapter<FileAdapter.VH>() {
        var items: List<RecoveryEngine.Entry> = emptyList()

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val name: TextView = v.findViewById(R.id.recName)
            val path: TextView = v.findViewById(R.id.recPath)
            val meta: TextView = v.findViewById(R.id.recMeta)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_recovery_file, parent, false)
            return VH(v)
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(h: VH, position: Int) {
            val e = items[position]
            h.name.text = e.file.name
            h.path.text = e.rel
            val kind = when {
                e.media == "image" -> "صورة"
                e.media == "video" -> "فيديو"
                e.media == "doc" -> "ملف"
                else -> e.kind.label
            }
            h.meta.text = "$kind — ${MediaRepo.formatSize(e.size)}\n${e.status}"
        }
    }
}
