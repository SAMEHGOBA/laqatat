package com.laqatat.gallery

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.webkit.MimeTypeMap
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import kotlin.concurrent.thread

class SecureActivity : BaseActivity() {

    private lateinit var recycler: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var foldersLabel: TextView
    private lateinit var adapter: ImagesAdapter
    private lateinit var vaultRecycler: RecyclerView
    private lateinit var vaultLegacyLabel: TextView
    private lateinit var vaultAdapter: VaultAdapter
    private lateinit var bottomBar: View

    private var unlocked = false
    private var wasStopped = false
    private var pinDialogShowing = false
    private var skipRelockOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_secure)

        VaultManager.clearCache(this)

        recycler = findViewById(R.id.secureRecycler)
        emptyView = findViewById(R.id.secureEmpty)
        foldersLabel = findViewById(R.id.secureFoldersLabel)
        vaultRecycler = findViewById(R.id.vaultRecycler)
        vaultLegacyLabel = findViewById(R.id.vaultLegacyLabel)
        bottomBar = findViewById(R.id.secureBottomBar)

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

        vaultAdapter = VaultAdapter(emptyList(),
            onClick = { e -> openVaultEntry(e) },
            onLongClick = { e -> showVaultOptions(e) }
        )
        vaultRecycler.layoutManager = LinearLayoutManager(this)
        vaultRecycler.adapter = vaultAdapter

        findViewById<ImageButton>(R.id.btnSecureBack).setOnClickListener { finish() }

        findViewById<Button>(R.id.btnRecovery).setOnClickListener {
            startActivity(Intent(this, RecoveryActivity::class.java))
        }

        findViewById<Button>(R.id.btnChooseSecure).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("إضافة مجلدات للقسم الخاص")
                .setItems(arrayOf("من ألبومات الصور", "تصفح كل التخزين")) { _, which ->
                    if (which == 0) {
                        FolderPickerDialog.show(
                            this, "اختار مجلدات القسم الخاص",
                            multi = true, prechecked = Prefs.secureFolders(this),
                            allowNewFolder = false
                        ) { chosen ->
                            Prefs.setSecureFolders(this, chosen)
                            loadSecure()
                        }
                    } else {
                        skipRelockOnce = true
                        val i = Intent(this, VaultPickerActivity::class.java)
                        i.putExtra("mode", "pick_secure")
                        startActivity(i)
                    }
                }
                .show()
        }

        findViewById<Button>(R.id.btnManageSecure).setOnClickListener {
            showManageSecureFolders()
        }

        findViewById<Button>(R.id.btnRestoreAllVault).setOnClickListener {
            restoreAllVault()
        }

        findViewById<Button>(R.id.btnPurgeVault).setOnClickListener {
            purgeVault()
        }

        findViewById<ImageButton>(R.id.opDelete).setOnClickListener { deleteSelected() }
        findViewById<ImageButton>(R.id.opMove).setOnClickListener { moveOrCopySelected(true) }
        findViewById<ImageButton>(R.id.opCopy).setOnClickListener { moveOrCopySelected(false) }
        findViewById<ImageButton>(R.id.opShare).setOnClickListener { shareSelected() }
        findViewById<ImageButton>(R.id.opCancel).setOnClickListener {
            adapter.clearSelection()
            updateBottomBar()
        }

        gateWithPin()
    }

    override fun onResume() {
        super.onResume()
        if (wasStopped) {
            wasStopped = false
            relock()
            gateWithPin()
        } else if (unlocked) {
            loadSecure()
        }
    }

    override fun onStop() {
        super.onStop()
        if (unlocked && !skipRelockOnce) wasStopped = true
        skipRelockOnce = false
    }

    private fun relock() {
        unlocked = false
        findViewById<View>(R.id.secureContent).visibility = View.GONE
        adapter.clearSelection()
        adapter.images = emptyList()
        adapter.notifyDataSetChanged()
        vaultAdapter.entries = emptyList()
        vaultAdapter.notifyDataSetChanged()
    }

    private fun gateWithPin() {
        if (pinDialogShowing) return
        if (!Prefs.hasPin(this)) showCreatePin() else showEnterPin()
    }

    private fun pinField(hint: String): EditText {
        val e = EditText(this)
        e.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        e.hint = hint
        val pad = (24 * resources.displayMetrics.density).toInt()
        e.setPadding(pad, pad / 2, pad, pad / 2)
        return e
    }

    private fun showCreatePin() {
        pinDialogShowing = true
        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        val p1 = pinField("رقم سري جديد")
        val p2 = pinField("تأكيد الرقم السري")
        layout.addView(p1)
        layout.addView(p2)
        AlertDialog.Builder(this)
            .setTitle("أنشئ رقم سري للقسم الخاص")
            .setView(layout)
            .setCancelable(false)
            .setNegativeButton("إلغاء") { _, _ -> finish() }
            .setPositiveButton("حفظ", null)
            .show()
            .also { d ->
                d.setOnDismissListener { pinDialogShowing = false }
                d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val a = p1.text.toString()
                    val b = p2.text.toString()
                    if (a.length < 4) {
                        p1.error = "٤ أرقام على الأقل"
                    } else if (a != b) {
                        p2.error = "الرقمين مش متطابقين"
                    } else {
                        Prefs.setPin(this, a)
                        d.dismiss()
                        unlock()
                    }
                }
            }
    }

    private fun showEnterPin() {
        pinDialogShowing = true
        val p = pinField("الرقم السري")
        AlertDialog.Builder(this)
            .setTitle("ادخل الرقم السري")
            .setView(p)
            .setCancelable(false)
            .setNegativeButton("إلغاء") { _, _ -> finish() }
            .setPositiveButton("فتح", null)
            .show()
            .also { d ->
                d.setOnDismissListener { pinDialogShowing = false }
                d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    if (Prefs.checkPin(this, p.text.toString())) {
                        d.dismiss()
                        unlock()
                    } else {
                        p.error = "رقم غلط"
                    }
                }
            }
    }

    private fun unlock() {
        unlocked = true
        findViewById<View>(R.id.secureContent).visibility = View.VISIBLE
        loadSecure()
    }

    /** Unprotect chosen folders: removes the protection flag and the .nomedia
     *  marker, then re-scans so the photos show in every gallery app again.
     *  Photos themselves are never moved or deleted - they never left their
     *  original location in the first place. */
    private fun showManageSecureFolders() {
        val folders = Prefs.secureFolders(this).sorted()
        if (folders.isEmpty()) {
            Toast.makeText(this, "مفيش مجلدات محمية حاليًا", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = folders.map { f -> File(f).name + "  •  " + f }.toTypedArray()
        val checked = BooleanArray(folders.size)
        val d = AlertDialog.Builder(this)
            .setTitle("إلغاء حماية مجلدات")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setNegativeButton("رجوع", null)
            .setNeutralButton("تحديد الكل", null)
            .setPositiveButton("إلغاء حماية المختارة", null)
            .create()
        d.show()
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val target = !checked.all { it }
            for (i in folders.indices) {
                checked[i] = target
                d.listView.setItemChecked(i, target)
            }
        }
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val toRemove = folders.filterIndexed { i, _ -> checked[i] }
            d.dismiss()
            if (toRemove.isNotEmpty()) unprotectFolders(toRemove)
        }
    }

    private fun unprotectFolders(toRemove: List<String>) {
        thread {
            val current = Prefs.secureFolders(this)
            current.removeAll(toRemove.toSet())
            Prefs.setSecureFolders(this, current)
            MediaRepo.removeNomedia(toRemove.toSet())
            for (f in toRemove) MediaRepo.rescanFolder(this, f)
            MediaRepo.invalidateCache()
            runOnUiThread {
                Toast.makeText(
                    this,
                    "اتلغت حماية ${toRemove.size} مجلد — صورك مكانتش اتنقلت من مكانها أصلًا، وهتظهر تاني في كل التطبيقات",
                    Toast.LENGTH_LONG
                ).show()
                loadSecure()
            }
        }
    }

    /** Blobs exist but the index with their original paths is missing:
     *  look for an index.json backup exported into Pictures/Recovered and
     *  offer to reinstall it, which re-enables exact original-path restore. */
    private fun offerIndexReinstall(blobs: Int) {
        thread {
            val backups = VaultManager.findIndexBackups()
            runOnUiThread {
                if (backups.isEmpty()) {
                    AlertDialog.Builder(this)
                        .setTitle("سجل الأماكن الأصلية مفقود")
                        .setMessage(
                            "موجود $blobs ملف مشفر لكن سجل أماكنهم الأصلية مش موجود، فمفيش طريقة نعرف بيها كل ملف كان فين بالظبط.\n\n" +
                                "لو عملت استعادة من شاشة الاستعادة، الصور موجودة في Pictures/Recovered — استخدم «ترتيب المسترجع» من الإعدادات > تقرير التخزين، وهيترتبوا في فولدرات حسب النوع والشهر."
                        )
                        .setPositiveButton("تمام", null)
                        .show()
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("اتلقى سجل الخزنة")
                        .setMessage(
                            "اتلقى سجل بأماكن الملفات الأصلية في:\n${backups[0].absolutePath}\n\n" +
                                "نرجعه للتطبيق ونسترجع كل ملف لمكانه الأصلي بالظبط؟"
                        )
                        .setNegativeButton("إلغاء", null)
                        .setPositiveButton("رجع السجل واسترجع") { _, _ ->
                            thread {
                                val ok = VaultManager.reinstallIndex(this, backups[0])
                                runOnUiThread {
                                    if (ok) {
                                        Toast.makeText(
                                            this,
                                            "اترجع السجل — جاري تجهيز الاسترجاع",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        loadSecure()
                                        restoreAllVault()
                                    } else {
                                        Toast.makeText(
                                            this,
                                            "السجل ده مش مطابق للملفات الموجودة",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            }
                        }
                        .show()
                }
            }
        }
    }

    private fun loadSecure() {
        thread {
            val images = MediaRepo.secureImages(this)
            val folders = Prefs.secureFolders(this)
            val entries = VaultManager.list(this)
            val vaultSize = VaultManager.totalSize(this)
            val blobCount = VaultManager.blobCount(this)
            val binCount = BinManager.list(this).size
            val binSize = BinManager.totalSize(this)
            runOnUiThread {
                adapter.images = images
                adapter.notifyDataSetChanged()
                recycler.visibility = if (images.isEmpty()) View.GONE else View.VISIBLE
                emptyView.visibility = if (images.isEmpty()) View.VISIBLE else View.GONE
                foldersLabel.text = "المجلدات المختارة: ${folders.size}"
                val storageInfo = findViewById<TextView>(R.id.secureStorageInfo)
                storageInfo.text = "اللي جوه تخزين التطبيق نفسه: خزنة مشفرة ${entries.size} ملف (${MediaRepo.formatSize(vaultSize)}) • سلة المحذوفات $binCount ملف (${MediaRepo.formatSize(binSize)}). صور المجلدات المحمية مش هنا — هي في مكانها الأصلي على التخزين."
                storageInfo.visibility = View.VISIBLE
                vaultAdapter.entries = entries
                vaultAdapter.notifyDataSetChanged()
                val hasLegacy = entries.isNotEmpty()
                val hasOrphanBlobs = !hasLegacy && blobCount > 0
                findViewById<View>(R.id.vaultLegacyRow).visibility =
                    if (hasLegacy || hasOrphanBlobs) View.VISIBLE else View.GONE
                vaultLegacyLabel.text = when {
                    hasLegacy ->
                        "عناصر مشفرة من النسخة القديمة: ${entries.size} ملف (${MediaRepo.formatSize(vaultSize)}) — دوس مطولًا على أي عنصر لاسترجاعه لوحده، أو «استرجاع الكل»."
                    else ->
                        "فيه $blobCount ملف مشفر من النسخة القديمة لكن سجل أماكنهم مفقود — دوس «استرجاع الكل» وندور على السجل."
                }
                vaultRecycler.visibility = if (hasLegacy) View.VISIBLE else View.GONE
                updateBottomBar()
            }
        }
    }

    /** Explicit, separate manual action: deletes the encrypted copies only
     *  after the user confirms. The restore flow never calls this. */
    private fun purgeVault() {
        val blobs = VaultManager.blobCount(this)
        if (blobs == 0) {
            Toast.makeText(this, "مفيش نسخ مشفرة", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("مسح النسخ المشفرة نهائيًا")
            .setMessage(
                "ده هيمسح $blobs ملف مشفر من تخزين التطبيق نهائيًا، ومش هتقدر ترجعهم بعدها.\n\n" +
                    "متعمل الخطوة دي إلا بعد ما تتأكد إن كل صورك رجعت وسليمة في أماكنها أو في Pictures/Recovered."
            )
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("امسح نهائيًا") { _, _ ->
                thread {
                    val n = VaultManager.purgeAll(this)
                    runOnUiThread {
                        Toast.makeText(this, "اتمسحت $n نسخة مشفرة نهائيًا", Toast.LENGTH_LONG).show()
                        loadSecure()
                    }
                }
            }
            .show()
    }

    private fun restoreAllVault() {
        val entries = VaultManager.list(this)
        if (entries.isEmpty()) {
            val blobs = VaultManager.blobCount(this)
            if (blobs > 0) offerIndexReinstall(blobs)
            else Toast.makeText(this, "مفيش عناصر في الخزنة", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("استرجاع كل عناصر الخزنة")
            .setMessage(
                "هيتم فك تشفير ${entries.size} ملف ونسخهم لأماكنهم الأصلية (${MediaRepo.formatSize(VaultManager.totalSize(this))}).\n\n" +
                    "ضمانات الأمان: النسخ المشفرة مبتتمسحش أبدًا من العملية دي، ومفيش ملف موجود هيتحط فوقه — لو نفس الملف موجود بنفس المحتوى بيتخطى، ولو الاسم موجود بمحتوى مختلف بيترجع برقم جنب الاسم. كل نسخة بتتأكد بالهاش وبفتحها قبل ما تتحسب. المسح النهائي للنسخ المشفرة قرار منفصل بتاخده بنفسك بعد ما تتأكد."
            )
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("استرجاع الكل") { _, _ ->
                val pd = android.app.ProgressDialog(this)
                pd.setTitle("جاري الاسترجاع... متقفلش التطبيق")
                pd.setProgressStyle(android.app.ProgressDialog.STYLE_HORIZONTAL)
                pd.max = entries.size
                pd.setCancelable(false)
                pd.setCanceledOnTouchOutside(false)
                pd.show()
                thread {
                    var restored = 0
                    var already = 0
                    var failed = 0
                    entries.forEachIndexed { i, e ->
                        runOnUiThread { pd.progress = i + 1; pd.setMessage(e.name) }
                        when (VaultManager.restore(this, e)) {
                            VaultManager.RestoreResult.RESTORED -> restored++
                            VaultManager.RestoreResult.ALREADY_THERE -> already++
                            VaultManager.RestoreResult.FAILED -> failed++
                        }
                    }
                    val f = failed
                    runOnUiThread {
                        pd.dismiss()
                        AlertDialog.Builder(this)
                            .setTitle("خلص الاسترجاع")
                            .setMessage(
                                "اتنسخ $restored ملف لمكانه الأصلي" +
                                    (if (already > 0) "، و$already كانوا موجودين أصلًا بنفس المحتوى" else "") +
                                    (if (f > 0) "، وفشل $f (النسخ المشفرة بتاعتهم سليمة وموجودة)" else "") +
                                    ".\n\nالنسخ المشفرة (${MediaRepo.formatSize(VaultManager.totalSize(this))}) لسه محفوظة وسليمة — بعد ما تتأكد إن كل حاجة رجعت، تقدر تمسحها بنفسك من زرار «مسح النسخ المشفرة»."
                            )
                            .setPositiveButton("تمام", null)
                            .show()
                        loadSecure()
                    }
                }
            }
            .show()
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

    private fun deleteSelected() {
        val items = adapter.selectedItems()
        thread {
            val n = BinManager.moveToBin(this, items.map { it.path })
            runOnUiThread {
                Toast.makeText(this, "اتنقلت $n صورة لسلة المحذوفات", Toast.LENGTH_SHORT).show()
                loadSecure()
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
                    loadSecure()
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

    private fun openVaultEntry(e: VaultEntry) {
        Toast.makeText(this, "جاري فك التشفير...", Toast.LENGTH_SHORT).show()
        thread {
            try {
                val f = VaultManager.decryptToCache(this, e)
                runOnUiThread {
                    if (e.isImage) {
                        ViewerData.paths = listOf(f.absolutePath)
                        val i = Intent(this, ViewerActivity::class.java)
                        i.putExtra(ViewerActivity.EXTRA_INDEX, 0)
                        i.putExtra(ViewerActivity.EXTRA_READONLY, true)
                        startActivity(i)
                    } else {
                        openExternal(f)
                    }
                }
            } catch (ex: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "مش قادر أفتح الملف", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun openExternal(f: File) {
        try {
            val ext = f.extension.lowercase()
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
            val uri: Uri = FileProvider.getUriForFile(
                this, "com.laqatat.gallery.fileprovider", f
            )
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(uri, mime)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, "فتح بواسطة"))
        } catch (ex: Exception) {
            Toast.makeText(this, "مفيش تطبيق يقدر يفتح الملف ده", Toast.LENGTH_SHORT).show()
        }
    }

    /** Deleting a vault entry destroys the encrypted copy. When the original is not on the
     *  phone this is the only copy left, so the dialog says that before anything is deleted. */
    private fun confirmVaultDelete(e: VaultEntry) {
        if (!File(e.originalPath).exists()) {
            // The encrypted blob is the only copy left. The app does not delete a photo that
            // exists nowhere else: it refuses, says why, and offers to restore it first.
            AlertDialog.Builder(this)
                .setTitle("مش هينفع أمسحه")
                .setMessage(
                    "«${e.name}» مش موجود في مكانه الأصلي على الموبايل، فالنسخة المشفرة دي هي النسخة " +
                        "الوحيدة اللي فاضلة. التطبيق مش هيمسحها وهو مش قادر يتأكد إن فيه نسخة تانية.\n\n" +
                        "لو عايز تسيبها، مفيش حاجة هتحصل. ولو عايز تستغنى عنها، استرجعها الأول لمكانها " +
                        "وبعدها امسحها من مكانها."
                )
                .setNegativeButton("سيبها", null)
                .setPositiveButton("استرجعها") { _, _ ->
                    thread {
                        val r = VaultManager.restore(this, e)
                        runOnUiThread {
                            Toast.makeText(
                                this,
                                when (r) {
                                    VaultManager.RestoreResult.RESTORED -> "اترجعت لمكانها الأصلي — دلوقتي تقدر تمسحها من مكانها لو عايز"
                                    VaultManager.RestoreResult.ALREADY_THERE -> "موجودة أصلًا في مكانها بنفس المحتوى"
                                    VaultManager.RestoreResult.FAILED -> "مش قادر أرجعه — النسخة المشفرة سليمة وموجودة"
                                },
                                Toast.LENGTH_LONG
                            ).show()
                            loadSecure()
                        }
                    }
                }
                .show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("مسح نهائي من الخزنة")
            .setMessage(
                "هيتمسح «${e.name}» من الخزنة نهائيًا ومش هيرجع.\n\n" +
                    "النسخة الأصلية موجودة على الموبايل هنا:\n${e.originalPath}"
            )
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("امسح") { _, _ ->
                VaultManager.delete(this, e)
                Toast.makeText(this, "اتمسح نهائيًا", Toast.LENGTH_SHORT).show()
                loadSecure()
            }
            .show()
    }

    private fun showVaultOptions(e: VaultEntry) {
        val options = arrayOf("استرجاع لمكانه الأصلي", "مسح نهائي")
        AlertDialog.Builder(this)
            .setTitle(e.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> thread {
                        val r = VaultManager.restore(this, e)
                        runOnUiThread {
                            Toast.makeText(
                                this,
                                when (r) {
                                    VaultManager.RestoreResult.RESTORED ->
                                        "اتنسخ لمكانه الأصلي (النسخة المشفرة لسه محفوظة)"
                                    VaultManager.RestoreResult.ALREADY_THERE ->
                                        "موجود أصلًا في مكانه بنفس المحتوى"
                                    VaultManager.RestoreResult.FAILED ->
                                        "مش قادر أرجعه — النسخة المشفرة سليمة وموجودة"
                                },
                                Toast.LENGTH_SHORT
                            ).show()
                            loadSecure()
                        }
                    }
                    1 -> confirmVaultDelete(e)
                }
            }
            .show()
    }
}
