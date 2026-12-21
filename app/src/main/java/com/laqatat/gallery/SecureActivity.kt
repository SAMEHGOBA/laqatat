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
    private lateinit var nomediaSwitch: Switch
    private lateinit var adapter: ImagesAdapter
    private lateinit var vaultRecycler: RecyclerView
    private lateinit var vaultLegacyLabel: TextView
    private lateinit var vaultAdapter: VaultAdapter
    private lateinit var bottomBar: View

    private var unlocked = false
    private var wasStopped = false
    private var pinDialogShowing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_secure)

        VaultManager.clearCache(this)

        recycler = findViewById(R.id.secureRecycler)
        emptyView = findViewById(R.id.secureEmpty)
        foldersLabel = findViewById(R.id.secureFoldersLabel)
        nomediaSwitch = findViewById(R.id.nomediaSwitch)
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

        findViewById<Button>(R.id.btnChooseSecure).setOnClickListener {
            FolderPickerDialog.show(
                this, "اختار مجلدات القسم الخاص",
                multi = true, prechecked = Prefs.secureFolders(this),
                allowNewFolder = false
            ) { chosen ->
                Prefs.setSecureFolders(this, chosen)
                if (Prefs.nomediaEnabled(this)) MediaRepo.applyNomedia(chosen, true)
                loadSecure()
            }
        }

        nomediaSwitch.isChecked = Prefs.nomediaEnabled(this)
        nomediaSwitch.setOnCheckedChangeListener { _, isChecked ->
            Prefs.setNomediaEnabled(this, isChecked)
            MediaRepo.applyNomedia(Prefs.secureFolders(this), isChecked)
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
        if (unlocked) wasStopped = true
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

    private fun loadSecure() {
        thread {
            val images = MediaRepo.secureImages(this)
            val folders = Prefs.secureFolders(this)
            val entries = VaultManager.list(this)
            runOnUiThread {
                adapter.images = images
                adapter.notifyDataSetChanged()
                recycler.visibility = if (images.isEmpty()) View.GONE else View.VISIBLE
                emptyView.visibility = if (images.isEmpty()) View.VISIBLE else View.GONE
                foldersLabel.text = "المجلدات المختارة: ${folders.size}"
                vaultAdapter.entries = entries
                vaultAdapter.notifyDataSetChanged()
                val hasLegacy = entries.isNotEmpty()
                vaultLegacyLabel.visibility = if (hasLegacy) View.VISIBLE else View.GONE
                vaultRecycler.visibility = if (hasLegacy) View.VISIBLE else View.GONE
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

    private fun showVaultOptions(e: VaultEntry) {
        val options = arrayOf("استرجاع لمكانه الأصلي", "مسح نهائي")
        AlertDialog.Builder(this)
            .setTitle(e.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> thread {
                        val ok = VaultManager.restore(this, e)
                        runOnUiThread {
                            Toast.makeText(
                                this,
                                if (ok) "اترجع لمكانه الأصلي" else "مش قادر أرجعه",
                                Toast.LENGTH_SHORT
                            ).show()
                            loadSecure()
                        }
                    }
                    1 -> {
                        VaultManager.delete(this, e)
                        Toast.makeText(this, "اتمسح نهائيًا", Toast.LENGTH_SHORT).show()
                        loadSecure()
                    }
                }
            }
            .show()
    }
}
