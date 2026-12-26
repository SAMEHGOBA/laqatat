package com.laqatat.gallery

import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide
import java.io.File
import kotlin.concurrent.thread

class ViewerActivity : BaseActivity() {

    companion object {
        const val EXTRA_INDEX = "index"
        const val EXTRA_READONLY = "readonly"
    }

    private val paths = ArrayList<String>()
    private var externalUri: Uri? = null
    private lateinit var pager: ViewPager2
    private lateinit var pagerAdapter: PageAdapter
    private lateinit var topBar: View
    private lateinit var counter: TextView
    private lateinit var thumbStrip: RecyclerView
    private lateinit var thumbAdapter: ThumbAdapter
    private lateinit var brightnessOverlay: TextView
    private lateinit var btnSlideshow: ImageButton

    private var brightness = -1f
    // 0 = bars visible, 1 = immersive clean, 2 = immersive + info panel
    private var uiState = 0
    private lateinit var infoPanel: View
    private lateinit var infoName: TextView
    private lateinit var infoDetails: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var slideshowOn = false
    private val slideshowTick = object : Runnable {
        override fun run() {
            if (slideshowOn && paths.size > 1) {
                pager.setCurrentItem((pager.currentItem + 1) % paths.size, true)
                handler.postDelayed(this, Prefs.slideshowMs(this@ViewerActivity))
            }
        }
    }
    private val hideOverlayTick = Runnable { brightnessOverlay.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_viewer)

        pager = findViewById(R.id.viewPager)
        topBar = findViewById(R.id.viewerTopBar)
        val barLp = topBar.layoutParams as android.widget.FrameLayout.LayoutParams
        if (Prefs.barBottom(this)) {
            barLp.gravity = android.view.Gravity.BOTTOM
            topBar.layoutParams = barLp
        }
        counter = findViewById(R.id.viewerCounter)
        thumbStrip = findViewById(R.id.thumbStrip)
        brightnessOverlay = findViewById(R.id.brightnessOverlay)
        btnSlideshow = findViewById(R.id.btnSlideshow)
        infoPanel = findViewById(R.id.infoPanel)
        infoName = findViewById(R.id.infoName)
        infoDetails = findViewById(R.id.infoDetails)

        if (intent.action == Intent.ACTION_VIEW && intent.data != null) {
            val uri = intent.data!!
            val resolved = resolvePath(uri)
            if (resolved != null) {
                paths.add(resolved)
            } else {
                externalUri = uri
                paths.add(uri.toString())
            }
        } else {
            paths.addAll(ViewerData.paths)
        }
        if (paths.isEmpty()) {
            finish()
            return
        }

