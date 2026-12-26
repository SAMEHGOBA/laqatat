package com.laqatat.gallery

import android.os.Bundle
import android.os.Environment
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import kotlin.concurrent.thread

/**
 * "Where are my photos?" - finds every folder on the phone carrying a .nomedia file and
 * shows it with a button to reveal it again.
 *
 * Nothing here deletes anything: revealing removes the .nomedia marker and re-scans the
 * folder, nothing else.
 */
class MissingActivity : BaseActivity() {

    data class HiddenFolder(val path: String, val images: Int, val bytes: Long)

    private lateinit var container: LinearLayout
    private lateinit var summary: TextView
    private lateinit var revealAll: Button
    private var found: List<HiddenFolder> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_missing)

        container = findViewById(R.id.missingList)
        summary = findViewById(R.id.missingSummary)
        revealAll = findViewById(R.id.btnRevealAll)

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        revealAll.setOnClickListener {
            if (found.isEmpty()) {
                Toast.makeText(this, "مفيش حاجة تتظهر", Toast.LENGTH_SHORT).show()
            } else {
                reveal(found.map { it.path })
            }
        }
        scan()
    }

    private fun scan() {
        summary.text = "بيدوّر على المجلدات المخفية…"
        container.removeAllViews()
        revealAll.visibility = View.GONE
        thread {
            val out = ArrayList<HiddenFolder>()
            var totalNomedia = 0
            val stack = ArrayDeque<File>()
            try {
                stack.add(Environment.getExternalStorageDirectory())
            } catch (e: Exception) {
                // no shared storage
            }
            while (stack.isNotEmpty()) {
                val dir = stack.removeLast()
                val files = try {
                    dir.listFiles()
                } catch (e: Exception) {
                    null
                } ?: continue
                var hasNomedia = false
                var images = 0
                var bytes = 0L
                for (f in files) {
                    try {
                        if (f.isDirectory) {
                            if (!f.name.startsWith(".")) stack.add(f)
                        } else if (f.name == ".nomedia") {
                            hasNomedia = true
                        } else if (MediaRepo.IMAGE_EXTENSIONS.contains(f.extension.lowercase())) {
                            images++
                            bytes += f.length()
                        }
                    } catch (e: Exception) {
                        // skip unreadable entries
                    }
                }
                if (hasNomedia) {
                    totalNomedia++
                    if (images > 0) out.add(HiddenFolder(dir.absolutePath, images, bytes))
                }
            }
            out.sortByDescending { it.images }
            runOnUiThread {
                found = out
                render(out, totalNomedia)
            }
        }
    }

    private fun render(list: List<HiddenFolder>, totalNomedia: Int) {
        container.removeAllViews()
        if (list.isEmpty()) {
            summary.text = if (totalNomedia == 0) {
                "مفيش أي مجلد مخفي بملف .nomedia على الموبايل — كل صورك ظاهرة."
            } else {
                "فيه $totalNomedia ملف .nomedia، بس مفيش مجلد فيهم فيه صور."
            }
            revealAll.visibility = View.GONE
            return
        }
        val photos = list.sumOf { it.images }
        summary.text = "لقيت ${list.size} مجلد مخفي فيه $photos صورة. الصور دي موجودة على الموبايل، " +
            "بس مخفية عن كل تطبيقات المعرض بملف .nomedia."
        revealAll.visibility = View.VISIBLE

        val known = Prefs.hiddenFolders(this) + Prefs.secureFolders(this)
        for (h in list) {
            container.addView(row(h, known.contains(h.path)))
        }
    }

    private fun row(h: HiddenFolder, appKnew: Boolean): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setBackgroundColor(0xFF1E1E1E.toInt())
        box.setPadding(dp(14), dp(12), dp(14), dp(12))
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.bottomMargin = dp(8)
        box.layoutParams = lp

        val title = TextView(this)
        title.text = File(h.path).name
        title.setTextColor(0xFFF5F5F5.toInt())
        title.textSize = 15f
        title.setTypeface(title.typeface, android.graphics.Typeface.BOLD)
        box.addView(title)

        val path = TextView(this)
        path.text = h.path
        path.setTextColor(0xFFB0B0B0.toInt())
        path.textSize = 11f
        box.addView(path)

        val details = TextView(this)
        details.text = "${h.images} صورة • ${MediaRepo.formatSize(h.bytes)} • " +
            if (appKnew) "التطبيق هو اللي خبّاه" else "التطبيق مش عارف إنه هو اللي خبّاه"
        details.setTextColor(0xFFFFC107.toInt())
        details.textSize = 12f
        box.addView(details)

        val btn = Button(this)
        btn.text = "إظهار المجلد"
        btn.setOnClickListener { reveal(listOf(h.path)) }
        box.addView(btn)
        return box
    }

    private fun reveal(paths: List<String>) {
        val set = paths.toSet()
        Toast.makeText(this, "بيظهر المجلدات…", Toast.LENGTH_SHORT).show()
        thread {
            MediaRepo.removeNomedia(set)
            for (p in set) MediaRepo.rescanFolder(this, p)
            val hidden = Prefs.hiddenFolders(this)
            hidden.removeAll(set)
            Prefs.setHiddenFolders(this, hidden)
            val secure = Prefs.secureFolders(this)
            secure.removeAll(set)
            Prefs.setSecureFolders(this, secure)
            MediaRepo.invalidateCache()
            runOnUiThread {
                Toast.makeText(this, "اتظهروا تاني — الصور مكانتش اتنقلت من مكانها", Toast.LENGTH_LONG).show()
                scan()
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
