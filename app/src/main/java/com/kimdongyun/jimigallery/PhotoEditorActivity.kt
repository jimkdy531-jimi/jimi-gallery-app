package com.kimdongyun.jimigallery

import android.app.AlertDialog
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.kimdongyun.jimigallery.core.AdjustSpec
import com.kimdongyun.jimigallery.core.CropRect
import com.kimdongyun.jimigallery.core.EditNames
import com.kimdongyun.jimigallery.core.EditDate
import com.kimdongyun.jimigallery.core.EditSpec
import com.kimdongyun.jimigallery.core.PhotoInfo
import java.io.InputStream

/**
 * 사진 편집 화면 v2.1.0.
 *
 * - 90도 회전(좌/우) · 좌우 반전 · 자르기(자유 / 1:1 / 4:3 / 16:9) · 밝기·대비·채도
 * - 미리보기 그대로 저장. 사본 저장(원본 보존)과 원본 덮어쓰기 중에서 고른다.
 * - 큰 글씨 배율에서도 잘리지 않도록 도구 줄은 가로 스크롤, 버튼은 글자에 맞춰 늘어난다.
 */
class PhotoEditorActivity : ComponentActivity() {

    companion object {
        const val EXTRA_URI = "edit_uri"
        const val EXTRA_NAME = "edit_name"
        const val EXTRA_REL = "edit_rel_path"
        const val EXTRA_TAKEN = "edit_taken_at"
        const val EXTRA_ID = "edit_photo_id"
        const val EXTRA_NEW_ID = "edit_new_id"

        private const val REQ_OVERWRITE = 221
        private const val REQ_WRITE_PERMISSION = 222
        // v2.2.0 — 손짓 모드
        private const val MODE_TEXT = "text"
        private const val MODE_DRAW = "draw"
        private const val MODE_MOSAIC = "mosaic"

        fun start(activity: ComponentActivity, p: PhotoInfo, requestCode: Int) {
            val i = Intent(activity, PhotoEditorActivity::class.java).apply {
                putExtra(EXTRA_URI, p.uriString)
                putExtra(EXTRA_NAME, p.name)
                putExtra(EXTRA_REL, p.relPath)
                putExtra(EXTRA_TAKEN, p.takenAt)
                putExtra(EXTRA_ID, p.id)
            }
            activity.startActivityForResult(i, requestCode)
        }
    }

    private lateinit var preview: ImageView
    private lateinit var overlay: CropOverlayView
    private lateinit var stage: FrameLayout
    private lateinit var panelWrap: LinearLayout
    private lateinit var toolsPanel: View
    private lateinit var cropPanel: View
    private lateinit var adjustPanel: View
    private lateinit var saveButton: TextView
    private lateinit var busy: View
    private lateinit var resetButton: TextView

    private var uri: Uri? = null
    private var displayName = "사진"
    private var relPath = ""
    private var takenAt = 0L
    private var photoId = -1L

    // v2.2.3 — 편집해서 저장해도 원본 날짜를 지킨다. 저장 전에 원본에서 읽어 둔다.
    /** 편집본에 남길 촬영일(ms). 0 이면 원본에 촬영일이 없다는 뜻. */
    private var shotAt = 0L
    /** 원본의 수정일(ms). 촬영일이 없는 사진은 이 날짜를 지켜 정렬 자리가 바뀌지 않게 한다. */
    private var originalModifiedAt = 0L
    private var datesResolved = false

    private var source: Bitmap? = null
    private var previewBitmap: Bitmap? = null
    private var spec = EditSpec()
    private var saving = false

    private var cropSnapshot = CropRect.FULL
    private var adjustSnapshot = AdjustSpec.NEUTRAL

