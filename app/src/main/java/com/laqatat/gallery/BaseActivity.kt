package com.laqatat.gallery

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatActivity
import android.app.AlertDialog
import android.content.Intent
import java.util.Locale

open class BaseActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: Context) {
        val locale = Locale("ar")
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    private var destCallback: ((Set<String>) -> Unit)? = null

    /** Destination chooser: gallery folders OR any folder on the device. */
    fun showDest(title: String, onResult: (Set<String>) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(arrayOf("من مجلدات المعرض", "أي مكان في الجهاز (إدارة الملفات)")) { _, which ->
                if (which == 0) {
                    FolderPickerDialog.show(this, title, multi = false,
                        prechecked = emptySet(), allowNewFolder = true, onResult = onResult)
                } else {
                    destCallback = onResult
                    val i = Intent(this, VaultPickerActivity::class.java)
                    i.putExtra("mode", "pick_dest")
                    i.putExtra("title", title)
                    @Suppress("DEPRECATION")
                    startActivityForResult(i, 7711)
                }
            }
            .show()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 7711 && resultCode == RESULT_OK) {
            val d = data?.getStringExtra("dest")
            val cb = destCallback
            destCallback = null
            if (d != null && cb != null) cb(setOf(d))
        }
    }
}
