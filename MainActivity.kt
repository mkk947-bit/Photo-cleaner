package com.custom.photocleaner

import android.Manifest
import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.view.*
import android.widget.*
import java.io.InputStream
import kotlin.math.abs

class MainActivity : Activity() {

    private var referenceHash: LongArray? = null
    private val matchedUris = mutableListOf<Uri>()
    private val selectedUris = mutableSetOf<Uri>()
    @Volatile private var isScanning = false

    private lateinit var tvStatus: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnSelectRef: Button
    private lateinit var imgRefPreview: ImageView
    private lateinit var btnScan: Button
    private lateinit var btnToggleAll: Button
    private lateinit var btnDelete: Button
    private lateinit var seekThreshold: SeekBar
    private lateinit var tvThreshold: TextView
    private lateinit var etFolderFilter: EditText
    private lateinit var gridPreview: GridView
    private lateinit var previewAdapter: PreviewAdapter

    private val cBg = Color.parseColor("#0F172A")
    private val cCard = Color.parseColor("#1E293B")
    private val cPrimary = Color.parseColor("#0EA5E9")
    private val cSuccess = Color.parseColor("#10B981")
    private val cDanger = Color.parseColor("#EF4444")
    private val cText = Color.parseColor("#F8FAFC")
    private val cSub = Color.parseColor("#94A3B8")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = cBg
        setupModernUI()
    }

    private fun pill(color: Int, r: Float, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = r * resources.displayMetrics.density
        if (stroke != 0) setStroke((2 * resources.displayMetrics.density).toInt(), stroke)
    }

    private fun setupModernUI() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cBg)
            setPadding(32, 32, 32, 20)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = pill(cCard, 16f)
            setPadding(24, 20, 24, 20)
            gravity = Gravity.CENTER_VERTICAL
        }

        imgRefPreview = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(100, 100).apply { setMargins(0, 0, 20, 0) }
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = pill(cBg, 12f, cPrimary)
            visibility = View.GONE
        }

        tvStatus = TextView(this).apply {
            text = "اختر صورة مرجعية للبدء في كشف النمط"
            setTextColor(cText)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }

        header.addView(imgRefPreview)
        header.addView(tvStatus)
        root.addView(header)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pill(cCard, 16f)
            setPadding(24, 20, 24, 20)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 16, 0, 16) }
        }

        btnSelectRef = Button(this).apply {
            text = "1. اختيار الصورة المرجعية (النمط)"
            setTextColor(Color.WHITE)
            background = pill(cPrimary, 12f)
            setTypeface(null, Typeface.BOLD)
            setOnClickListener { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }, 101) }
        }

        etFolderFilter = EditText(this).apply {
            hint = "اسم مجلد محدد (اختياري، مثل: WhatsApp)"
            setHintTextColor(cSub)
            setTextColor(cText)
            background = pill(cBg, 10f)
            setPadding(20, 16, 20, 16)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 14, 0, 14) }
        }

        tvThreshold = TextView(this).apply {
            text = "نسبة التشابه المطلوبة: 88%"
            setTextColor(cText)
            textSize = 14f
        }

        seekThreshold = SeekBar(this).apply {
            max = 100
            progress = 88
            setPadding(0, 8, 0, 14)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, u: Boolean) { tvThreshold.text = "نسبة التشابه المطلوبة: $p%" }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            visibility = View.GONE
            setPadding(0, 6, 0, 14)
        }

        btnScan = Button(this).apply {
            text = "2. بدء الفحص والمعاينة"
            setTextColor(Color.WHITE)
            background = pill(cSuccess, 12f)
            setTypeface(null, Typeface.BOLD)
            isEnabled = false
            alpha = 0.5f
            setOnClickListener { checkPermissionsAndScan() }
        }

        card.addView(btnSelectRef)
        card.addView(etFolderFilter)
        card.addView(tvThreshold)
        card.addView(seekThreshold)
        card.addView(progressBar)
        card.addView(btnScan)
        root.addView(card)

        previewAdapter = PreviewAdapter()
        gridPreview = GridView(this).apply {
            numColumns = 3
            horizontalSpacing = 10
            verticalSpacing = 10
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            adapter = previewAdapter
            setOnItemClickListener { _, _, pos, _ ->
                val uri = matchedUris[pos]
                if (!selectedUris.remove(uri)) selectedUris.add(uri)
                updateButtons()
                previewAdapter.notifyDataSetChanged()
            }
        }
        root.addView(gridPreview)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 14, 0, 0)
        }

        btnToggleAll = Button(this).apply {
            text = "إلغاء الكل"
            setTextColor(cText)
            background = pill(cCard, 12f, cSub)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, 0, 10, 0) }
            setOnClickListener {
                if (selectedUris.size == matchedUris.size) selectedUris.clear() else selectedUris.addAll(matchedUris)
                updateButtons()
                previewAdapter.notifyDataSetChanged()
            }
        }

        btnDelete = Button(this).apply {
            text = "حذف المحدد (0)"
            setTextColor(Color.WHITE)
            background = pill(cDanger, 12f)
            setTypeface(null, Typeface.BOLD)
            isEnabled = false
            alpha = 0.5f
            layoutParams = LinearLayout.LayoutParams(0, -2, 2f)
            setOnClickListener { deleteSelectedImages() }
        }

        bottomBar.addView(btnToggleAll)
        bottomBar.addView(btnDelete)
        root.addView(bottomBar)
        setContentView(root)
    }

    private fun updateButtons() {
        btnDelete.text = "حذف المحدد (${selectedUris.size})"
        btnDelete.isEnabled = selectedUris.isNotEmpty()
        btnDelete.alpha = if (selectedUris.isNotEmpty()) 1f else 0.5f
        btnToggleAll.text = if (selectedUris.size == matchedUris.size) "إلغاء الكل" else "تحديد الكل"
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 101 && res == RESULT_OK) {
            val uri = data?.data ?: return
            tvStatus.text = "جاري تحليل الصورة المرجعية..."
            Thread {
                val hash = computeHash(uri)
                val thumb = loadThumb(uri, 140)
                runOnUiThread {
                    if (hash != null) {
                        referenceHash = hash
                        if (thumb != null) { imgRefPreview.setImageBitmap(thumb); imgRefPreview.visibility = View.VISIBLE }
                        tvStatus.text = "تم تحديد النمط! اضغط بدء الفحص."
                        btnScan.isEnabled = true; btnScan.alpha = 1f
                    } else tvStatus.text = "فشل في قراءة الصورة المرجعية!"
                }
            }.start()
        } else if (req == 103 && res == RESULT_OK) {
            onDeleted(selectedUris.size)
        }
    }

    private fun checkPermissionsAndScan() {
        val perms = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (Build.VERSION.SDK_INT >= 23) {
            val missing = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isNotEmpty()) { requestPermissions(missing.toTypedArray(), 102); return }
        }
        startScan()
    }

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(req, perms, res)
        if (req == 102 && res.isNotEmpty() && res.all { it == PackageManager.PERMISSION_GRANTED }) startScan()
        else Toast.makeText(this, "يرجى منح صلاحية الوصول للصور", Toast.LENGTH_SHORT).show()
    }

    private fun startScan() {
        if (isScanning || referenceHash == null) return
        isScanning = true; matchedUris.clear(); selectedUris.clear(); previewAdapter.notifyDataSetChanged()
        btnScan.isEnabled = false; btnScan.alpha = 0.5f; btnToggleAll.visibility = View.GONE; updateButtons()
        progressBar.visibility = View.VISIBLE
        val targetSim = seekThreshold.progress
        val folder = etFolderFilter.text.toString().trim()

        Thread {
            val uris = queryImages(folder)
            val total = uris.size
            runOnUiThread { progressBar.max = total; progressBar.progress = 0; tvStatus.text = "جاري فحص $total صورة..." }

            for ((i, uri) in uris.withIndex()) {
                if (isFinishing || isDestroyed) break
                try {
                    val h = computeHash(uri)
                    if (h != null && referenceHash != null && similarity(referenceHash!!, h) >= targetSim) {
                        matchedUris.add(uri); selectedUris.add(uri)
                    }
                } catch (_: Exception) {}
                if (i % 20 == 0 || i == total - 1) {
                    runOnUiThread { progressBar.progress = i + 1; tvStatus.text = "فحص ${i + 1} / $total | المطابق: ${matchedUris.size}" }
                }
            }

            runOnUiThread {
                isScanning = false; btnScan.isEnabled = true; btnScan.alpha = 1f; progressBar.visibility = View.GONE
                previewAdapter.notifyDataSetChanged()
                if (matchedUris.isNotEmpty()) {
                    btnToggleAll.visibility = View.VISIBLE
                    tvStatus.text = "اضغط على أي صورة لإلغاء تحديدها قبل الحذف (${matchedUris.size})"
                } else tvStatus.text = "اكتمل فحص $total صورة. لا توجد صور مطابقة."
                updateButtons()
            }
        }.start()
    }

    private fun queryImages(folder: String): List<Uri> {
        val list = mutableListOf<Uri>()
        val col = if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.RELATIVE_PATH else MediaStore.Images.Media.DATA
        val sel = if (folder.isNotEmpty()) "$col LIKE ?" else null
        val args = if (folder.isNotEmpty()) arrayOf("%$folder%") else null
        contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID, col), sel, args, "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (c.moveToNext()) list.add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(idCol)))
        }
        return list
    }

    private fun computeHash(uri: Uri): LongArray? {
        var stream: InputStream? = null
        return try {
            val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            stream = contentResolver.openInputStream(uri); BitmapFactory.decodeStream(stream, null, opt); stream?.close()
            if (opt.outWidth <= 0 || opt.outHeight <= 0) return null
            var s = 1; while (opt.outWidth / s > 64 && opt.outHeight / s > 64) s *= 2
            stream = contentResolver.openInputStream(uri)
            val raw = BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = s; inPreferredConfig = Bitmap.Config.RGB_565 }) ?: return null
            stream?.close()
            val tiny = Bitmap.createScaledBitmap(raw, 8, 8, true)
            if (tiny != raw) raw.recycle()
            val fp = LongArray(64); var idx = 0
            for (y in 0..7) for (x in 0..7) {
                val p = tiny.getPixel(x, y)
                fp[idx++] = (((p shr 16 and 0xff) + (p shr 8 and 0xff) + (p and 0xff)) / 3).toLong()
            }
            tiny.recycle(); fp
        } catch (_: Exception) { null } finally { try { stream?.close() } catch (_: Exception) {} }
    }

    private fun loadThumb(uri: Uri, req: Int): Bitmap? {
        var stream: InputStream? = null
        return try {
            val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            stream = contentResolver.openInputStream(uri); BitmapFactory.decodeStream(stream, null, opt); stream?.close()
            var s = 1; while (opt.outWidth / s > req * 2 && opt.outHeight / s > req * 2) s *= 2
            stream = contentResolver.openInputStream(uri)
            BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = s; inPreferredConfig = Bitmap.Config.RGB_565 })
        } catch (_: Exception) { null } finally { try { stream?.close() } catch (_: Exception) {} }
    }

    private fun similarity(h1: LongArray, h2: LongArray): Int {
        var diff = 0L; for (i in h1.indices) diff += abs(h1[i] - h2[i])
        return (100.0 - (diff / (255.0 * h1.size)) * 100.0).toInt().coerceIn(0, 100)
    }

    private fun deleteSelectedImages() {
        if (selectedUris.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val pi = MediaStore.createDeleteRequest(contentResolver, selectedUris.toList())
                startIntentSenderForResult(pi.intentSender, 103, null, 0, 0, 0)
                return
            } catch (_: Exception) {}
        }
        Thread {
            var count = 0
            for (u in selectedUris.toList()) try { if (contentResolver.delete(u, null, null) > 0) count++ } catch (_: Exception) {}
            runOnUiThread { onDeleted(count) }
        }.start()
    }

    private fun onDeleted(count: Int) {
        Toast.makeText(this, "تم حذف $count صورة بنجاح", Toast.LENGTH_LONG).show()
        matchedUris.removeAll(selectedUris); selectedUris.clear()
        previewAdapter.notifyDataSetChanged(); updateButtons()
        if (matchedUris.isEmpty()) btnToggleAll.visibility = View.GONE
        tvStatus.text = "تم الحذف! المتبقي في القائمة: ${matchedUris.size}"
    }

    inner class PreviewAdapter : BaseAdapter() {
        override fun getCount() = matchedUris.size
        override fun getItem(p: Int) = matchedUris[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(pos: Int, cv: View?, parent: ViewGroup?): View {
            val box = (cv as? FrameLayout) ?: FrameLayout(this@MainActivity).apply {
                val sz = (resources.displayMetrics.widthPixels - 96) / 3
                layoutParams = AbsListView.LayoutParams(sz, sz)
                addView(ImageView(this@MainActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP; layoutParams = FrameLayout.LayoutParams(-1, -1) })
                addView(TextView(this@MainActivity).apply {
                    textSize = 14f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(60, 60, Gravity.TOP or Gravity.END).apply { setMargins(8, 8, 8, 8) }
                })
            }
            val uri = matchedUris[pos]
            val img = box.getChildAt(0) as ImageView
            val badge = box.getChildAt(1) as TextView
            val sel = selectedUris.contains(uri)
            img.tag = uri; img.setImageBitmap(null); img.alpha = if (sel) 1f else 0.45f
            badge.text = if (sel) "✓" else ""
            badge.setTextColor(Color.WHITE)
            badge.background = if (sel) pill(cDanger, 30f) else pill(Color.parseColor("#80000000"), 30f, Color.WHITE)
            Thread {
                val b = loadThumb(uri, 150)
                if (b != null) runOnUiThread { if (img.tag == uri) img.setImageBitmap(b) else b.recycle() }
            }.start()
            return box
        }
    }
}
