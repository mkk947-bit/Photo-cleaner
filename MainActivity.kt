package com.custom.photocleaner

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.*
import java.io.InputStream

data class MatchedPhoto(
    val id: Long,
    val uri: Uri,
    val name: String,
    val folder: String,
    val similarity: Int,
    var isSelected: Boolean = true
)

class MainActivity : Activity() {

    private var referenceUri: Uri? = null
    private var referenceHash: Long? = null
    private var similarityThreshold = 85

    private lateinit var imgPreview: ImageView
    private lateinit var txtRefStatus: TextView
    private lateinit var editPattern: EditText
    private lateinit var txtSeekLabel: TextView
    private lateinit var seekSimilarity: SeekBar
    private lateinit var txtLog: TextView
    private lateinit var resultsContainer: LinearLayout
    private lateinit var btnDeleteSelected: Button
    private lateinit var btnToggleAll: Button

    private val matchedList = mutableListOf<MatchedPhoto>()
    private val checkBoxes = mutableListOf<CheckBox>()

    companion object {
        private const val REQ_PERMISSION = 101
        private const val REQ_PICK_IMAGE = 102
        private const val REQ_DELETE_MEDIA = 103
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val rootScroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#12181F"))
            isFillViewport = true
        }

        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 40, 36, 50)
        }

        val title = TextView(this).apply {
            text = "منظف الصور المتشابهة بالنمط"
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#00D8D6"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 8)
        }
        mainLayout.addView(title)

        val subtitle = TextView(this).apply {
            text = "حدد صورة مرجعية أو نمطاً نصياً وابحث عن كل ما يشبهها"
            textSize = 13f
            setTextColor(Color.parseColor("#B0BEC5"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 28)
        }
        mainLayout.addView(subtitle)

        // زر اختيار صورة النمط المرجعية
        val btnPickRef = Button(this).apply {
            text = "1. اختيار صورة النمط المرجعية (اختياري)"
            setBackgroundColor(Color.parseColor("#0FBCF9"))
            setTextColor(Color.parseColor("#12181F"))
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setPadding(20, 26, 20, 26)
            setOnClickListener { pickReferenceImage() }
        }
        mainLayout.addView(btnPickRef)

        val refBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 16, 0, 16)
        }

        imgPreview = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(150, 150)
            setBackgroundColor(Color.parseColor("#1E272E"))
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        refBox.addView(imgPreview)

        txtRefStatus = TextView(this).apply {
            text = "  لم يتم اختيار صورة مرجعية\n  (سيتم مقارنة كل الصور مع بعضها أو حسب النمط النصي)"
            textSize = 12f
            setTextColor(Color.parseColor("#D2DAE2"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(20, 0, 0, 0)
        }
        refBox.addView(txtRefStatus)
        mainLayout.addView(refBox)

        // خانة النمط النصي أو المجلد
        val lblPattern = TextView(this).apply {
            text = "تحديد نمط الاسم أو المجلد (اختياري):"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFA801"))
            setPadding(0, 10, 0, 8)
        }
        mainLayout.addView(lblPattern)

        editPattern = EditText(this).apply {
            hint = "مثال: Screenshot أو WhatsApp أو IMG (اتركه فارغاً للكل)"
            setHintTextColor(Color.parseColor("#78909C"))
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1E272E"))
            setPadding(24, 22, 24, 22)
            textSize = 14f
        }
        mainLayout.addView(editPattern)

        // شريط نسبة التشابه
        txtSeekLabel = TextView(this).apply {
            text = "نسبة التشابه المطلوبة: 85%"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0BE881"))
            setPadding(0, 24, 0, 8)
        }
        mainLayout.addView(txtSeekLabel)

        seekSimilarity = SeekBar(this).apply {
            max = 40 // من 60% إلى 100%
            progress = 25
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    similarityThreshold = 60 + p
                    txtSeekLabel.text = "نسبة التشابه المطلوبة: $similarityThreshold%"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        mainLayout.addView(seekSimilarity)

        // زر بدء الفحص
        val btnScan = Button(this).apply {
            text = "2. بدء الفحص واستخراج الصور المطابقة"
            setBackgroundColor(Color.parseColor("#05C46B"))
            setTextColor(Color.WHITE)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setPadding(20, 28, 20, 28)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 28, 0, 16) }
            layoutParams = lp
            setOnClickListener { checkPermissionAndScan() }
        }
        mainLayout.addView(btnScan)

        txtLog = TextView(this).apply {
            text = "الحالة: جاهز للفحص."
            textSize = 13f
            setTextColor(Color.parseColor("#FFD32A"))
            setPadding(0, 6, 0, 16)
        }
        mainLayout.addView(txtLog)

        // أزرار التحكم بالنتائج
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 2f
        }

        btnToggleAll = Button(this).apply {
            text = "تحديد / إلغاء الكل"
            setBackgroundColor(Color.parseColor("#485460"))
            setTextColor(Color.WHITE)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 8, 16)
            }
            setOnClickListener { toggleSelectAll() }
        }
        actionRow.addView(btnToggleAll)

        btnDeleteSelected = Button(this).apply {
            text = "3. حذف المحدد (0)"
            setBackgroundColor(Color.parseColor("#FF3F34"))
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(8, 0, 0, 16)
            }
            setOnClickListener { confirmAndDelete() }
        }
        actionRow.addView(btnDeleteSelected)
        mainLayout.addView(actionRow)

        resultsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        mainLayout.addView(resultsContainer)

        rootScroll.addView(mainLayout)
        setContentView(rootScroll)
    }

    private fun pickReferenceImage() {
        val intent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        startActivityForResult(intent, REQ_PICK_IMAGE)
    }

    private fun checkPermissionAndScan() {
        val perm = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(perm), REQ_PERMISSION)
        } else {
            startScanning()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSION && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startScanning()
        } else {
            Toast.makeText(this, "يجب منح صلاحية الوصول للصور لإتمام الفحص", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_IMAGE && resultCode == RESULT_OK && data?.data != null) {
            referenceUri = data.data
            try {
                val bmp = loadScaledBitmap(referenceUri!!, 150, 150)
                imgPreview.setImageBitmap(bmp)
                referenceHash = computeDHash(referenceUri!!)
                txtRefStatus.text = "  تم تحديد صورة النمط بنجاح!\n  سيتم البحث عن كل الصور المشابهة لها."
            } catch (e: Exception) {
                txtRefStatus.text = "  تعذر قراءة الصورة المحددة."
            }
        } else if (requestCode == REQ_DELETE_MEDIA && resultCode == RESULT_OK) {
            Toast.makeText(this, "تم حذف الصور المحددة بنجاح!", Toast.LENGTH_LONG).show()
            startScanning()
        }
    }

    private fun loadScaledBitmap(uri: Uri, reqW: Int, reqH: Int): Bitmap? {
        var input: InputStream? = contentResolver.openInputStream(uri)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(input, null, options)
        input?.close()

        var inSample = 1
        if (options.outHeight > reqH || options.outWidth > reqW) {
            val halfH = options.outHeight / 2
            val halfW = options.outWidth / 2
            while ((halfH / inSample) >= reqH && (halfW / inSample) >= reqW) {
                inSample *= 2
            }
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = inSample }
        input = contentResolver.openInputStream(uri)
        val bmp = BitmapFactory.decodeStream(input, null, decodeOpts)
        input?.close()
        return bmp
    }

    private fun computeDHash(uri: Uri): Long? {
        val raw = loadScaledBitmap(uri, 32, 32) ?: return null
        val small = Bitmap.createScaledBitmap(raw, 9, 8, true)
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val p1 = small.getPixel(x, y)
                val g1 = (Color.red(p1) * 30 + Color.green(p1) * 59 + Color.blue(p1) * 11) / 100
                val p2 = small.getPixel(x + 1, y)
                val g2 = (Color.red(p2) * 30 + Color.green(p2) * 59 + Color.blue(p2) * 11) / 100
                if (g1 < g2) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    private fun calcSimilarity(h1: Long, h2: Long): Int {
        val diffBits = java.lang.Long.bitCount(h1 xor h2)
        return (((64 - diffBits) / 64.0) * 100).toInt()
    }

    private fun startScanning() {
        val patternFilter = editPattern.text.toString().trim().lowercase()
        txtLog.text = "جاري فحص الصور في الهاتف... يرجى الانتظار"
        resultsContainer.removeAllViews()
        matchedList.clear()
        checkBoxes.clear()
        btnDeleteSelected.visibility = View.GONE
        btnToggleAll.visibility = View.GONE

        Thread {
            val projection = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATA
            )
            val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
            val allHashes = mutableListOf<Pair<MatchedPhoto, Long>>()

            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATA)

                var count = 0
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "image"
                    val fullPath = cursor.getString(dataCol) ?: ""

                    if (patternFilter.isNotEmpty() &&
                        !name.lowercase().contains(patternFilter) &&
                        !fullPath.lowercase().contains(patternFilter)
                    ) {
                        continue
                    }

                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    if (uri == referenceUri) continue

                    val h = try { computeDHash(uri) } catch (e: Exception) { null } ?: continue
                    val folder = fullPath.substringBeforeLast("/", "")
                    val item = MatchedPhoto(id, uri, name, folder, 100, true)

                    if (referenceHash != null) {
                        val sim = calcSimilarity(referenceHash!!, h)
                        if (sim >= similarityThreshold) {
                            matchedList.add(item.copy(similarity = sim, isSelected = true))
                        }
                    } else {
                        allHashes.add(Pair(item, h))
                    }

                    count++
                    if (count % 40 == 0) {
                        runOnUiThread { txtLog.text = "تم فحص $count صورة..." }
                    }
                }
            }

            if (referenceHash == null && allHashes.isNotEmpty()) {
                val visited = BooleanArray(allHashes.size)
                for (i in allHashes.indices) {
                    if (visited[i]) continue
                    var foundGroup = false
                    for (j in i + 1 until allHashes.size) {
                        if (visited[j]) continue
                        val sim = calcSimilarity(allHashes[i].second, allHashes[j].second)
                        if (sim >= similarityThreshold) {
                            visited[j] = true
                            foundGroup = true
                            matchedList.add(allHashes[j].first.copy(similarity = sim, isSelected = true))
                        }
                    }
                    if (foundGroup) {
                        visited[i] = true
                    }
                }
            }

            runOnUiThread { renderResults() }
        }.start()
    }

    private fun renderResults() {
        resultsContainer.removeAllViews()
        checkBoxes.clear()

        if (matchedList.isEmpty()) {
            txtLog.text = "لم يتم العثور على صور متشابهة مطابقة للنمط بنسبة $similarityThreshold% أو أعلى."
            return
        }

        txtLog.text = "تم العثور على ${matchedList.size} صورة مطابقة جاهزة للمراجعة والحذف:"
        btnDeleteSelected.visibility = View.VISIBLE
        btnToggleAll.visibility = View.VISIBLE
        updateDeleteButtonCount()

        for (item in matchedList) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(Color.parseColor("#1E272E"))
                setPadding(16, 16, 16, 16)
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, 0, 12) }
                layoutParams = lp
            }

            val thumb = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(130, 130)
                scaleType = ImageView.ScaleType.CENTER_CROP
                try {
                    setImageBitmap(loadScaledBitmap(item.uri, 130, 130))
                } catch (_: Exception) {}
            }
            row.addView(thumb)

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setPadding(18, 0, 10, 0)
            }

            val txtName = TextView(this).apply {
                text = item.name
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                maxLines = 1
            }
            infoCol.addView(txtName)

            val txtSim = TextView(this).apply {
                text = "نسبة التشابه: ${item.similarity}%"
                textSize = 12f
                setTextColor(Color.parseColor("#0BE881"))
            }
            infoCol.addView(txtSim)

            val txtFolder = TextView(this).apply {
                text = item.folder.substringAfterLast("/")
                textSize = 11f
                setTextColor(Color.parseColor("#808E9B"))
                maxLines = 1
            }
            infoCol.addView(txtFolder)

            row.addView(infoCol)

            val cb = CheckBox(this).apply {
                isChecked = item.isSelected
                setOnCheckedChangeListener { _, checked ->
                    item.isSelected = checked
                    updateDeleteButtonCount()
                }
            }
            checkBoxes.add(cb)
            row.addView(cb)

            resultsContainer.addView(row)
        }
    }

    private fun toggleSelectAll() {
        val anyUnchecked = matchedList.any { !it.isSelected }
        for (i in matchedList.indices) {
            matchedList[i].isSelected = anyUnchecked
            if (i < checkBoxes.size) checkBoxes[i].isChecked = anyUnchecked
        }
        updateDeleteButtonCount()
    }

    private fun updateDeleteButtonCount() {
        val selectedCount = matchedList.count { it.isSelected }
        btnDeleteSelected.text = "3. حذف المحدد ($selectedCount)"
    }

    private fun confirmAndDelete() {
        val toDelete = matchedList.filter { it.isSelected }.map { it.uri }
        if (toDelete.isEmpty()) {
            Toast.makeText(this, "لم تحدد أي صورة للحذف", Toast.LENGTH_SHORT).show()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val pi = MediaStore.createDeleteRequest(contentResolver, toDelete)
            startIntentSenderForResult(pi.intentSender, REQ_DELETE_MEDIA, null, 0, 0, 0)
        } else {
            AlertDialog.Builder(this)
                .setTitle("تأكيد الحذف")
                .setMessage("هل تريد حذف ${toDelete.size} صورة نهائياً من الهاتف؟")
                .setPositiveButton("حذف") { _, _ ->
                    var deleted = 0
                    for (uri in toDelete) {
                        try {
                            deleted += contentResolver.delete(uri, null, null)
                        } catch (_: Exception) {}
                    }
                    Toast.makeText(this, "تم حذف $deleted صورة بنجاح!", Toast.LENGTH_LONG).show()
                    startScanning()
                }
                .setNegativeButton("إلغاء", null)
                .show()
        }
    }
}
