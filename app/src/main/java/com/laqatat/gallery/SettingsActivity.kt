package com.laqatat.gallery

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : BaseActivity() {

    private lateinit var valBarPos: TextView
    private lateinit var valSlideshow: TextView
    private lateinit var valBin: TextView
    private lateinit var valPurge: TextView
    private lateinit var valRememberBrightness: TextView
    private lateinit var valBrightnessReset: TextView
    private lateinit var valThumbs: TextView

    override fun onResume() {
        super.onResume()
        if (::valBin.isInitialized) refreshValues()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        valBarPos = findViewById(R.id.valBarPos)
        valSlideshow = findViewById(R.id.valSlideshow)
        valBin = findViewById(R.id.valBin)
        valPurge = findViewById(R.id.valPurge)
        valRememberBrightness = findViewById(R.id.valRememberBrightness)
        valBrightnessReset = findViewById(R.id.valBrightnessReset)
        valThumbs = findViewById(R.id.valThumbs)

        findViewById<ImageButton>(R.id.btnSettingsBack).setOnClickListener { finish() }

        findViewById<LinearLayout>(R.id.rowBarPos).setOnClickListener {
            val options = arrayOf("تحت", "فوق")
            val current = if (Prefs.barBottom(this)) 0 else 1
            AlertDialog.Builder(this)
                .setTitle("مكان شريط الأزرار")
                .setSingleChoiceItems(options, current) { d, which ->
                    Prefs.setBarBottom(this, which == 0)
                    refreshValues()
                    d.dismiss()
                }
                .show()
        }

        findViewById<LinearLayout>(R.id.rowSlideshow).setOnClickListener {
            val options = arrayOf("٢ ثانية", "٣ ثواني", "٥ ثواني", "١٠ ثواني")
            val values = longArrayOf(2000, 3000, 5000, 10000)
            val cur = values.indexOf(Prefs.slideshowMs(this)).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle("مدة العرض الشرائحي")
                .setSingleChoiceItems(options, cur) { d, which ->
                    Prefs.setSlideshowMs(this, values[which])
                    refreshValues()
                    d.dismiss()
                }
                .show()
        }

        findViewById<LinearLayout>(R.id.rowFolders).setOnClickListener {
            val hidden = Prefs.hiddenFolders(this)
            val all = MediaRepo.allImageFolders(this)
            FolderPickerDialog.show(
                this, "اختار المجلدات اللي تظهر",
                multi = true,
                prechecked = all.map { it.path }.filter { !hidden.contains(it) }.toSet(),
                allowNewFolder = false
            ) { chosen ->
                val toHide = all.map { it.path }.filter { !chosen.contains(it) }.toSet()
                Prefs.setHiddenFolders(this, toHide)
            }
        }

        findViewById<LinearLayout>(R.id.rowSecure).setOnClickListener {
            startActivity(Intent(this, SecureActivity::class.java))
        }

        findViewById<LinearLayout>(R.id.rowPin).setOnClickListener { changePin() }

        findViewById<LinearLayout>(R.id.rowStorageScan).setOnClickListener {
            startActivity(Intent(this, StorageScanActivity::class.java))
        }

        findViewById<LinearLayout>(R.id.rowBackup).setOnClickListener {
            startActivity(Intent(this, BackupActivity::class.java))
        }

        findViewById<LinearLayout>(R.id.rowMissing).setOnClickListener {
            startActivity(Intent(this, MissingActivity::class.java))
        }

        findViewById<LinearLayout>(R.id.rowRecovery).setOnClickListener {
            startActivity(Intent(this, RecoveryActivity::class.java))
        }

        findViewById<LinearLayout>(R.id.rowThumbs).setOnClickListener {
            Prefs.setThumbsEnabled(this, !Prefs.thumbsEnabled(this))
            refreshValues()
        }

        findViewById<LinearLayout>(R.id.rowRememberBrightness).setOnClickListener {
            Prefs.setRememberBrightness(this, !Prefs.rememberBrightness(this))
            refreshValues()
        }

        findViewById<LinearLayout>(R.id.rowBrightnessReset).setOnClickListener {
            Prefs.clearSavedBrightness(this)
            refreshValues()
            Toast.makeText(this, "اتمسح السطوع المحفوظ — العارض هيفتح بسطوع التليفون", Toast.LENGTH_SHORT).show()
        }

        findViewById<LinearLayout>(R.id.rowBin).setOnClickListener {
            startActivity(Intent(this, RecycleBinActivity::class.java))
        }

        findViewById<LinearLayout>(R.id.rowPurge).setOnClickListener {
            val options = arrayOf("أبدًا", "٧ أيام", "٣٠ يوم")
            val values = intArrayOf(0, 7, 30)
            val cur = values.indexOf(Prefs.binPurgeDays(this)).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle("تفريغ السلة تلقائيًا بعد")
                .setSingleChoiceItems(options, cur) { d, which ->
                    Prefs.setBinPurgeDays(this, values[which])
                    refreshValues()
                    d.dismiss()
                }
                .show()
        }

        refreshValues()
    }

    private fun refreshValues() {
        valBarPos.text = if (Prefs.barBottom(this)) "تحت" else "فوق"
        valSlideshow.text = "${Prefs.slideshowMs(this) / 1000} ثواني"
        valBin.text = "فتح"
        valPurge.text = when (Prefs.binPurgeDays(this)) {
            7 -> "٧ أيام"
            30 -> "٣٠ يوم"
            else -> "أبدًا"
        }
        valRememberBrightness.text = if (Prefs.rememberBrightness(this)) "شغال" else "مش شغال"
        valThumbs.text = if (Prefs.thumbsEnabled(this)) "شغال" else "مش شغال"
        val saved = Prefs.savedBrightness(this)
        valBrightnessReset.text =
            if (saved >= 0f) "محفوظ: ${(saved * 100).toInt()}٪ — دوس للمسح" else "مفيش سطوع محفوظ"
    }

    private fun pinField(hint: String): EditText {
        val e = EditText(this)
        e.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        e.hint = hint
        val pad = (24 * resources.displayMetrics.density).toInt()
        e.setPadding(pad, pad / 2, pad, pad / 2)
        return e
    }

    private fun changePin() {
        if (!Prefs.hasPin(this)) {
            Toast.makeText(this, "مفيش رقم سري لسه — هيتعمل أول ما تفتح المجلد المحمي", Toast.LENGTH_LONG).show()
            return
        }
        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        val cur = pinField("الرقم السري الحالي")
        val p1 = pinField("الرقم السري الجديد")
        val p2 = pinField("تأكيد الرقم الجديد")
        layout.addView(cur)
        layout.addView(p1)
        layout.addView(p2)
        AlertDialog.Builder(this)
            .setTitle("تغيير الرقم السري")
            .setView(layout)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حفظ", null)
            .show()
            .also { d ->
                d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    if (!Prefs.checkPin(this, cur.text.toString())) {
                        cur.error = "الرقم الحالي غلط"
                    } else if (p1.text.toString().length < 4) {
                        p1.error = "٤ أرقام على الأقل"
                    } else if (p1.text.toString() != p2.text.toString()) {
                        p2.error = "الرقمين مش متطابقين"
                    } else {
                        Prefs.setPin(this, p1.text.toString())
                        d.dismiss()
                        Toast.makeText(this, "اتغير الرقم السري", Toast.LENGTH_SHORT).show()
                    }
                }
            }
    }
}