    // ---------------------------------------------------------------- v2.2.0 필터·글자·그리기·모자이크
    private lateinit var overlayEdit: EditOverlayView
    private lateinit var filterPanel: View
    private lateinit var textPanel: View
    private lateinit var drawPanel: View
    private lateinit var mosaicPanel: View
    private var stampMode: String = ""
    private var stampColor = com.kimdongyun.jimigallery.core.StampColors.WHITE
    private var brushWidth = 0.012f
    private var stampTextSize = 0.09f
    private lateinit var textInput: EditText
    private var touchStartX = 0f
    private lateinit var brightnessBar: SeekBar
    private lateinit var contrastBar: SeekBar
    private lateinit var saturationBar: SeekBar
    private lateinit var brightnessValue: TextView
    private lateinit var contrastValue: TextView
    private lateinit var saturationValue: TextView
    private val aspectChips = ArrayList<TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uri = intent.getStringExtra(EXTRA_URI)?.let { Uri.parse(it) }
        displayName = intent.getStringExtra(EXTRA_NAME) ?: "사진"
        relPath = intent.getStringExtra(EXTRA_REL) ?: ""
        takenAt = intent.getLongExtra(EXTRA_TAKEN, 0L)
        photoId = intent.getLongExtra(EXTRA_ID, -1L)
        window.setBackgroundDrawableResource(android.R.color.black)
        setContentView(buildUi())
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        loadSource()
    }

    // ---------------------------------------------------------------- 화면
    private fun buildUi(): View {
        val outer = FrameLayout(this).apply { setBackgroundColor(Palette.BG) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        outer.addView(root, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        // 위: 닫기 · 편집 · 되돌리기 · 저장
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(10), dp(8))
        }
        top.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(Palette.TEXT)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = "편집 닫기"
            isClickable = true
            setOnClickListener { leave() }
        })
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(Ui.text(this, "사진 편집", 17f, Palette.TEXT, bold = true, maxLines = 1, ellipsizeEnd = true))
        titles.addView(Ui.text(this, displayName, 12f, Palette.SUB_2, maxLines = 1, ellipsizeEnd = true).apply {
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        top.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        resetButton = Ui.text(this, "되돌리기", 14f, Palette.ACCENT).apply {
            setPadding(dp(10), dp(10), dp(10), dp(10))
            isClickable = true
            setOnClickListener { resetAll() }
        }
        top.addView(resetButton)
        saveButton = Ui.text(this, "저장", 15f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = roundedBackground(Palette.ACCENT, dp(22))
            isClickable = true
            setOnClickListener { askSave() }
        }
        top.addView(saveButton)
        root.addView(top)

        // 가운데: 미리보기 + 자르기 화면
        stage = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        preview = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "편집 미리보기"
        }
        stage.addView(preview)
        overlay = CropOverlayView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
            onChange = { rect -> spec = spec.withCrop(rect) }
        }
        stage.addView(overlay)
        overlayEdit = EditOverlayView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        stage.addView(overlayEdit)
        attachStampGestures()
        root.addView(stage)

        // 아래: 도구 / 자르기 / 색 조절
        panelWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.SURFACE)
            setPadding(dp(8), dp(8), dp(8), dp(10))
        }
        root.addView(panelWrap)

        toolsPanel = buildToolsPanel().also { panelWrap.addView(it) }
        cropPanel = buildCropPanel().also {
            it.visibility = View.GONE
            panelWrap.addView(it)
        }
        adjustPanel = buildAdjustPanel().also {
            it.visibility = View.GONE
            panelWrap.addView(it)
        }
        filterPanel = buildFilterPanel().also {
            it.visibility = View.GONE
            panelWrap.addView(it)
        }
        textPanel = buildTextPanel().also {
            it.visibility = View.GONE
            panelWrap.addView(it)
        }
        drawPanel = buildDrawPanel().also {
            it.visibility = View.GONE
            panelWrap.addView(it)
        }
        mosaicPanel = buildMosaicPanel().also {
            it.visibility = View.GONE
            panelWrap.addView(it)
        }

        // 저장 중 가림
        busy = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(0xB3000000.toInt())
            isClickable = true
            addView(LinearLayout(this@PhotoEditorActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { gravity = Gravity.CENTER }
                addView(ProgressBar(this@PhotoEditorActivity))
                addView(Ui.text(this@PhotoEditorActivity, "저장 중…", 15f, Palette.TEXT).apply {
                    setPadding(0, dp(10), 0, 0)
                })
            })
        }
        outer.addView(busy, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        return outer
    }

    private fun buildToolsPanel(): View {
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(toolButton(R.drawable.ic_rotate_left, "왼쪽 회전") { rotate(-90) })
        row.addView(toolButton(R.drawable.ic_rotate_right, "오른쪽 회전") { rotate(90) })
        row.addView(toolButton(R.drawable.ic_flip, "좌우 반전") { flip() })
        row.addView(toolButton(R.drawable.ic_crop, "자르기") { enterCrop() })
        row.addView(toolButton(R.drawable.ic_tune, "밝기·대비·채도") { enterAdjust() })
        row.addView(toolButton(R.drawable.ic_filter, "필터") { enterFilter() })
        row.addView(toolButton(R.drawable.ic_text, "글자") { enterText() })
        row.addView(toolButton(R.drawable.ic_brush, "그리기") { enterDraw() })
        row.addView(toolButton(R.drawable.ic_mosaic, "모자이크") { enterMosaic() })
        scroll.addView(row)
        return scroll
    }

    private fun toolButton(icon: Int, label: String, onClick: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            minimumWidth = dp(72)
            isClickable = true
            contentDescription = label
            addView(ImageView(this@PhotoEditorActivity).apply {
                setImageResource(icon)
                setColorFilter(Palette.TEXT)
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
            })
            addView(Ui.text(this@PhotoEditorActivity, label, 12f, Palette.SUB, maxLines = 1).apply {
                setPadding(0, dp(6), 0, 0)
            })
            setOnClickListener { onClick() }
        }

    private fun buildCropPanel(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((label, value) in listOf(
            "자유" to null,
            "1:1" to 1f,
            "4:3" to 4f / 3f,
            "16:9" to 16f / 9f
        )) {
            val chip = pillChip(this, label, value == null) {
                overlay.setAspect(value)
                refreshChips(value)
            }
            chips.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(3), 0, dp(3), dp(6)) })
            aspectChips.add(chip)
        }
        box.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        })

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, 0)
        }
        buttons.addView(panelButton("취소", false) {
            spec = spec.withCrop(cropSnapshot)
            exitPanel()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(dp(3), 0, dp(3), 0)
        })
        buttons.addView(panelButton("자르기 적용", true) {
            spec = spec.withCrop(overlay.crop)
            exitPanel()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(dp(3), 0, dp(3), 0)
        })
        box.addView(buttons)
        return box
    }

    private fun buildAdjustPanel(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brightnessBar = addSlider(box, "밝기") { v -> spec = spec.withAdjust(spec.adjust.copy(brightness = v)) }
        contrastBar = addSlider(box, "대비") { v -> spec = spec.withAdjust(spec.adjust.copy(contrast = v)) }
        saturationBar = addSlider(box, "채도") { v -> spec = spec.withAdjust(spec.adjust.copy(saturation = v)) }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
        }
        buttons.addView(panelButton("취소", false) {
            spec = spec.withAdjust(adjustSnapshot)
            applyColorFilter()
            exitPanel()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(dp(3), 0, dp(3), 0)
        })
        buttons.addView(panelButton("적용", true) {
            spec = spec.withAdjust(spec.adjust)
            exitPanel()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(dp(3), 0, dp(3), 0)
        })
        box.addView(buttons)
        return box
    }

    private fun addSlider(parent: LinearLayout, label: String, onChange: (Int) -> Unit): SeekBar {
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), 0)
        }
        head.addView(Ui.text(this, label, 13f, Palette.SUB, maxLines = 1),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val value = Ui.text(this, "0", 13f, Palette.SUB_2, maxLines = 1)
        head.addView(value)
        when (label) {
            "밝기" -> brightnessValue = value
            "대비" -> contrastValue = value
            "채도" -> saturationValue = value
        }
        parent.addView(head)
        val bar = SeekBar(this).apply {
            max = 200
            progress = 100
            setPadding(dp(6), 0, dp(6), 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val v = progress - 100
                    value.text = if (v > 0) "+$v" else "$v"
                    if (fromUser) {
                        onChange(v)
                        applyColorFilter()
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        parent.addView(bar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        return bar
    }

    private fun panelButton(label: String, primary: Boolean, onClick: () -> Unit): TextView =
        Ui.text(this, label, 15f, if (primary) Color.WHITE else Palette.SUB, bold = primary).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(12), dp(14), dp(12))
            maxLines = 1
            background = roundedBackground(
                if (primary) Palette.ACCENT else Palette.SURFACE_2,
                dp(14)
            )
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun refreshChips(selected: Float?) {
        val labels = listOf("자유", "1:1", "4:3", "16:9")
        val values = listOf<Float?>(null, 1f, 4f / 3f, 16f / 9f)
        for (i in aspectChips.indices) {
            val on = values[i] == selected
            aspectChips[i].setTextColor(if (on) Color.WHITE else Palette.SUB)
            aspectChips[i].background = roundedBackground(
                if (on) Palette.ACCENT else Palette.SURFACE_2, dp(20)
            )
            aspectChips[i].contentDescription = labels[i]
        }
    }

    // ---------------------------------------------------------------- 사진 읽기·미리보기
    private fun loadSource() {
        val u = uri ?: run {
            toast("사진을 찾지 못했습니다")
            finish()
            return
        }
        Thread {
            resolveDates()
            val bmp = decode(u, PhotoRenderer.MAX_PREVIEW_SIDE)
            runOnUiThread {
                if (bmp == null) {
                    toast("사진을 열 수 없습니다")
                    finish()
                    return@runOnUiThread
                }
                source = bmp
                overlay.imageWidth = bmp.width
                overlay.imageHeight = bmp.height
                renderPreview()
            }
        }.start()
    }

    /**
     * v2.2.3 — 원본의 촬영일·수정일을 읽는다.
     *
     * MediaStore 의 `DATE_TAKEN`·`DATE_MODIFIED` 를 먼저 보고, 촬영일이 없으면
     * 파일 EXIF(`TAG_DATETIME_ORIGINAL` → `TAG_DATETIME_DIGITIZED` → `TAG_DATETIME`)를 본다.
     * 편집 화면이 넘겨받은 값은 마지막 대비값으로만 쓴다.
     */
    private fun resolveDates() {
        if (datesResolved) return
        datesResolved = true
        val u = uri ?: return
        var dateTaken = 0L
        var modified = 0L
        try {
            contentResolver.query(
                u,
                arrayOf(MediaStore.Images.Media.DATE_TAKEN, MediaStore.Images.Media.DATE_MODIFIED),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) {
                    dateTaken = c.getLong(0)
                    modified = c.getLong(1) * 1000L
                }
            }
        } catch (e: Exception) {
            // 값이 없으면 EXIF 로 넘어간다.
        }
        var original: String? = null
        var digitized: String? = null
        var dateTime: String? = null
        try {
            contentResolver.openInputStream(u)?.use { input ->
                val exif = ExifInterface(input)
                original = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                digitized = exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
                dateTime = exif.getAttribute(ExifInterface.TAG_DATETIME)
            }
        } catch (e: Exception) {
            // EXIF 가 없는 사진(PNG·스크린샷 등)도 있다.
        }
        originalModifiedAt = modified
        shotAt = EditDate.shotAt(dateTaken, original, digitized, dateTime, takenAt)
    }

    private fun decode(u: Uri, maxSide: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            val longSide = maxOf(bounds.outWidth, bounds.outHeight)
            while (longSide > 0 && longSide / (sample * 2) >= maxSide) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /** 지금 값으로 미리보기를 다시 그린다(자르기 화면에서는 자르기 전 사진을 보여 준다). */
    private fun renderPreview() {
        val src = source ?: return
        // 자르기 화면에서는 자르기만 빼고, 그 외에는 전체 값을 적용한다.
        val used = if (overlay.visibility == View.VISIBLE) spec.withCrop(CropRect.FULL) else spec
        val bmp = try {
            PhotoRenderer.render(src, used)
        } catch (e: OutOfMemoryError) {
            null
        }
        if (bmp == null) {
            toast("미리보기를 만들지 못했습니다")
            return
        }
        val old = previewBitmap
        previewBitmap = bmp
        preview.setImageBitmap(bmp)
        applyColorFilter()
        refreshOverlayRect()
        old?.recycle()
    }

    private fun applyColorFilter() {
        preview.colorFilter = if (spec.adjust.isNeutral && spec.filter.isNeutral) null
        else ColorMatrixColorFilter(spec.colorMatrix())
    }

    // ---------------------------------------------------------------- 도구 동작
    private fun rotate(degrees: Int) {
        spec = spec.withRotationAdded(degrees)
        if (overlay.visibility == View.VISIBLE) {
            // 자르기 중 회전: 사진과 자르기 영역을 함께 돌린다.
            syncOverlayImageSize()
            overlay.setCrop(spec.crop)
        }
        renderPreview()
    }

    /** 자르기 화면에 알려 줄 사진(회전·반전된) 크기. */
    private fun syncOverlayImageSize() {
        val s = source ?: return
        if (spec.rotation % 180 == 90) {
            overlay.imageWidth = s.height
            overlay.imageHeight = s.width
        } else {
            overlay.imageWidth = s.width
            overlay.imageHeight = s.height
        }
    }

    private fun flip() {
        spec = spec.withFlip()
        if (overlay.visibility == View.VISIBLE) {
            overlay.setCrop(spec.crop)
            overlay.setAspect(overlay.aspect)
        }
        renderPreview()
    }

    private fun enterCrop() {
        cropSnapshot = spec.crop
        syncOverlayImageSize()
        overlay.visibility = View.VISIBLE
        overlay.setCrop(spec.crop)
        overlay.setAspect(null)
        refreshChips(null)
        toolsPanel.visibility = View.GONE
        adjustPanel.visibility = View.GONE
        cropPanel.visibility = View.VISIBLE
        renderPreview()
    }

    private fun enterAdjust() {
        adjustSnapshot = spec.adjust
        brightnessBar.progress = spec.adjust.brightness + 100
        contrastBar.progress = spec.adjust.contrast + 100
        saturationBar.progress = spec.adjust.saturation + 100
        brightnessValue.text = labelOf(spec.adjust.brightness)
        contrastValue.text = labelOf(spec.adjust.contrast)
        saturationValue.text = labelOf(spec.adjust.saturation)
        toolsPanel.visibility = View.GONE
        cropPanel.visibility = View.GONE
        adjustPanel.visibility = View.VISIBLE
    }

    private fun labelOf(v: Int): String = if (v > 0) "+$v" else "$v"

    /** 도구 화면으로 돌아간다. */
    private fun exitPanel() {
        overlay.visibility = View.GONE
        cropPanel.visibility = View.GONE
        adjustPanel.visibility = View.GONE
        filterPanel.visibility = View.GONE
        textPanel.visibility = View.GONE
        drawPanel.visibility = View.GONE
        mosaicPanel.visibility = View.GONE
        toolsPanel.visibility = View.VISIBLE
        stampMode = ""
        overlayEdit.clearAll()
        renderPreview()
    }

    private fun resetAll() {
        spec = EditSpec()
        overlay.visibility = View.GONE
        cropPanel.visibility = View.GONE
        adjustPanel.visibility = View.GONE
        filterPanel.visibility = View.GONE
        textPanel.visibility = View.GONE
        drawPanel.visibility = View.GONE
        mosaicPanel.visibility = View.GONE
        toolsPanel.visibility = View.VISIBLE
        stampMode = ""
        overlayEdit.clearAll()
        renderPreview()
        toast("처음 상태로 되돌렸습니다")
    }

    private fun leave() {
        if (saving) return
        if (spec.isIdentity) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("편집을 그만둘까요?")
            .setMessage("저장하지 않은 편집은 사라집니다.")
            .setPositiveButton("그만두기") { _, _ ->
                setResult(RESULT_CANCELED)
                finish()
            }
            .setNegativeButton("계속 편집", null)
            .show()
    }

    // ---------------------------------------------------------------- 저장
    private fun askSave() {
        if (saving) return
        val where = EditNames.copyFolder(relPath).trimEnd('/')
        AlertDialog.Builder(this)
            .setTitle("저장")
            .setMessage(
                "사본으로 저장하면 원본은 그대로 두고 '${EditNames.copyName(displayName)}' 을(를) " +
                    "'$where' 에 저장합니다.\n\n" +
                    "원본 덮어쓰기를 고르면 지금 사진 파일이 편집한 사진으로 바뀝니다."
            )
            .setPositiveButton("사본으로 저장") { _, _ -> save(copy = true) }
            .setNeutralButton("원본 덮어쓰기") { _, _ -> save(copy = false) }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun save(copy: Boolean) {
        if (saving) return
        if (!copy && Build.VERSION.SDK_INT < 29 &&
            checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_WRITE_PERMISSION)
            pendingOverwriteAsk = true
            return
        }
        if (!copy && Build.VERSION.SDK_INT >= 30) {
            val u = uri ?: return
            try {
                val pi = MediaStore.createWriteRequest(contentResolver, listOf(u))
                startIntentSenderForResult(pi.intentSender, REQ_OVERWRITE, null, 0, 0, 0)
                return
            } catch (e: Exception) {
                toast("이 사진을 덮어쓸 수 없습니다: ${e.message}")
                return
            }
        }
        performSave(copy)
    }

    private var pendingOverwriteAsk = false

    private fun performSave(copy: Boolean) {
        val u = uri ?: return
        val snapshot = spec
        saving = true
        busy.visibility = View.VISIBLE
        Thread {
            resolveDates()
            val full = decode(u, PhotoRenderer.MAX_SAVE_SIDE)
            if (full == null) {
                runOnUiThread {
                    saving = false
                    busy.visibility = View.GONE
                    toast("사진을 다시 읽지 못했습니다")
                }
                return@Thread
            }
            var drawn: Bitmap? = null
            try {
                drawn = PhotoRenderer.render(
                    full,
                    snapshot,
                    ColorMatrixColorFilter(snapshot.colorMatrix())
                )
                val result = if (copy) writeCopy(drawn) else writeOver(drawn)
                runOnUiThread {
                    saving = false
                    busy.visibility = View.GONE
                    when {
                        result == null -> toast("저장하지 못했습니다")
                        !copy -> {
                            toast("원본을 편집한 사진으로 바꿨습니다")
                            setResult(RESULT_OK)
                            finish()
                        }
                        else -> {
                            toast("사본을 저장했습니다 (${EditNames.bytesLabel(result.first)})")
                            setResult(RESULT_OK, Intent().putExtra(EXTRA_NEW_ID, result.second))
                            finish()
                        }
                    }
                }
            } catch (e: OutOfMemoryError) {
                runOnUiThread {
                    saving = false
                    busy.visibility = View.GONE
                    toast("사진이 너무 커서 저장하지 못했습니다")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    saving = false
                    busy.visibility = View.GONE
                    toast("저장하지 못했습니다: ${e.message}")
                }
            } finally {
                drawn?.recycle()
                full.recycle()
            }
        }.start()
    }

    /** 사본 저장 — 원본은 그대로. (저장한 바이트 수, MediaStore id) */
    private fun writeCopy(bmp: Bitmap): Pair<Int, Long>? {
        val folder = EditNames.copyFolder(relPath)
        // 원본 폴더가 MediaStore 공용 폴더가 아니면(SD 카드의 '지미정리/…' 등)
        // Pictures/JimiGallery 로 한 번 더 시도한다.
        val candidates = listOf(folder, EditNames.FALLBACK_FOLDER).distinct()
        var lastError: Exception? = null
        for (target in candidates) {
            try {
                val saved = insertCopy(bmp, target)
                if (saved != null) return saved
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (lastError != null) throw lastError
        return null
    }

    private fun insertCopy(bmp: Bitmap, folder: String): Pair<Int, Long>? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, EditNames.copyName(displayName))
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            if (shotAt > 0) put(MediaStore.Images.Media.DATE_TAKEN, shotAt)
            put(MediaStore.Images.Media.DATE_MODIFIED, EditDate.modifiedSeconds(originalModifiedAt, System.currentTimeMillis()))
        }
        val collection = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val target = contentResolver.insert(collection, values) ?: return null
        contentResolver.openOutputStream(target)?.use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
            out.flush()
        } ?: return null
        if (Build.VERSION.SDK_INT >= 29) {
            contentResolver.update(target, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
        }
        // v2.2.3 — 저장한 시각이 아니라 원본 촬영일로 남긴다.
        applyOriginalDates(target)
        val id = try { ContentUris.parseId(target) } catch (e: Exception) { -1L }
        val size = contentResolver.query(
            target, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L } ?: 0L
        return (if (size > 0) size.toInt() else bmp.byteCount) to id
    }

    /** 원본 덮어쓰기 — 같은 파일에 다시 쓴다(EXIF 는 새로 쓰지 않는다). */
    private fun writeOver(bmp: Bitmap): Pair<Int, Long>? {
        val u = uri ?: return null
        try {
            contentResolver.openOutputStream(u, "wt")?.use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
                out.flush()
            } ?: return null
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT >= 30) {
                // 위에서 이미 허용을 받았는데도 막히면 알린다.
            }
            return null
        }
        // v2.2.3 — 사진을 다시 쓰면 EXIF 촬영일이 사라지고 MediaStore 가 '오늘'로 바꿔 버린다.
        // 원본에서 읽어 둔 촬영일·수정일을 파일과 MediaStore 양쪽에 다시 새긴다.
        applyOriginalDates(u)
        val size = contentResolver.query(
            u, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L } ?: 0L
        return (if (size > 0) size.toInt() else bmp.byteCount) to photoId
    }

    /**
     * v2.2.3 — 원본 촬영일·수정일을 저장한 파일에 다시 적는다.
     *
     * ① 파일 EXIF 에 `TAG_DATETIME_ORIGINAL`·`TAG_DATETIME_DIGITIZED` 를 새긴다(다른 EXIF 는 그대로).
     * ② MediaStore 의 `DATE_TAKEN`·`DATE_MODIFIED` 도 원본 값으로 돌려 놓는다.
     * 촬영일을 모르면(EXIF 도 DATE_TAKEN 도 없는 사진) 수정일만 원래대로 돌려 정렬 자리를 지킨다.
     */
    private fun applyOriginalDates(u: Uri) {
        if (shotAt > 0) restoreExifDate(u)
        val values = ContentValues()
        if (shotAt > 0) values.put(MediaStore.Images.Media.DATE_TAKEN, shotAt)
        values.put(
            MediaStore.Images.Media.DATE_MODIFIED,
            EditDate.modifiedSeconds(originalModifiedAt, System.currentTimeMillis())
        )
        runCatching { contentResolver.update(u, values, null, null) }
    }

    /** 파일에 원본 촬영일(EXIF)을 다시 새긴다. 못 새겨도 MediaStore 날짜는 [applyOriginalDates] 가 고친다. */
    private fun restoreExifDate(u: Uri) {
        val text = EditDate.formatExif(shotAt) ?: return
        try {
            contentResolver.openFileDescriptor(u, "rw")?.use { pfd ->
                val exif = ExifInterface(pfd.fileDescriptor)
                exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, text)
                exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, text)
                exif.saveAttributes()
            }
        } catch (e: Exception) {
            // EXIF 쓰기를 지원하지 않는 기기·형식이면 MediaStore 값으로만 지킨다.
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_OVERWRITE) {
            if (resultCode == RESULT_OK) {
                performSave(copy = false)
            } else {
                toast("취소했습니다")
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_WRITE_PERMISSION) {
            val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            if (ok) {
                if (pendingOverwriteAsk) performSave(copy = false)
            } else {
                toast("원본을 덮어쓰려면 저장 권한이 필요합니다")
            }
            pendingOverwriteAsk = false
        }
    }

    // ---------------------------------------------------------------- v2.2.0 필터
    private val filterChips = ArrayList<TextView>()

    private fun buildFilterPanel(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        filterChips.clear()
        for ((i, preset) in com.kimdongyun.jimigallery.core.FilterPreset.ALL.withIndex()) {
            val on = i == spec.filterIndex
            val chip = pillChip(this, preset.name, on) {
                spec = spec.withFilter(i)
                renderPreview()
                refreshFilterChips()
            }
            chips.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(3), 0, dp(3), dp(6)) })
            filterChips.add(chip)
        }
        box.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        })
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, 0)
        }
        buttons.addView(panelButton("되돌리기", false) {
            spec = spec.withFilter(0)
            renderPreview()
            refreshFilterChips()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(dp(3), 0, dp(3), 0)
        })
        buttons.addView(panelButton("적용", true) { exitPanel() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(3), 0, dp(3), 0)
            })
        box.addView(buttons)
        return box
    }

    private fun refreshFilterChips() {
        val presets = com.kimdongyun.jimigallery.core.FilterPreset.ALL
        for (i in filterChips.indices) {
            val on = i == spec.filterIndex
            filterChips[i].setTextColor(if (on) Color.WHITE else Palette.SUB)
            filterChips[i].background = roundedBackground(
                if (on) Palette.ACCENT else Palette.SURFACE_2, dp(20)
            )
            filterChips[i].contentDescription = presets[i].name
        }
    }

    private fun enterFilter() {
        showOnly(filterPanel)
        stampMode = ""
        overlayEdit.clearAll()
        refreshFilterChips()
        renderPreview()
    }

    // ---------------------------------------------------------------- v2.2.0 글자
    private lateinit var textSizeBar: SeekBar

    private fun buildTextPanel(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textInput = EditText(this).apply {
            hint = "넣을 글자 (예: 우리 가족)"
            textSize = 15f
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.SUB_2)
            maxLines = 2
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundedBackground(Palette.SURFACE_2, dp(12))
            inputType = android.text.InputType.TYPE_CLASS_TEXT
        }
        box.addView(textInput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(6) })

        box.addView(colorChips())
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), 0)
        }
        head.addView(Ui.text(this, "글자 크기", 13f, Palette.SUB, maxLines = 1),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        textSizeBar = SeekBar(this).apply {
            max = 100
            progress = 35
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    stampTextSize = (0.04f + progress / 100f * 0.20f)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        head.addView(textSizeBar)
        box.addView(head)

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, 0)
        }
        buttons.addView(panelButton("취소", false) {
            if (spec.texts.isNotEmpty()) {
                spec = spec.copy(texts = spec.texts.dropLast(1))
                renderPreview()
            }
            exitPanel()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(dp(3), 0, dp(3), 0)
        })
        buttons.addView(panelButton("넣기", true) { addTextStamp() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(3), 0, dp(3), 0)
            })
        box.addView(buttons)
        return box
    }

    private fun colorChips(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, dp(2))
        }
        for (c in com.kimdongyun.jimigallery.core.StampColors.ALL) {
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply {
                    setMargins(dp(4), dp(2), dp(4), dp(2))
                }
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(c)
                    setStroke(dp(2), if (c == stampColor) Palette.ACCENT else Palette.alpha(Color.WHITE, 0.35f))
                }
                isClickable = true
                contentDescription = com.kimdongyun.jimigallery.core.StampColors.name(c)
                setOnClickListener {
                    stampColor = c
                    updateColorDots(row)
                }
            }
            row.addView(dot)
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    private fun updateColorDots(row: View) {
        val colors = com.kimdongyun.jimigallery.core.StampColors.ALL
        if (row !is android.view.ViewGroup) return
        for (i in 0 until row.childCount) {
            val c = colors.getOrNull(i) ?: continue
            (row.getChildAt(i).background as? android.graphics.drawable.GradientDrawable)?.setStroke(
                dp(2), if (c == stampColor) Palette.ACCENT else Palette.alpha(Color.WHITE, 0.35f)
            )
            row.getChildAt(i).invalidate()
        }
    }

    private fun addTextStamp() {
        val value = textInput.text.toString().trim()
        if (value.isEmpty()) {
            toast("넣을 글자를 적어 주세요")
            return
        }
        spec = spec.withTextAdded(
            com.kimdongyun.jimigallery.core.TextStamp(
                text = value,
                x = 0.5f,
                y = 0.5f,
                size = stampTextSize,
                color = stampColor
            )
        )
        renderPreview()
        // 넣은 뒤에는 손가락으로 끌어 자리를 옮길 수 있다.
        stampMode = MODE_TEXT
        overlayEdit.text = value
        overlayEdit.textX = 0.5f
        overlayEdit.textY = 0.5f
        overlayEdit.textSize = stampTextSize
        overlayEdit.textColor = stampColor
        overlayEdit.showText = true
        overlayEdit.invalidate()
        toast("글자를 넣었습니다 · 사진 위를 끌어 자리를 옮기세요")
    }

    private fun enterText() {
        showOnly(textPanel)
        stampMode = MODE_TEXT
        overlayEdit.clearAll()
    }

    // ---------------------------------------------------------------- v2.2.0 그리기
    private fun buildDrawPanel(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(colorChips())
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), 0)
        }
        head.addView(Ui.text(this, "굵기", 13f, Palette.SUB, maxLines = 1),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(SeekBar(this).apply {
            max = 100
            progress = 20
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    brushWidth = 0.004f + progress / 100f * 0.05f
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
        box.addView(head)
        box.addView(Ui.text(this, "사진 위에 손가락으로 그리세요.", 12f, Palette.SUB_2).apply {
            setPadding(dp(4), dp(2), 0, 0)
        })
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, 0)
        }
        buttons.addView(panelButton("한 획 지우기", false) {
            spec = spec.withLastStampRemoved()
            renderPreview()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(dp(3), 0, dp(3), 0)
        })
        buttons.addView(panelButton("적용", true) { exitPanel() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(3), 0, dp(3), 0)
            })
        box.addView(buttons)
        return box
    }

    private fun enterDraw() {
        showOnly(drawPanel)
        stampMode = MODE_DRAW
        overlayEdit.clearAll()
        overlayEdit.strokeColor = stampColor
        overlayEdit.strokeWidth = brushWidth
        toast("사진 위에 손가락으로 그리세요")
    }

    // ---------------------------------------------------------------- v2.2.0 모자이크
    private fun buildMosaicPanel(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(Ui.text(this, "가릴 곳(얼굴·번호판 등)을 손가락으로 네모로 끌어 보세요.", 13f, Palette.SUB).apply {
            setPadding(dp(4), dp(2), dp(4), dp(6))
            Ui.lineSpacing(this, 2f)
        })
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, 0)
        }
        buttons.addView(panelButton("하나 지우기", false) {
            spec = spec.withLastStampRemoved()
            renderPreview()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(dp(3), 0, dp(3), 0)
        })
        buttons.addView(panelButton("적용", true) { exitPanel() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(3), 0, dp(3), 0)
            })
        box.addView(buttons)
        return box
    }

    private fun enterMosaic() {
        showOnly(mosaicPanel)
        stampMode = MODE_MOSAIC
        overlayEdit.clearAll()
        toast("가릴 곳을 네모로 끌어 주세요")
    }

    // ---------------------------------------------------------------- v2.2.0 손짓
    private fun showOnly(panel: View) {
        overlay.visibility = View.GONE
        toolsPanel.visibility = View.GONE
        cropPanel.visibility = View.GONE
        adjustPanel.visibility = View.GONE
        filterPanel.visibility = View.GONE
        textPanel.visibility = View.GONE
        drawPanel.visibility = View.GONE
        mosaicPanel.visibility = View.GONE
        panel.visibility = View.VISIBLE
    }

    /** 사진이 화면에 실제로 그려지는 사각형(FIT_CENTER). */
    private fun imageRect(): RectF {
        val r = RectF()
        val d = preview.drawable
        val vw = stage.width.toFloat()
        val vh = stage.height.toFloat()
        if (d == null || d.intrinsicWidth <= 0 || d.intrinsicHeight <= 0 || vw <= 1f || vh <= 1f) {
            return r.apply { set(0f, 0f, vw, vh) }
        }
        val bw = d.intrinsicWidth.toFloat()
        val bh = d.intrinsicHeight.toFloat()
        val s = minOf(vw / bw, vh / bh)
        val w = bw * s
        val h = bh * s
        r.set((vw - w) / 2f, (vh - h) / 2f, (vw + w) / 2f, (vh + h) / 2f)
        return r
    }

    private fun refreshOverlayRect() {
        overlayEdit.imageRect = imageRect()
        overlayEdit.invalidate()
    }

    private fun attachStampGestures() {
        stage.setOnTouchListener { _, e ->
            when (stampMode) {
                MODE_DRAW -> handleDrawTouch(e)
                MODE_MOSAIC -> handleMosaicTouch(e)
                MODE_TEXT -> handleTextTouch(e)
                else -> false
            }
        }
        stage.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> refreshOverlayRect() }
    }

    private val strokePoints = ArrayList<Float>()

    private fun handleDrawTouch(e: android.view.MotionEvent): Boolean {
        val rect = imageRect()
        if (rect.width() <= 1f) return false
        val nx = ((e.x - rect.left) / rect.width()).coerceIn(0f, 1f)
        val ny = ((e.y - rect.top) / rect.height()).coerceIn(0f, 1f)
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                strokePoints.clear()
                strokePoints.add(nx)
                strokePoints.add(ny)
                overlayEdit.imageRect = rect
                overlayEdit.strokeColor = stampColor
                overlayEdit.strokeWidth = brushWidth
                overlayEdit.stroke = strokePoints
                overlayEdit.invalidate()
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                strokePoints.add(nx)
                strokePoints.add(ny)
                overlayEdit.stroke = strokePoints
                overlayEdit.invalidate()
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                if (strokePoints.size >= 4) {
                    spec = spec.withStrokeAdded(
                        com.kimdongyun.jimigallery.core.DrawStroke(strokePoints.toList(), stampColor, brushWidth)
                    )
                    renderPreview()
                }
                strokePoints.clear()
                overlayEdit.clearStroke()
            }
        }
        return true
    }

    private var mosaicStartX = 0f
    private var mosaicStartY = 0f

    private fun handleMosaicTouch(e: android.view.MotionEvent): Boolean {
        val rect = imageRect()
        if (rect.width() <= 1f) return false
        val nx = ((e.x - rect.left) / rect.width()).coerceIn(0f, 1f)
        val ny = ((e.y - rect.top) / rect.height()).coerceIn(0f, 1f)
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                mosaicStartX = nx
                mosaicStartY = ny
                overlayEdit.imageRect = rect
                overlayEdit.mosaic = RectF(nx, ny, nx, ny)
                overlayEdit.invalidate()
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                overlayEdit.mosaic = RectF(
                    minOf(mosaicStartX, nx), minOf(mosaicStartY, ny),
                    maxOf(mosaicStartX, nx), maxOf(mosaicStartY, ny)
                )
                overlayEdit.invalidate()
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                val region = com.kimdongyun.jimigallery.core.MosaicRegion.between(
                    mosaicStartX, mosaicStartY, nx, ny
                )
                if (region.isUsable) {
                    spec = spec.withMosaicAdded(region)
                    renderPreview()
                }
                overlayEdit.mosaic = null
                overlayEdit.invalidate()
            }
        }
        return true
    }

    private var textDragDx = 0f
    private var textDragDy = 0f

    private fun handleTextTouch(e: android.view.MotionEvent): Boolean {
        val rect = imageRect()
        if (rect.width() <= 1f) return false
        val last = spec.texts.lastOrNull()
        val curX = overlayEdit.textX
        val curY = overlayEdit.textY
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                touchStartX = e.x
                textDragDx = e.x - (rect.left + curX * rect.width())
                textDragDy = e.y - (rect.top + curY * rect.height())
                overlayEdit.imageRect = rect
                overlayEdit.showText = last != null
                overlayEdit.invalidate()
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (last == null) return true
                overlayEdit.textX = ((e.x - textDragDx - rect.left) / rect.width()).coerceIn(0.02f, 0.98f)
                overlayEdit.textY = ((e.y - textDragDy - rect.top) / rect.height()).coerceIn(0.02f, 0.98f)
                overlayEdit.invalidate()
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                if (last != null && overlayEdit.showText) {
                    val moved = last.movedTo(overlayEdit.textX, overlayEdit.textY)
                    spec = spec.copy(texts = spec.texts.dropLast(1) + moved)
                    renderPreview()
                    toast("글자 자리를 옮겼습니다")
                }
            }
        }
        return true
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