        pagerAdapter = PageAdapter()
        pager.adapter = pagerAdapter
        var start = intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, paths.size - 1)
        pager.setCurrentItem(start, false)
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updateCounter()
                thumbAdapter.current = position
                thumbAdapter.notifyDataSetChanged()
                thumbStrip.scrollToPosition(position)
                if (uiState == 2) fillInfo()
            }
        })

        thumbAdapter = ThumbAdapter()
        if (Prefs.barBottom(this)) {
            val stripLp = thumbStrip.layoutParams as android.widget.FrameLayout.LayoutParams
            stripLp.bottomMargin = (104 * resources.displayMetrics.density).toInt()
            thumbStrip.layoutParams = stripLp
        }
        thumbStrip.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        thumbStrip.adapter = thumbAdapter
        thumbAdapter.current = start

        findViewById<ImageButton>(R.id.btnViewerBack).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.btnThumbs).setOnClickListener {
            thumbStrip.visibility =
                if (thumbStrip.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        btnSlideshow.setOnClickListener { toggleSlideshow() }
        findViewById<ImageButton>(R.id.btnInfo).setOnClickListener {
            uiState = 2
            applyUiState()
        }
        findViewById<ImageButton>(R.id.btnViewerShare).setOnClickListener { shareCurrent() }
        val btnDelete = findViewById<ImageButton>(R.id.btnViewerDelete)
        val btnMore = findViewById<ImageButton>(R.id.btnMore)
        if (intent.getBooleanExtra(EXTRA_READONLY, false)) {
            btnDelete.visibility = View.GONE
            btnMore.visibility = View.GONE
        } else {
            btnDelete.setOnClickListener { deleteCurrent() }
            btnMore.setOnClickListener { showMoreMenu(it) }
        }

        updateCounter()

        if (Prefs.rememberBrightness(this)) {
            val saved = Prefs.savedBrightness(this)
            if (saved >= 0f) {
                brightness = saved
                applyWindowBrightness()
            }
        }
    }

    private fun resolvePath(uri: Uri): String? {
        if (uri.scheme == "file") return uri.path
        return try {
            contentResolver.query(uri, arrayOf(MediaStore.Images.Media.DATA), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (e: Exception) {
            null
        }
    }

    private fun updateCounter() {
        counter.text = "${pager.currentItem + 1} / ${paths.size}"
    }

    private fun toggleSlideshow() {
        slideshowOn = !slideshowOn
        btnSlideshow.setImageResource(if (slideshowOn) R.drawable.ic_pause else R.drawable.ic_play)
        if (slideshowOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            handler.postDelayed(slideshowTick, Prefs.slideshowMs(this))
            Toast.makeText(this, "العرض الشرائحي شغال", Toast.LENGTH_SHORT).show()
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            handler.removeCallbacks(slideshowTick)
        }
    }

    private fun showMoreMenu(anchor: View) {
        val popup = android.widget.PopupMenu(this, anchor)
        popup.menu.add("نقل لمجلد تاني")
        popup.menu.add("نسخ لمجلد تاني")
        popup.setOnMenuItemClickListener { item ->
            when (item.title.toString()) {
                "نقل لمجلد تاني" -> moveOrCopyCurrent(true)
                "نسخ لمجلد تاني" -> moveOrCopyCurrent(false)
            }
            true
        }
        popup.show()
    }

    private fun moveOrCopyCurrent(move: Boolean) {
        val pos = pager.currentItem
        val p = paths.getOrNull(pos) ?: return
        val src = File(p)
        if (!src.exists()) {
            Toast.makeText(this, "الملف ده مش متاح للنقل", Toast.LENGTH_SHORT).show()
            return
        }
        showDest(
            if (move) "نقل «${src.name}» إلى" else "نسخ «${src.name}» إلى"
        ) { chosen ->
            val destDir = chosen.firstOrNull()?.let { File(it) } ?: return@showDest
            val dest = MediaRepo.uniqueDest(destDir, src.name)
            thread {
                val item = ImageItem(0, src.absolutePath, src.name, src.length(),
                    src.lastModified() / 1000, 0, 0)
                val n = MediaRepo.copyOrMove(this, listOf(item), destDir, move)
                runOnUiThread {
                    if (n > 0) {
                        if (move && dest.exists()) {
                            paths[pos] = dest.absolutePath
                            pagerAdapter.notifyItemChanged(pos)
                            thumbAdapter.notifyItemChanged(pos)
                        }
                        Toast.makeText(
                            this,
                            if (move) "اتنقلت لـ «${destDir.name}»" else "اتنسخت في «${destDir.name}»",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        Toast.makeText(this, "العملية ما نجحتش", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun currentFile(): File? {
        val p = paths.getOrNull(pager.currentItem) ?: return null
        val f = File(p)
        return if (f.exists()) f else null
    }

    private fun showInfo() {
        val p = paths.getOrNull(pager.currentItem) ?: return
        val f = currentFile()
        val msg = StringBuilder()
        msg.append("الاسم: ").append(f?.name ?: p.substringAfterLast('/')).append("\n\n")
        if (f != null) {
            msg.append("المكان: ").append(f.parent ?: "").append("\n\n")
            msg.append("الحجم: ").append(MediaRepo.formatSize(f.length())).append("\n\n")
            val opts = BitmapFactory.Options()
            opts.inJustDecodeBounds = true
            BitmapFactory.decodeFile(f.absolutePath, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                msg.append("الأبعاد: ").append(opts.outWidth).append(" × ")
                    .append(opts.outHeight).append(" بكسل").append("\n\n")
                val mp = (opts.outWidth.toLong() * opts.outHeight) / 1_000_000.0
                msg.append("الجودة: ").append(String.format("%.1f", mp)).append(" ميجا بكسل")
                    .append("\n\n")
            }
            msg.append("آخر تعديل: ").append(MediaRepo.formatDate(f.lastModified() / 1000))
        } else {
            msg.append("مصدر خارجي (مش ملف على الجهاز)")
        }
        AlertDialog.Builder(this)
            .setTitle("معلومات الصورة")
            .setMessage(msg.toString())
            .setPositiveButton("تمام", null)
            .show()
    }

    private fun shareCurrent() {
        try {
            val uri: Uri = if (externalUri != null && paths.size == 1) {
                externalUri!!
            } else {
                val f = currentFile() ?: return
                FileProvider.getUriForFile(this, "com.laqatat.gallery.fileprovider", f)
            }
            val i = Intent(Intent.ACTION_SEND)
            i.type = "image/*"
            i.putExtra(Intent.EXTRA_STREAM, uri)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, "مشاركة"))
        } catch (e: Exception) {
            Toast.makeText(this, "مش قادر أشارك الصورة", Toast.LENGTH_SHORT).show()
        }
    }

    private fun deleteCurrent() {
        val pos = pager.currentItem
        val p = paths.getOrNull(pos) ?: return
        var ok = false
        if (externalUri != null && paths.size == 1) {
            try {
                ok = contentResolver.delete(externalUri!!, null, null) > 0
            } catch (e: Exception) {
                e.printStackTrace()
            }
        } else {
            ok = BinManager.moveToBin(this, listOf(p)) > 0
        }
        if (ok) {
            paths.removeAt(pos)
            pagerAdapter.notifyItemRemoved(pos)
            thumbAdapter.notifyItemRemoved(pos)
            Toast.makeText(this, "اتنقلت الصورة لسلة المحذوفات", Toast.LENGTH_SHORT).show()
            if (paths.isEmpty()) {
                finish()
                return
            }
            pager.setCurrentItem(pos.coerceAtMost(paths.size - 1), false)
            updateCounter()
            thumbAdapter.current = pager.currentItem
            thumbAdapter.notifyDataSetChanged()
        } else {
            Toast.makeText(this, "مش قادر أمسح الصورة دي", Toast.LENGTH_SHORT).show()
        }
    }

    private fun systemBrightness(): Float {
        return try {
            Settings.System.getInt(
                contentResolver, Settings.System.SCREEN_BRIGHTNESS, 150
            ) / 255f
        } catch (e: Exception) {
            0.6f
        }
    }

    private fun applyWindowBrightness() {
        val attrs = window.attributes
        attrs.screenBrightness = brightness
        window.attributes = attrs
    }

    private fun applyBrightness() {
        applyWindowBrightness()
        if (Prefs.rememberBrightness(this)) Prefs.setSavedBrightness(this, brightness)
        brightnessOverlay.text = "السطوع ${(brightness * 100).toInt()}٪"
        brightnessOverlay.visibility = View.VISIBLE
        handler.removeCallbacks(hideOverlayTick)
        handler.postDelayed(hideOverlayTick, 900)
    }

    private fun applyImmersive(immersive: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val c = window.insetsController ?: return
            if (immersive) {
                c.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                c.hide(android.view.WindowInsets.Type.systemBars())
            } else {
                c.show(android.view.WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (immersive) {
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            } else {
                View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
    }

    private fun applyUiState() {
        when (uiState) {
            0 -> {
                topBar.visibility = View.VISIBLE
                infoPanel.visibility = View.GONE
                applyImmersive(false)
            }
            1 -> {
                topBar.visibility = View.GONE
                thumbStrip.visibility = View.GONE
                infoPanel.visibility = View.GONE
                applyImmersive(true)
            }
            2 -> {
                topBar.visibility = View.GONE
                infoPanel.visibility = View.VISIBLE
                fillInfo()
                applyImmersive(true)
            }
        }
    }

    private fun toggleUi() {
        uiState = (uiState + 1) % 3
        applyUiState()
    }

    private fun fillInfo() {
        val p = paths.getOrNull(pager.currentItem) ?: return
        val f = currentFile()
        infoName.text = f?.name ?: p.substringAfterLast('/')
        val sb = StringBuilder()
        if (f != null) {
            val opts = BitmapFactory.Options()
            opts.inJustDecodeBounds = true
            BitmapFactory.decodeFile(f.absolutePath, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                val mp = (opts.outWidth.toLong() * opts.outHeight) / 1_000_000.0
                sb.append("الأبعاد: ${opts.outWidth} × ${opts.outHeight} بكسل (")
                    .append(String.format("%.1f", mp)).append(" ميجا بكسل)\n")
            }
            sb.append("الحجم: ").append(MediaRepo.formatSize(f.length())).append("\n")
            sb.append("التاريخ: ").append(MediaRepo.formatDate(f.lastModified() / 1000)).append("\n")
            sb.append("المكان: ").append(f.parent ?: "")
        } else {
            sb.append("مصدر خارجي (مش ملف على الجهاز)")
        }
        infoDetails.text = sb.toString()
    }

    override fun onPause() {
        super.onPause()
        restoreBrightness()
        if (slideshowOn) toggleSlideshow()
    }

    override fun onDestroy() {
        super.onDestroy()
        restoreBrightness()
        handler.removeCallbacksAndMessages(null)
    }

    private fun restoreBrightness() {
        val attrs = window.attributes
        attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = attrs
    }

    // ---------- pager ----------

    inner class PageAdapter : RecyclerView.Adapter<PageAdapter.VH>() {

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val image: ImageView = v.findViewById(R.id.pageImage)
            val root: View = v.findViewById(R.id.pageRoot)
            var scale = 1f
            var tx = 0f
            var ty = 0f

            fun clampPan() {
                val maxX = image.width * (scale - 1) / 2f
                val maxY = image.height * (scale - 1) / 2f
                tx = tx.coerceIn(-maxX, maxX)
                ty = ty.coerceIn(-maxY, maxY)
            }

            fun applyZoom() {
                image.scaleX = scale
                image.scaleY = scale
                image.translationX = tx
                image.translationY = ty
                pager.isUserInputEnabled = scale <= 1.01f
            }

            fun resetZoom() {
                scale = 1f
                tx = 0f
                ty = 0f
                applyZoom()
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_page_image, parent, false)
            return VH(v)
        }

        override fun getItemCount() = paths.size

        override fun onBindViewHolder(h: VH, position: Int) {
            val p = paths[position]
            Glide.with(h.image).load(p).fitCenter()
                .placeholder(R.drawable.ic_image).into(h.image)
            h.resetZoom()

            val scaleDetector = android.view.ScaleGestureDetector(h.root.context,
                object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    override fun onScale(d: android.view.ScaleGestureDetector): Boolean {
                        h.scale = (h.scale * d.scaleFactor).coerceIn(1f, 5f)
                        h.clampPan()
                        h.applyZoom()
                        return true
                    }
                })

            val detector = GestureDetector(h.root.context,
                object : GestureDetector.SimpleOnGestureListener() {
                    override fun onDown(e: MotionEvent) = true

                    override fun onSingleTapUp(e: MotionEvent): Boolean {
                        toggleUi()
                        return true
                    }

                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        if (h.scale > 1.01f) h.resetZoom() else {
                            h.scale = 2.5f
                            h.clampPan()
                            h.applyZoom()
                        }
                        return true
                    }

                    override fun onScroll(
                        e1: MotionEvent?, e2: MotionEvent,
                        distanceX: Float, distanceY: Float
                    ): Boolean {
                        if (h.scale > 1.01f) {
                            h.tx -= distanceX
                            h.ty -= distanceY
                            h.clampPan()
                            h.applyZoom()
                            return true
                        }
                        if (kotlin.math.abs(distanceY) > kotlin.math.abs(distanceX) * 1.4f) {
                            if (brightness < 0) brightness = systemBrightness()
                            brightness = (brightness + distanceY / 350f).coerceIn(0.04f, 1f)
                            applyBrightness()
                            return true
                        }
                        return false
                    }
                })
            h.root.setOnTouchListener { _, ev ->
                scaleDetector.onTouchEvent(ev)
                detector.onTouchEvent(ev)
            }
        }
    }

    // ---------- thumbnails strip ----------

    inner class ThumbAdapter : RecyclerView.Adapter<ThumbAdapter.VH>() {
        var current = 0

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val image: ImageView = v.findViewById(R.id.thumbImage)
            val border: View = v.findViewById(R.id.thumbBorder)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_thumb, parent, false)
            return VH(v)
        }

        override fun getItemCount() = paths.size

        override fun onBindViewHolder(h: VH, position: Int) {
            Glide.with(h.image).load(paths[position]).centerCrop()
                .override(160).into(h.image)
            h.border.visibility = if (position == current) View.VISIBLE else View.GONE
            h.itemView.setOnClickListener {
                pager.setCurrentItem(position, true)
            }
        }
    }
}
