package com.example.photocleaner

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private var referenceHash: LongArray? = null
    private val matchedUris = mutableListOf<Uri>()
    private var isScanning = false

    private lateinit var tvStatus: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnSelectRef: Button
    private lateinit var btnScan: Button
    private lateinit var btnDelete: Button
    private lateinit var seekThreshold: SeekBar
    private lateinit var tvThreshold: TextView
    private lateinit var etFolderFilter: EditText

    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let {
            lifecycleScope.launch(Dispatchers.IO) {
                val hash = computeImageFingerprint(it)
                withContext(Dispatchers.Main) {
                    if (hash != null) {
                        referenceHash = hash
                        tvStatus.text = "تم تحديد الصورة المرجعية بنجاح. جاهز للفحص."
                        btnScan.isEnabled = true
                    } else {
                        tvStatus.text = "فشل في قراءة الصورة المرجعية!"
                    }
                }
            }
        }
    }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.values.all { it }) {
            startSafeScan()
        } else {
            Toast.makeText(this, "يجب منح صلاحية الوصول للصور للبدء", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupSimpleUI()
    }

    private fun setupSimpleUI() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 40, 40, 40)
        }

        tvStatus = TextView(this).apply {
            text = "1. اختر صورة مرجعية لتحديد النمط"
            textSize = 16f
            setPadding(0, 0, 0, 20)
        }

        btnSelectRef = Button(this).apply {
            text = "اختيار الصورة المرجعية (النمط)"
            setOnClickListener { pickImageLauncher.launch("image/*") }
        }

        etFolderFilter = EditText(this).apply {
            hint = "اسم مجلد محدد (اختياري، مثل: WhatsApp)"
        }

        tvThreshold = TextView(this).apply {
            text = "نسبة التشابه المطلوبة: 85%"
            setPadding(0, 20, 0, 5)
        }

        seekThreshold = SeekBar(this).apply {
            max = 100
            progress = 85
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    tvThreshold.text = "نسبة التشابه المطلوبة: $p%"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            visibility = ProgressBar.GONE
            setPadding(0, 20, 0, 20)
        }

        btnScan = Button(this).apply {
            text = "بدء الفحص الآمن"
            isEnabled = false
            setOnClickListener { checkPermissionsAndScan() }
        }

        btnDelete = Button(this).apply {
            text = "حذف الصور المطابقة (0)"
            isEnabled = false
            setOnClickListener { deleteMatchedImages() }
        }

        layout.addView(tvStatus)
        layout.addView(btnSelectRef)
        layout.addView(etFolderFilter)
        layout.addView(tvThreshold)
        layout.addView(seekThreshold)
        layout.addView(progressBar)
        layout.addView(btnScan)
        layout.addView(btnDelete)

        setContentView(layout)
    }

    private fun checkPermissionsAndScan() {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }

        if (perms.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) {
            startSafeScan()
        } else {
            requestPermissionLauncher.launch(perms)
        }
    }

    private fun startSafeScan() {
        if (isScanning || referenceHash == null) return
        isScanning = true
        matchedUris.clear()
        btnScan.isEnabled = false
        btnDelete.isEnabled = false
        progressBar.visibility = ProgressBar.VISIBLE

        val targetSimilarity = seekThreshold.progress
        val folderFilter = etFolderFilter.text.toString().trim()

        lifecycleScope.launch(Dispatchers.IO) {
            val allImageUris = queryAllImages(folderFilter)
            val total = allImageUris.size

            withContext(Dispatchers.Main) {
                progressBar.max = total
                progressBar.progress = 0
                tvStatus.text = "جاري فحص $total صورة بأمان..."
            }

            for ((index, uri) in allImageUris.withIndex()) {
                if (!isActive) break

                try {
                    val currentHash = computeImageFingerprint(uri)
                    if (currentHash != null && referenceHash != null) {
                        val similarity = calculateSimilarity(referenceHash!!, currentHash)
                        if (similarity >= targetSimilarity) {
                            matchedUris.add(uri)
                        }
                    }
                } catch (e: Exception) {
                    // تجاهل الصور التالفة لمنع توقف التطبيق
                }

                // تحديث الشاشة كل 15 صورة لمنع تجميد الواجهة
                if (index % 15 == 0 || index == total - 1) {
                    withContext(Dispatchers.Main) {
                        progressBar.progress = index + 1
                        tvStatus.text = "تم فحص ${index + 1} من $total | المطابق: ${matchedUris.size}"
                    }
                }
            }

            withContext(Dispatchers.Main) {
                isScanning = false
                btnScan.isEnabled = true
                progressBar.visibility = ProgressBar.GONE
                btnDelete.text = "حذف الصور المطابقة (${matchedUris.size})"
                btnDelete.isEnabled = matchedUris.isNotEmpty()
                tvStatus.text = "اكتمل الفحص! تم العثور على ${matchedUris.size} صورة مطابقة."
            }
        }
    }

    private fun queryAllImages(folderFilter: String): List<Uri> {
        val uris = mutableListOf<Uri>()
        val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATA)
        val selection = if (folderFilter.isNotEmpty()) "${MediaStore.Images.Media.DATA} LIKE ?" else null
        val selectionArgs = if (folderFilter.isNotEmpty()) arrayOf("%$folderFilter%") else null

        contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                uris.add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id))
            }
        }
        return uris
    }

    private fun computeImageFingerprint(uri: Uri): LongArray? {
        var inputStream: InputStream? = null
        try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            inputStream = contentResolver.openInputStream(uri)
            BitmapFactory.decodeStream(inputStream, null, options)
            inputStream?.close()

            if (options.outWidth <= 0 || options.outHeight <= 0) return null

            var sampleSize = 1
            while (options.outWidth / sampleSize > 64 && options.outHeight / sampleSize > 64) {
                sampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            inputStream = contentResolver.openInputStream(uri)
            val rawBitmap = BitmapFactory.decodeStream(inputStream, null, decodeOptions) ?: return null
            inputStream?.close()

            val tinyBitmap = Bitmap.createScaledBitmap(rawBitmap, 8, 8, true)
            if (tinyBitmap != rawBitmap) rawBitmap.recycle()

            val fingerprint = LongArray(64)
            var idx = 0
            for (y in 0 until 8) {
                for (x in 0 until 8) {
                    val pixel = tinyBitmap.getPixel(x, y)
                    val r = (pixel shr 16) and 0xff
                    val g = (pixel shr 8) and 0xff
                    val b = pixel and 0xff
                    fingerprint[idx++] = ((r + g + b) / 3).toLong()
                }
            }
            tinyBitmap.recycle()
            return fingerprint

        } catch (e: OutOfMemoryError) {
            System.gc()
            return null
        } catch (e: Exception) {
            return null
        } finally {
            try { inputStream?.close() } catch (_: Exception) {}
        }
    }

    private fun calculateSimilarity(hash1: LongArray, hash2: LongArray): Int {
        var diffSum = 0L
        for (i in hash1.indices) {
            diffSum += abs(hash1[i] - hash2[i])
        }
        val maxDiff = 255.0 * hash1.size
        val similarity = 100.0 - ((diffSum / maxDiff) * 100.0)
        return similarity.toInt().coerceIn(0, 100)
    }

    private fun deleteMatchedImages() {
        lifecycleScope.launch(Dispatchers.IO) {
            var deletedCount = 0
            for (uri in matchedUris) {
                try {
                    if (contentResolver.delete(uri, null, null) > 0) {
                        deletedCount++
                    }
                } catch (e: Exception) {
                    // تجاهل الملفات المحمية بصلاحيات النظام
                }
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(this@MainActivity, "تم حذف $deletedCount صورة", Toast.LENGTH_LONG).show()
                matchedUris.clear()
                btnDelete.text = "حذف الصور المطابقة (0)"
                btnDelete.isEnabled = false
            }
        }
    }
}
