package com.laqatat.gallery

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import exportkit.ApkInBundle
import exportkit.BundleZip
import exportkit.Counts
import exportkit.SettingsBundle
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Export and import.
 *
 * Two things can be exported:
 *  - the full bundle: one ZIP holding the app's own APK plus settings.json, built by the export
 *    kit (exportkit package). The kit's allow-list decides what travels, and it is the same list
 *    on the way back in.
 *  - settings only, as a plain JSON file, the older shape, still readable.
 *
 * The destination is always picked by the user through Android's document picker, so the file
 * can go straight into their own Google Drive.
 */
class BackupActivity : BaseActivity() {

    private companion object {
        const val REQ_EXPORT = 4101
        const val REQ_IMPORT = 4102
        const val REQ_EXPORT_FULL = 4103
        const val MIME_JSON = "application/json"
        const val MIME_ZIP = "application/zip"
    }

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_backup)

        status = findViewById(R.id.backupStatus)
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }

        findViewById<Button>(R.id.btnExportFull).setOnClickListener { startFullExport() }
        findViewById<Button>(R.id.btnExport).setOnClickListener { startExport() }
        findViewById<Button>(R.id.btnImport).setOnClickListener { startImport() }
        findViewById<Button>(R.id.btnOpenDrive).setOnClickListener { openDrive() }

        status.text = "النسخة الكاملة: ملف ZIP واحد فيه التطبيق نفسه وملف الإعدادات. " +
            "اللي بيتصدّر من الإعدادات بس اللي في القائمة المسموح بيها: شكل شريط العرض، مدة العرض " +
            "التلقائي، الصور المصغرة، تذكّر السطوع، ومدة تفريغ السلة.\n\n" +
            "الرقم السري، وقوائم المجلدات المحمية والمخفية، ومسارات أي ملف: مش بتتصدّر أبدًا، " +
            "ومش بتتقبل لو لقيتها في ملف قديم.\n\n" +
            "التطبيق ده مش بيعمل بيانات مستخدم غير الإعدادات، فمفيش ملف بيانات تاني جوه الـZIP."
    }

    private fun startFullExport() {
        val name = "laqatat-full-" + SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) + ".zip"
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = MIME_ZIP
        i.putExtra(Intent.EXTRA_TITLE, name)
        try {
            i.putExtra("android.provider.extra.INITIAL_URI", driveRoot())
        } catch (e: Exception) {
            // older devices: the picker opens at its default place
        }
        try {
            startActivityForResult(i, REQ_EXPORT_FULL)
        } catch (e: Exception) {
            Toast.makeText(this, "مفيش تطبيق يقدر يحفظ الملف", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startExport() {
        val name = "laqatat-settings-" +
            SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) + ".json"
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = MIME_JSON
        i.putExtra(Intent.EXTRA_TITLE, name)
        try {
            i.putExtra("android.provider.extra.INITIAL_URI", driveRoot())
        } catch (e: Exception) {
            // older devices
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
        i.putExtra(
            Intent.EXTRA_MIME_TYPES,
            arrayOf(MIME_ZIP, MIME_JSON, "text/plain", "application/octet-stream")
        )
        try {
            startActivityForResult(i, REQ_IMPORT)
        } catch (e: Exception) {
            Toast.makeText(this, "مفيش تطبيق يقدر يفتح الملف", Toast.LENGTH_SHORT).show()
        }
    }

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
            REQ_EXPORT_FULL -> doFullExport(uri)
            REQ_IMPORT -> doImport(uri)
        }
    }

    /** The full bundle: the app's own APK plus the allow-listed settings, through the kit. */
    private fun doFullExport(uri: Uri) {
        thread {
            val counts = Counts()
            var message: String
            try {
                val settings = LaqatatExport.settingsJson(this, counts)
                val entries = LinkedHashMap<String, ByteArray>()
                val apkBytes = ApkInBundle.add(this, entries)
                val versionName = try {
                    packageManager.getPackageInfo(packageName, 0).versionName ?: ""
                } catch (e: Exception) {
                    ""
                }
                val readme = BundleZip.readme("لقطات", versionName, null)
                val tmp = File(cacheDir, "laqatat-full.zip")
                BundleZip.write(tmp, readme, settings, entries)
                contentResolver.openOutputStream(uri)?.use { out ->
                    tmp.inputStream().use { it.copyTo(out) }
                }
                tmp.delete()
                message = "اتحفظت النسخة الكاملة.\n\n" +
                    "جواها: التطبيق نفسه (${MediaRepo.formatSize(apkBytes)})، وملف إعدادات فيه " +
                    "${counts.applied} إعداد.\n" +
                    "اترفض ${counts.refused()} حقل: محجوب ${counts.refusedBlocked}، " +
                    "مش معروف ${counts.refusedUnknown}، قيمته مسار أو شكلها سر ${counts.refusedValue}.\n\n" +
                    "الملف مش مشفّر — احفظه في مكان آمن."
            } catch (e: Exception) {
                message = "مش قادر أعمل النسخة: ${e.message ?: e.javaClass.simpleName}"
            }
            runOnUiThread { status.text = message }
        }
    }

    private fun doExport(uri: Uri) {
        thread {
            val counts = Counts()
            val text = LaqatatExport.settingsJson(this, counts)
            val ok = try {
                contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                true
            } catch (e: Exception) {
                false
            }
            runOnUiThread {
                status.text = if (ok) {
                    "اتحفظت الإعدادات: ${counts.applied} إعداد، واترفض ${counts.refused()} حقل.\n\n" +
                        "الملف فيه اللي في القائمة المسموح بيها بس — مفيش أي حاجة تانية جواه."
                } else {
                    "مش قادر أكتب الملف"
                }
            }
        }
    }

    /** Accepts a full bundle (.zip), a kit settings file, or the older settings JSON. */
    private fun doImport(uri: Uri) {
        thread {
            val bytes = try {
                contentResolver.openInputStream(uri)?.use { it.readBytes() }
            } catch (e: Exception) {
                null
            }
            if (bytes == null || bytes.isEmpty()) {
                runOnUiThread { status.text = "مش قادر أقرا الملف." }
                return@thread
            }
            val isZip = bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
            val json = if (isZip) {
                try {
                    val tmp = File(cacheDir, "laqatat-import.zip")
                    tmp.writeBytes(bytes)
                    val entries = BundleZip.read(tmp)
                    tmp.delete()
                    entries["settings.json"]?.toString(Charsets.UTF_8)
                } catch (e: Exception) {
                    null
                }
            } else {
                bytes.toString(Charsets.UTF_8)
            }
            if (json == null) {
                runOnUiThread { status.text = "الملف ده مش نسخة من لقطات، فمفيش حاجة اتغيرت." }
                return@thread
            }
            val applied = LinkedHashMap<String, Any>()
            val counts = try {
                SettingsBundle.read(json, LaqatatExport.APP_ID, applied, LaqatatExport.policy())
            } catch (e: Exception) {
                runOnUiThread { status.text = "الملف ده مش نسخة من لقطات، فمفيش حاجة اتغيرت." }
                return@thread
            }
            Prefs.applyImported(this, applied)
            runOnUiThread {
                status.text = "اتظبط ${counts.applied} إعداد من الملف.\n" +
                    "اتجاهل ${counts.refused()} حقل: محجوب ${counts.refusedBlocked}، " +
                    "مش معروف ${counts.refusedUnknown}، قيمته مسار أو شكلها سر ${counts.refusedValue}."
            }
        }
    }
}
