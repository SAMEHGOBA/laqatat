package com.laqatat.gallery

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Settings backup screen.
 *
 * Export: builds the allow-listed settings document and hands it to the system file picker,
 * where Google Drive is a destination - the file lands in Sam's own Drive, chosen by him.
 * Import: picks that file back out of Drive, applies the keys it knows and reports the ones
 * it refused.
 *
 * No Drive API client and no OAuth client id live in this app: the transfer goes through
 * Android's own document picker with Drive as the provider.
 */
class BackupActivity : BaseActivity() {

    private companion object {
        const val REQ_EXPORT = 4101
        const val REQ_IMPORT = 4102
        const val MIME_JSON = "application/json"
    }

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_backup)

        status = findViewById(R.id.backupStatus)
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

        findViewById<Button>(R.id.btnExport).setOnClickListener { startExport() }
        findViewById<Button>(R.id.btnImport).setOnClickListener { startImport() }
        findViewById<Button>(R.id.btnOpenDrive).setOnClickListener { openDrive() }

        status.text = "النسخة الاحتياطية بتشمل إعدادات التطبيق بس: شكل شريط العرض، مدة العرض التلقائي، " +
            "الصور المصغرة، تذكّر السطوع، ومدة تفريغ السلة. مش بتشمل الرقم السري ولا مجلداتك المحمية."
    }

    private fun startExport() {
        val name = "laqatat-settings-" +
            SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) + ".json"
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = MIME_JSON
        i.putExtra(Intent.EXTRA_TITLE, name)
        // Point the picker at Drive first where the device supports it.
        try {
            i.putExtra("android.provider.extra.INITIAL_URI", driveRoot())
        } catch (e: Exception) {
            // older devices: the picker opens at its default place
        }
        try {
            startActivityForResult(i, REQ_EXPORT)
        } catch (e: Exception) {
            Toast.makeText(this, "مفيش تطبيق يقدر يحفظ الملف", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startImport() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(MIME_JSON, "text/plain", "application/octet-stream"))
        try {
            startActivityForResult(i, REQ_IMPORT)
        } catch (e: Exception) {
            Toast.makeText(this, "مفيش تطبيق يقدر يفتح الملف", Toast.LENGTH_SHORT).show()
        }
    }

    /** Opens Google Drive itself, so the user can look at the file he just saved. */
    private fun openDrive() {
        val driveApp = packageManager.getLaunchIntentForPackage("com.google.android.apps.docs")
        try {
            if (driveApp != null) startActivity(driveApp)
            else startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://drive.google.com/drive/my-drive")))
        } catch (e: Exception) {
            Toast.makeText(this, "مش قادر أفتح Google Drive", Toast.LENGTH_SHORT).show()
        }
    }

    private fun driveRoot(): Uri =
        Uri.parse("content://com.google.android.apps.docs.storage/document/acc%3D1%3Bdoc%3Droot")

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQ_EXPORT -> doExport(uri)
            REQ_IMPORT -> doImport(uri)
        }
    }

    private fun doExport(uri: Uri) {
        thread {
            val text = SettingsBackup.buildExport(
                Prefs.exportableValues(this),
                System.currentTimeMillis(),
                Updater.installedVersionCode(this)
            )
            val ok = try {
                contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                true
            } catch (e: Exception) {
                false
            }
            runOnUiThread {
                if (ok) {
                    status.text = "اتحفظت النسخة الاحتياطية في المكان اللي اخترته.\n\n" +
                        "الملف فيه الإعدادات المذكورة فوق بس — مفيش أي حاجة تانية جواه."
                    Toast.makeText(this, "اتحفظت", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "مش قادر أكتب الملف", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun doImport(uri: Uri) {
        thread {
            val text = try {
                contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            } catch (e: Exception) {
                null
            }
            val parsed = if (text == null) null else SettingsBackup.parseImport(text)
            if (parsed == null) {
                runOnUiThread {
                    status.text = "الملف ده مش نسخة إعدادات من لقطات، فمفيش حاجة اتغيرت."
                }
                return@thread
            }
            Prefs.applyImported(this, parsed.settings)
            runOnUiThread {
                val lines = StringBuilder()
                lines.append("اتظبط ${parsed.settings.size} إعداد من الملف.\n")
                if (parsed.unknown.isNotEmpty()) {
                    lines.append("\nاترفض ${parsed.unknown.size} مفتاح مش معروف للتطبيق:\n")
                    lines.append(parsed.unknown.joinToString("\n"))
                }
                if (parsed.rejected > 0) {
                    lines.append("\nواترفض ${parsed.rejected} مفتاح بنوع بيانات مش مفهوم.")
                }
                status.text = lines.toString()
            }
        }
    }
}
