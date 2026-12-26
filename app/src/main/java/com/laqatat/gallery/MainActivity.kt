package com.laqatat.gallery

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import kotlin.concurrent.thread

class MainActivity : BaseActivity() {

    private lateinit var recycler: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var permissionBox: View
    private lateinit var adapter: AlbumsAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        recycler = findViewById(R.id.albumsRecycler)
        emptyView = findViewById(R.id.albumsEmpty)
        permissionBox = findViewById(R.id.permissionBox)

        adapter = AlbumsAdapter(emptyList(),
            onClick = { album ->
                val i = Intent(this, AlbumActivity::class.java)
                i.putExtra(AlbumActivity.EXTRA_FOLDER, album.path)
                i.putExtra(AlbumActivity.EXTRA_NAME, album.name)
                startActivity(i)
            },
            onLongClick = { album -> showAlbumOptions(album) }
        )
        recycler.layoutManager = GridLayoutManager(this, 2)
        recycler.adapter = adapter

        findViewById<ImageButton>(R.id.btnBrowse).setOnClickListener {
            if (!hasStorageAccess()) return@setOnClickListener
            val i = Intent(this, VaultPickerActivity::class.java)
            i.putExtra("mode", "browse")
            startActivity(i)
        }

        findViewById<ImageButton>(R.id.btnSecure).setOnClickListener {
            startActivity(Intent(this, SecureActivity::class.java))
        }

        findViewById<ImageButton>(R.id.btnBin).setOnClickListener {
            startActivity(Intent(this, RecycleBinActivity::class.java))
        }

        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        thread {
            val days = Prefs.binPurgeDays(this)
            if (days > 0) BinManager.purgeOlderThan(this, days)
        }

        findViewById<Button>(R.id.btnGrant).setOnClickListener { requestAccess() }

        // Quiet update check: says nothing at all unless a strictly newer release is published.
        Updater.check(this) { update ->
            if (!isFinishing) Updater.offer(this, update)
        }
    }

    override fun onResume() {
        super.onResume()
        if (hasStorageAccess()) {
            permissionBox.visibility = View.GONE
            loadAlbums()
        } else {
            permissionBox.visibility = View.VISIBLE
            recycler.visibility = View.GONE
            emptyView.visibility = View.GONE
        }
    }

    private fun hasStorageAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= 30) {
            android.os.Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED &&
                (Build.VERSION.SDK_INT > 28 ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED)
        }
    }

    private fun requestAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                i.data = Uri.parse("package:$packageName")
                startActivity(i)
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            val perms = if (Build.VERSION.SDK_INT > 28) {
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            } else {
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            }
            requestPermissions(perms, 1)
        }
    }

    private fun loadAlbums() {
        thread {
            val albums = MediaRepo.albums(this)
            runOnUiThread {
                adapter.albums = albums
                adapter.notifyDataSetChanged()
                recycler.visibility = if (albums.isEmpty()) View.GONE else View.VISIBLE
                emptyView.visibility = if (albums.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun showAlbumOptions(album: Album) {
        val popup = PopupMenu(this, recycler)
        popup.menu.add("نقل كل الصور لمجلد تاني")
        popup.menu.add("إخفاء من العرض الرئيسي")
        popup.menu.add("حماية بالرقم السري")
        popup.setOnMenuItemClickListener { item ->
            when (item.title.toString()) {
                "نقل كل الصور لمجلد تاني" -> {
                    FolderPickerDialog.show(
                        this, "نقل «${album.name}» إلى",
                        multi = false, prechecked = emptySet(), allowNewFolder = true
                    ) { chosen ->
                        val dest = chosen.firstOrNull() ?: return@show
                        thread {
                            val images = MediaRepo.imagesInFolder(this, album.path)
                            val n = MediaRepo.copyOrMove(this, images, File(dest), move = true)
                            runOnUiThread {
                                Toast.makeText(this, "اتنقلت $n صورة", Toast.LENGTH_SHORT).show()
                                loadAlbums()
                            }
                        }
                    }
                }
                "إخفاء من العرض الرئيسي" -> {
                    val h = Prefs.hiddenFolders(this)
                    h.add(album.path)
                    Prefs.setHiddenFolders(this, h)
                    loadAlbums()
                    Toast.makeText(this, "اتخفى «${album.name}» من العرض", Toast.LENGTH_SHORT).show()
                }
                "حماية بالرقم السري" -> {
                    val s = Prefs.secureFolders(this)
                    s.add(album.path)
                    Prefs.setSecureFolders(this, s)
                    loadAlbums()
                    Toast.makeText(this, "«${album.name}» بقى محمي بالرقم السري", Toast.LENGTH_SHORT).show()
                }
            }
            true
        }
        popup.show()
    }
}
