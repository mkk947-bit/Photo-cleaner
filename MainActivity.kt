package com.custom.photocleaner

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.view.*
import android.widget.*
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

object ScanStore {
    var referenceHash: LongArray? = null
    val matchedUris = mutableListOf<Uri>()
    val selectedUris = mutableSetOf<Uri>()
    @Volatile var isScanning = false
    @Volatile var statusText = "اختر صورة مرجعية للبدء في كشف النمط"
    @Volatile var progress = 0
    @Volatile var maxProgress = 0
    var onProgressUpdate: (() -> Unit)? = null
}

class MainActivity : Activity() {

    private val APP_VERSION = "1.2"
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
    private lateinit var spSourceFilter: Spinner
    private lateinit var spTimeFilter: Spinner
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
        checkForUpdates()
    }

    override fun onResume() {
        super.onResume()
        ScanStore.onProgressUpdate = { runOnUiThread { syncUIWithStore() } }
        syncUIWithStore()
    }

    override fun onPause() {
        super.onPause()
        ScanStore.onProgressUpdate = null
    }

    private fun syncUIWithStore() {
        tvStatus.text = ScanStore.statusText
        if (ScanStore.isScanning) {
            progressBar.visibility = View.VISIBLE
            progressBar.max = ScanStore.maxProgress
            progressBar.progress = ScanStore.progress
            btnScan.isEnabled = false
            btnScan.alpha = 0.5f
            btnToggleAll.visibility = View.GONE
        } else {
            progressBar.visibility = View.GONE
            if (ScanStore.referenceHash != null) {
                btnScan.isEnabled = true
                btnScan.alpha = 1f
            }
            previewAdapter.notifyDataSetChanged()
            btnToggleAll.visibility = if (ScanStore.matchedUris.isNotEmpty()) View.VISIBLE else View.GONE
            updateButtons()
        }
    }

    private fun checkForUpdates() {
        Thread {
            try {
                val p1 = "https"
                                val p2 = "://api." + "github.com"

                val p3 = "/repos/mkk947-bit/Photo-cleaner/releases/latest"
                val url = URL(p1 + p2 + p3)
                val conn = url.openConnection() as HttpURLConnection
                conn.setRequestProperty("Accept", "application/vnd.github.v3+json")
                conn.connectTimeout = 5000
                if (conn.responseCode == 200) {
                    val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val latestTag = json.getString("tag_name").removePrefix("v")
                    val assets = json.getJSONArray("assets")
                    if (latestTag != APP_VERSION && assets.length() > 0) {
                        val apkUrl = assets.getJSONObject(0).getString("browser_download_url")
                        runOnUiThread {
                            AlertDialog.Builder(this)
                                .setTitle("تحديث جديد متوفر (v$latestTag)")
                                .setMessage("يتوفر إصدار أحدث من منظف الصور. هل تريد تحميله وتثبيته الآن؟")
                                .setPositiveButton("تحديث الآن") { _, _ ->
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)))
                                }
                                .setNegativeButton("لاحقاً", null)
                                .show()
                        }
                    }
                }
            } catch (_: Exception) {}
        }.start()
    }

    private fun pill(color: Int, r: Float, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = r * resources.displayMetrics.density
        if (stroke != 0) setStroke((2 * resources.displayMetrics.density).toInt(), stroke)
    }

    private fun makeDarkSpinner(items: Array<String>): Spinner {
        return Spinner(this).apply {
            background = pill(cBg, 10f, cSub)
            setPadding(16, 12, 16, 12)
            adapter = object : ArrayAdapter<String>(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items) {
                override fun getView(pos: Int, cv: View?, parent: ViewGroup): View {
                    return (super.getView(pos, cv, parent) as TextView).apply { setTextColor(cText); textSize = 13f }
                }
                override fun getDropDownView(pos: Int, cv: View?, parent: ViewGroup): View {
                    return (super.getDropDownView(pos, cv, parent) as TextView).apply {
                        setTextColor(cText); setBackgroundColor(cCard); setPadding(24, 20, 24, 20)
                    }
                }
            }
        }
    }

    private fun setupModernUI() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cBg)
            setPadding(28, 28, 28, 18)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = pill(cCard, 16f)
            setPadding(20, 16, 20, 16)
            gravity = Gravity.CENTER_VERTICAL
        }

        imgRefPreview = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(90, 90).apply { setMargins(0, 0, 18, 0) }
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = pill(cBg, 12f, cPrimary)
            visibility = View.GONE
        }

        tvStatus = TextView(this).apply {
            text = ScanStore.statusText
            setTextColor(cText)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }

        header.addView(imgRefPreview)
        header.addView(tvStatus)
        root.addView(header)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pill(cCard, 16f)
            setPadding(20, 16, 20, 16)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 12, 0, 12) }
        }

        btnSelectRef = Button(this).apply {
            text = "1. اختيار الصورة المرجعية (النمط)"
            setTextColor(Color.WHITE)
            background = pill(cPrimary, 12f)
            setTypeface(null, Typeface.BOLD)
            setOnClickListener { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }, 101) }
        }

        val filtersRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 12, 0, 10) }
        }

        spSourceFilter = makeDarkSpinner(arrayOf("المصدر: الكل", "الكاميرا (Camera)", "لقطات الشاشة (Screenshots)")).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, 0, 8, 0) }
        }

        spTimeFilter = makeDarkSpinner(arrayOf("الوقت: الكل", "اليوم (24 ساعة)", "آخر 7 أيام", "آخر 30 يوماً")).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(8, 0, 0, 0) }
        }

        filtersRow.addView(spSourceFilter)
        filtersRow.addView(spTimeFilter)

        etFolderFilter = EditText(this).apply {
            hint = "اسم مجلد إضافي (اختياري، مثل: WhatsApp)"
            setHintTextColor(cSub)
            setTextColor(cText)
            textSize = 13f
            background = pill(cBg, 10f)
            setPadding(18, 12, 18, 12)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, 10) }
        }

        tvThreshold = TextView(this).apply {
            text = "نسبة التشابه المطلوبة: 88%"
            setTextColor(cText)
            textSize = 13f
        }

        seekThreshold = SeekBar(this).apply {
            max = 100
            progress = 88
            setPadding(0, 6, 0, 10)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, u: Boolean) { tvThreshold.text = "نسبة التشابه المطلوبة: $p%" }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            visibility = View.GONE
            setPadding(0, 4, 0, 10)
        }

        btnScan = Button(this).apply {
            text = "2. بدء الفحص في الخلفية"
            setTextColor(Color.WHITE)
            background = pill(cSuccess, 12f)
            setTypeface(null, Typeface.BOLD)
            isEnabled = false
            alpha = 0.5f
            setOnClickListener { checkPermissionsAndScan() }
        }

        card.addView(btnSelectRef)
        card.addView(filtersRow)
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
                if (pos < ScanStore.matchedUris.size) {
                    val uri = ScanStore.matchedUris[pos]
                    if (!ScanStore.selectedUris.remove(uri)) ScanStore.selectedUris.add(uri)
                    updateButtons()
                    previewAdapter.notifyDataSetChanged()
                }
            }
        }
        root.addView(gridPreview)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 12, 0, 0)
        }

        btnToggleAll = Button(this).apply {
            text = "إلغاء الكل"
            setTextColor(cText)
            background = pill(cCard, 12f, cSub)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, 0, 10, 0) }
            setOnClickListener {
                if (ScanStore.selectedUris.size == ScanStore.matchedUris.size) ScanStore.selectedUris.clear()
                else ScanStore.selectedUris.addAll(ScanStore.matchedUris)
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
        btnDelete.text = "حذف المحدد (${ScanStore.selectedUris.size})"
        btnDelete.isEnabled = ScanStore.selectedUris.isNotEmpty()
        btnDelete.alpha = if (ScanStore.selectedUris.isNotEmpty()) 1f else 0.5f
        btnToggleAll.text = if (ScanStore.selectedUris.size == ScanStore.matchedUris.size) "إلغاء الكل" else "تحديد الكل"
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 101 && res == RESULT_OK) {
            val uri = data?.data ?: return
            tvStatus.text = "جاري تحليل الصورة المرجعية..."
            Thread {
                val hash = ImageUtils.computeHash(contentResolver, uri)
                val thumb = ImageUtils.loadThumb(contentResolver, uri, 140)
                runOnUiThread {
                    if (hash != null) {
                        ScanStore.referenceHash = hash
                        if (thumb != null) { imgRefPreview.setImageBitmap(thumb); imgRefPreview.visibility = View.VISIBLE }
                        ScanStore.statusText = "تم تحديد النمط! اختر الفلاتر واضغط بدء الفحص."
                        tvStatus.text = ScanStore.statusText
                        btnScan.isEnabled = true; btnScan.alpha = 1f
                    } else tvStatus.text = "فشل في قراءة الصورة المرجعية!"
                }
            }.start()
        } else if (req == 103 && res == RESULT_OK) {
            onDeleted(ScanStore.selectedUris.size)
        }
    }

    private fun checkPermissionsAndScan() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            perms.add(Manifest.permission.READ_MEDIA_IMAGES)
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (Build.VERSION.SDK_INT >= 23) {
            val missing = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isNotEmpty()) { requestPermissions(missing.toTypedArray(), 102); return }
        }
        startBackgroundScanService()
    }

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(req, perms, res)
        if (req == 102) startBackgroundScanService()
    }

    private fun startBackgroundScanService() {
        if (ScanStore.isScanning || ScanStore.referenceHash == null) return
        val intent = Intent(this, ScanForegroundService::class.java).apply {
            putExtra("TARGET_SIM", seekThreshold.progress)
            putExtra("FOLDER", etFolderFilter.text.toString().trim())
            putExtra("SOURCE_MODE", spSourceFilter.selectedItemPosition)
            putExtra("TIME_MODE", spTimeFilter.selectedItemPosition)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
        else startService(intent)
    }

    private fun deleteSelectedImages() {
        if (ScanStore.selectedUris.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val pi = MediaStore.createDeleteRequest(contentResolver, ScanStore.selectedUris.toList())
                startIntentSenderForResult(pi.intentSender, 103, null, 0, 0, 0)
                return
            } catch (_: Exception) {}
        }
        Thread {
            var count = 0
            for (u in ScanStore.selectedUris.toList()) try { if (contentResolver.delete(u, null, null) > 0) count++ } catch (_: Exception) {}
            runOnUiThread { onDeleted(count) }
        }.start()
    }

    private fun onDeleted(count: Int) {
        Toast.makeText(this, "تم حذف $count صورة بنجاح", Toast.LENGTH_LONG).show()
        ScanStore.matchedUris.removeAll(ScanStore.selectedUris); ScanStore.selectedUris.clear()
        previewAdapter.notifyDataSetChanged(); updateButtons()
        if (ScanStore.matchedUris.isEmpty()) btnToggleAll.visibility = View.GONE
        ScanStore.statusText = "تم الحذف! المتبقي في القائمة: ${ScanStore.matchedUris.size}"
        tvStatus.text = ScanStore.statusText
    }

    inner class PreviewAdapter : BaseAdapter() {
        override fun getCount() = ScanStore.matchedUris.size
        override fun getItem(p: Int) = ScanStore.matchedUris[p]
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
            val uri = ScanStore.matchedUris[pos]
            val img = box.getChildAt(0) as ImageView
            val badge = box.getChildAt(1) as TextView
            val sel = ScanStore.selectedUris.contains(uri)
            img.tag = uri; img.setImageBitmap(null); img.alpha = if (sel) 1f else 0.45f
            badge.text = if (sel) "✓" else ""
            badge.setTextColor(Color.WHITE)
            badge.background = if (sel) pill(cDanger, 30f) else pill(Color.parseColor("#80000000"), 30f, Color.WHITE)
            Thread {
                val b = ImageUtils.loadThumb(contentResolver, uri, 150)
                if (b != null) runOnUiThread { if (img.tag == uri) img.setImageBitmap(b) else b.recycle() }
            }.start()
            return box
        }
    }
}
class ScanForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private val channelId = "photo_cleaner_bg_channel"
    private val notifId = 9001

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "فحص الصور في الخلفية", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PhotoCleaner::BgScanLock")
        wakeLock?.acquire(60 * 60 * 1000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val targetSim = intent?.getIntExtra("TARGET_SIM", 88) ?: 88
        val folder = intent?.getStringExtra("FOLDER") ?: ""
        val sourceMode = intent?.getIntExtra("SOURCE_MODE", 0) ?: 0
        val timeMode = intent?.getIntExtra("TIME_MODE", 0) ?: 0

        val notif = buildNotif("جاري بدء الفحص في الخلفية...", 0, 0)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(notifId, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(notifId, notif)
        }

        if (!ScanStore.isScanning) {
            ScanStore.isScanning = true
            ScanStore.matchedUris.clear()
            ScanStore.selectedUris.clear()
            ScanStore.onProgressUpdate?.invoke()

            Thread {
                val uris = ImageUtils.queryImages(contentResolver, folder, sourceMode, timeMode)
                val total = uris.size
                ScanStore.maxProgress = total
                ScanStore.progress = 0
                ScanStore.statusText = "جاري فحص $total صورة في الخلفية..."
                ScanStore.onProgressUpdate?.invoke()

                for ((i, uri) in uris.withIndex()) {
                    try {
                        val h = ImageUtils.computeHash(contentResolver, uri)
                        val ref = ScanStore.referenceHash
                        if (h != null && ref != null && ImageUtils.similarity(ref, h) >= targetSim) {
                            ScanStore.matchedUris.add(uri)
                            ScanStore.selectedUris.add(uri)
                        }
                    } catch (_: Exception) {}

                    if (i % 15 == 0 || i == total - 1) {
                        ScanStore.progress = i + 1
                        ScanStore.statusText = "فحص ${i + 1} / $total | المطابق: ${ScanStore.matchedUris.size}"
                        updateNotif(ScanStore.statusText, i + 1, total)
                        ScanStore.onProgressUpdate?.invoke()
                    }
                }

                ScanStore.isScanning = false
                ScanStore.statusText = if (ScanStore.matchedUris.isNotEmpty())
                    "اكتمل الفحص! اضغط لإلغاء تحديد أي صورة قبل الحذف (${ScanStore.matchedUris.size})"
                else "اكتمل فحص $total صورة. لا توجد صور مطابقة."

                val doneNotif = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, channelId) else Notification.Builder(this))
                    .setContentTitle("اكتمل فحص الصور بالنمط")
                    .setContentText("تم العثور على ${ScanStore.matchedUris.size} صورة مطابقة. افتح التطبيق للمعاينة والحذف.")
                    .setSmallIcon(android.R.drawable.ic_menu_gallery)
                    .setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
                    .build()
                getSystemService(NotificationManager::class.java).notify(notifId + 1, doneNotif)

                ScanStore.onProgressUpdate?.invoke()
                stopSelf()
            }.start()
        }
        return START_STICKY
    }

    private fun updateNotif(text: String, prog: Int, max: Int) {
        getSystemService(NotificationManager::class.java).notify(notifId, buildNotif(text, prog, max))
    }

    private fun buildNotif(text: String, prog: Int, max: Int): Notification {
        val openIntent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, channelId) else Notification.Builder(this)
        return b.setContentTitle("منظف الصور بالنمط (يعمل في الخلفية)")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(max, prog, max == 0)
            .setContentIntent(openIntent)
            .build()
    }

    override fun onDestroy() {
        if (wakeLock?.isHeld == true) wakeLock?.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

object ImageUtils {
    fun queryImages(cr: ContentResolver, folder: String, sourceMode: Int, timeMode: Int): List<Uri> {
        val list = mutableListOf<Uri>()
        val col = if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.RELATIVE_PATH else MediaStore.Images.Media.DATA
        val conditions = mutableListOf<String>()
        val args = mutableListOf<String>()

        when (sourceMode) {
            1 -> {
                conditions.add("($col LIKE ? OR $col LIKE ?)")
                args.add("%DCIM/Camera%")
                args.add("%/Camera/%")
            }
            2 -> {
                conditions.add("$col LIKE ?")
                args.add("%Screenshot%")
            }
        }

        if (folder.isNotEmpty()) {
            conditions.add("$col LIKE ?")
            args.add("%$folder%")
        }

        if (timeMode > 0) {
            val nowSec = System.currentTimeMillis() / 1000L
            val days = when (timeMode) {
                1 -> 1L
                2 -> 7L
                3 -> 30L
                else -> 0L
            }
            if (days > 0L) {
                val cutoffSec = nowSec - (days * 86400L)
                conditions.add("${MediaStore.Images.Media.DATE_ADDED} >= ?")
                args.add(cutoffSec.toString())
            }
        }

        val sel = if (conditions.isNotEmpty()) conditions.joinToString(" AND ") else null
        val selArgs = if (args.isNotEmpty()) args.toTypedArray() else null

        cr.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID, col), sel, selArgs, "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (c.moveToNext()) list.add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(idCol)))
        }
        return list
    }

    fun computeHash(cr: ContentResolver, uri: Uri): LongArray? {
        var stream: InputStream? = null
        return try {
            val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            stream = cr.openInputStream(uri); BitmapFactory.decodeStream(stream, null, opt); stream?.close()
            if (opt.outWidth <= 0 || opt.outHeight <= 0) return null
            var s = 1; while (opt.outWidth / s > 64 && opt.outHeight / s > 64) s *= 2
            stream = cr.openInputStream(uri)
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

    fun loadThumb(cr: ContentResolver, uri: Uri, req: Int): Bitmap? {
        var stream: InputStream? = null
        return try {
            val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            stream = cr.openInputStream(uri); BitmapFactory.decodeStream(stream, null, opt); stream?.close()
            var s = 1; while (opt.outWidth / s > req * 2 && opt.outHeight / s > req * 2) s *= 2
            stream = cr.openInputStream(uri)
            BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = s; inPreferredConfig = Bitmap.Config.RGB_565 })
        } catch (_: Exception) { null } finally { try { stream?.close() } catch (_: Exception) {} }
    }

    fun similarity(h1: LongArray, h2: LongArray): Int {
        var diff = 0L; for (i in h1.indices) diff += abs(h1[i] - h2[i])
        return (100.0 - (diff / (255.0 * h1.size)) * 100.0).toInt().coerceIn(0, 100)
    }
}
