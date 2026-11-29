package com.kimdongyun.jimigallery

import android.app.AlertDialog
import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.kimdongyun.jimigallery.core.ExifText
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.TextUtil
import com.kimdongyun.jimigallery.core.TrashLog
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 사진·동영상 전체화면 보기 v2.0.0.
 *
 * - 좌우로 밀어 이전/다음(사진은 두 손가락 핀치 줌·두 번 탭 확대).
 * - 아래로 밀어 닫기, 위로 밀어 정보(EXIF) 보기.
 * - 동영상은 내장 플레이어로 재생(재생/일시정지·시크바·음소거·시간).
 * - 아래 떠 있는 버튼: 즐겨찾기 · 공유 · 휴지통 · 폴더 이동/이름 변경 · 정보.
 */
class PhotoActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_ID = "photo_id"
        private const val EXTRA_IDS = "photo_ids"
        private const val REQ_WRITE = 203
        private const val REQ_DELETE = 201
        private const val REQ_EDIT = 204

        fun start(activity: ComponentActivity, photoId: Long, ids: List<Long>, requestCode: Int) {
            val i = Intent(activity, PhotoActivity::class.java)
            i.putExtra(EXTRA_ID, photoId)
            i.putExtra(EXTRA_IDS, ids.toLongArray())
            activity.startActivityForResult(i, requestCode)
        }
    }

    private lateinit var prefs: AppPrefs
    private lateinit var repo: PhotoRepository
    private var list: List<PhotoInfo> = emptyList()
    private var index = 0
    private var changed = false

    private lateinit var root: FrameLayout
    private lateinit var pagerBox: FrameLayout
    private lateinit var zoom: ZoomImageView
    private lateinit var video: VideoPlayerView
    private lateinit var topBar: View
    private lateinit var bottomBar: View
    private lateinit var titleText: TextView
    private lateinit var counterText: TextView
    private lateinit var heart: ImageView
    private var chromeVisible = true

    private var pendingWriteValues: ContentValues? = null
    private var pendingWriteUri: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AppPrefs(this)
        repo = PhotoRepository(this)
        window.setBackgroundDrawableResource(android.R.color.black)
        val targetId = intent.getLongExtra(EXTRA_ID, -1L)
        val ids = intent.getLongArrayExtra(EXTRA_IDS)?.toSet() ?: emptySet()

        setContentView(buildUi())
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finishWithResult()
        })

        Thread {
            val all = repo.loadMedia()
            val picked = if (ids.isEmpty()) all else all.filter { ids.contains(it.id) }
            runOnUiThread {
                list = picked
                index = picked.indexOfFirst { it.id == targetId }.coerceAtLeast(0)
                if (picked.isEmpty()) {
                    titleText.text = "사진을 찾지 못했습니다"
                } else {
                    applyViewer()
                }
            }
        }.start()
    }

    // ---------------------------------------------------------------- 화면
    private fun buildUi(): View {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        pagerBox = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        zoom = ZoomImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            onTap = { setChrome(!chromeVisible) }
            onSwipe = { dx, dy, _, _ ->
                when {
                    Math.abs(dy) > Math.abs(dx) && dy < -60f * resources.displayMetrics.density -> {
                        showInfo()
                        true
                    }
                    dx < 0 -> {
                        if (index < list.size - 1) {
                            goTo(index + 1)
                            true
                        } else {
                            toast("마지막 사진입니다")
                            false
                        }
                    }
                    dx > 0 -> {
                        if (index > 0) {
                            goTo(index - 1)
                            true
                        } else {
                            toast("첫 사진입니다")
                            false
                        }
                    }
                    else -> false
                }
            }
            onDismissDrag = { progress ->
                root.setBackgroundColor(Color.argb((255 * (1f - progress.coerceIn(0f, 1f) * 0.9f)).toInt(), 0, 0, 0))
                topBar.alpha = 1f - progress.coerceIn(0f, 1f)
                bottomBar.alpha = 1f - progress.coerceIn(0f, 1f)
            }
            onDismissEnd = { close ->
                if (close > 0.5f) dismissAnimated()
                else {
                    zoom.translationY = 0f
                    zoom.animate().translationY(0f).setDuration(120L).start()
                    root.setBackgroundColor(Color.BLACK)
                    topBar.alpha = if (chromeVisible) 1f else 0f
                    bottomBar.alpha = if (chromeVisible) 1f else 0f
                }
            }
        }
        pagerBox.addView(zoom)

        video = VideoPlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
            onSwipe = { dir ->
                if (dir < 0f) {
                    if (index < list.size - 1) goTo(index + 1) else toast("마지막 사진입니다")
                } else {
                    if (index > 0) goTo(index - 1) else toast("첫 사진입니다")
                }
            }
        }
        pagerBox.addView(video)
        root.addView(pagerBox)

        // 위쪽: 뒤로 + 이름/장수
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(10), dp(10), dp(10))
            background = topFade()
        }
        top.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setPadding(dp(11), dp(11), dp(11), dp(11))
            contentDescription = "닫기"
            setOnClickListener { finishWithResult() }
        })
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), 0, dp(8), 0)
        }
        titleText = TextView(this).apply {
            text = ""
            textSize = 15f
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        }
        counterText = TextView(this).apply {
            text = ""
            textSize = 12f
            setTextColor(Color.parseColor("#D0D0D6"))
            maxLines = 1
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        }
        titles.addView(titleText)
        titles.addView(counterText)
        top.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        topBar = top
        val topLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.TOP }
        root.addView(top, topLp)

        // 아래: 떠 있는 알약 버튼(즐겨찾기·공유·휴지통·이동/이름·정보)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = roundedBackground(Color.parseColor("#D9121214"), dp(26), Color.parseColor("#26FFFFFF"))
        }
        heart = iconAction(R.drawable.ic_heart, "즐겨찾기") { toggleFavorite() }
        bar.addView(heart)
        bar.addView(iconAction(R.drawable.ic_tune, "편집") { openEditor() })
        bar.addView(iconAction(R.drawable.ic_share, "공유") { shareCurrent() })
        bar.addView(iconAction(R.drawable.ic_trash, "휴지통") { trashCurrent() })
        bar.addView(iconAction(R.drawable.ic_edit, "폴더 이동·이름 변경") { showEditMenu() })
        bar.addView(iconAction(R.drawable.ic_info, "정보") { showInfo() })
        bottomBar = bar
        val barLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(26)
        }
        root.addView(bar, barLp)
        return root
    }

    private fun iconAction(res: Int, description: String, onClick: () -> Unit): ImageView =
        ImageView(this).apply {
            setImageResource(res)
            setColorFilter(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                setMargins(dp(2), 0, dp(2), 0)
            }
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = description
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun setChrome(visible: Boolean) {
        chromeVisible = visible
        topBar.animate().alpha(if (visible) 1f else 0f).setDuration(160L).start()
        bottomBar.animate().alpha(if (visible) 1f else 0f).setDuration(160L).start()
        topBar.visibility = View.VISIBLE
        bottomBar.visibility = View.VISIBLE
    }

    // ---------------------------------------------------------------- 표시
    private fun applyViewer() {
        val p = list.getOrNull(index) ?: return
        titleText.text = p.name
        counterText.text = buildString {
            append("${index + 1} / ${list.size}")
            if (p.isVideo) append(" · 동영상")
            append(" · ")
            append(TextUtil.formatDate(p.time, "yyyy.M.d a h:mm"))
        }
        updateHeart(p)

        if (p.isVideo) {
            zoom.visibility = View.GONE
            zoom.setBitmap(null)
            video.visibility = View.VISIBLE
            video.open(Uri.parse(p.uriString), p.mime)
        } else {
            video.pause()
            video.release()
            video.visibility = View.GONE
            zoom.visibility = View.VISIBLE
            val w = resources.displayMetrics.widthPixels
            val h = resources.displayMetrics.heightPixels
            Thread {
                val bmp = loadBitmap(p, w, h)
                runOnUiThread {
                    zoom.setBitmap(bmp)
                    if (bmp == null) toast("사진을 열 수 없습니다")
                }
            }.start()
        }
        setChrome(true)
    }

    private fun updateHeart(p: PhotoInfo) {
        val on = prefs.isFavorite(p.id)
        heart.setImageResource(if (on) R.drawable.ic_heart_filled else R.drawable.ic_heart)
        heart.setColorFilter(if (on) Palette.STAR else Color.WHITE)
        heart.contentDescription = if (on) "즐겨찾기 해제" else "즐겨찾기"
    }

    /** 이동 애니메이션과 함께 이전/다음으로. */
    private fun goTo(newIndex: Int) {
        if (newIndex !in list.indices) return
        val w = pagerBox.width.toFloat().coerceAtLeast(1f)
        val dir = if (newIndex > index) 1 else -1
        pagerBox.animate().translationX(-dir * w).alpha(0.2f).setDuration(150L).withEndAction {
            video.release()
            video.visibility = View.GONE
            index = newIndex
            pagerBox.translationX = dir * w * 0.28f
            pagerBox.alpha = 0f
            applyViewer()
            pagerBox.animate().translationX(0f).alpha(1f).setDuration(180L).start()
        }.start()
    }

    private fun dismissAnimated() {
        pagerBox.animate().translationY(pagerBox.height.toFloat()).alpha(0f).setDuration(180L).withEndAction {
            finishWithResult()
        }.start()
        root.animate().alpha(0f).setDuration(200L).start()
    }

    private fun loadBitmap(p: PhotoInfo, targetW: Int, targetH: Int): Bitmap? {
        return try {
            val uri = Uri.parse(p.uriString)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            val longSide = maxOf(bounds.outWidth, bounds.outHeight)
            val target = maxOf(targetW, targetH) * 2
            while (longSide > 0 && longSide / (sample * 2) >= target) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    // ---------------------------------------------------------------- 편집
    private fun openEditor() {
        val p = list.getOrNull(index) ?: return
        if (p.isVideo) {
            toast("동영상은 편집할 수 없습니다")
            return
        }
        video.pause()
        PhotoEditorActivity.start(this, p, REQ_EDIT)
    }

    /** 편집 결과 — 사본이면 그 사본으로, 덮어쓰기면 지금 사진을 새로 읽어 보여 준다. */
    private fun afterEditResult(newId: Long) {
        changed = true
        if (newId > 0) {
            Thread {
                val fresh = runCatching { repo.loadMediaByIds(listOf(newId)).firstOrNull() }.getOrNull()
                runOnUiThread {
                    if (fresh != null) {
                        list = list + fresh
                        index = list.size - 1
                        applyViewer()
                    } else {
                        applyViewer()
                    }
                }
            }.start()
        } else {
            val cur = list.getOrNull(index)
            if (cur != null) afterEdit(cur, "사진을 새로 읽었습니다") else applyViewer()
        }
    }

    // ---------------------------------------------------------------- 동작
    private fun toggleFavorite() {
        val p = list.getOrNull(index) ?: return
        prefs.toggleFavorite(p.id)
        changed = true
        updateHeart(p)
        toast(if (prefs.isFavorite(p.id)) "즐겨찾기에 넣었습니다" else "즐겨찾기에서 뺐습니다")
    }

    private fun shareCurrent() {
        val p = list.getOrNull(index) ?: return
        val uri = Uri.parse(p.uriString)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = p.mime.ifBlank { if (p.isVideo) "video/*" else "image/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri("사진", uri)
        }
        try {
            startActivity(Intent.createChooser(intent, "공유"))
        } catch (e: Exception) {
            toast("공유할 앱을 찾지 못했습니다")
        }
    }

    /** 삭제 대신 앱 휴지통으로 — 30일 동안 복원할 수 있다. */
    private fun trashCurrent() {
        val p = list.getOrNull(index) ?: return
        AlertDialog.Builder(this)
            .setTitle("휴지통으로 옮길까요?")
            .setMessage("${p.name}\n30일 동안 복원할 수 있습니다. 파일은 지워지지 않고 갤러리에서만 감춥니다.")
            .setPositiveButton("휴지통으로") { _, _ ->
                prefs.addToTrash(listOf(TrashLog.from(p, System.currentTimeMillis())))
                changed = true
                toast("휴지통으로 옮겼습니다")
                list = list.filter { it.id != p.id }
                if (list.isEmpty()) finishWithResult()
                else {
                    if (index >= list.size) index = list.size - 1
                    applyViewer()
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // ---------------------------------------------------------------- 정보(EXIF)
    private fun showInfo() {
        val p = list.getOrNull(index) ?: return
        video.pause()
        val sheet = SlideUpSheet(this)
        sheet.title(if (p.isVideo) "동영상 정보" else "사진 정보")
            .subtitle(p.name)
        val rows = ArrayList<Pair<String, String>>()
        rows.add("촬영 일시" to TextUtil.formatDate(p.time, "yyyy년 M월 d일 (E) a h:mm"))
        if (p.isVideo) {
            ExifText.duration(p.durationMs)?.let { rows.add("길이" to it) }
        }
        ExifText.resolution(p.width, p.height)?.let { rows.add("해상도" to it) }
        rows.add("파일 크기" to TextUtil.formatBytes(p.size))
        rows.add("저장 경로" to (p.relPath.ifBlank { p.bucket }))
        rows.add("폴더" to p.bucket)
        rows.add("형식" to p.mime)
        var gps: DoubleArray? = null
        if (!p.isVideo) {
            val exif = readExif(p)
            if (exif != null) {
                val taken = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                if (!taken.isNullOrBlank()) rows.add("EXIF 촬영" to prettifyExifDate(taken))
                ExifText.camera(
                    exif.getAttribute(ExifInterface.TAG_MAKE),
                    exif.getAttribute(ExifInterface.TAG_MODEL)
                )?.let { rows.add("카메라" to it) }
                ExifText.aperture(exif.getAttribute(ExifInterface.TAG_F_NUMBER))
                    ?.let { rows.add("조리개" to it) }
                ExifText.exposure(exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME))
                    ?.let { rows.add("셔터 속도" to it) }
                ExifText.iso(exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS))
                    ?.let { rows.add("ISO" to it) }
                ExifText.focalLength(exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH))
                    ?.let { rows.add("초점 거리" to it) }
                gps = readGps(exif)
                ExifText.gps(gps?.getOrNull(0), gps?.getOrNull(1))?.let { rows.add("위치(GPS)" to it) }
            }
        }
        for ((label, value) in rows) {
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(9), 0, dp(9))
            }
            line.addView(Ui.text(this, label, 12f, Palette.SUB_2))
            line.addView(Ui.text(this, value, 15f, Palette.TEXT).apply {
                setPadding(0, dp(2), 0, 0)
                Ui.lineSpacing(this, 2f)
            })
            sheet.content(line)
            sheet.content(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
                setBackgroundColor(Palette.alpha(Color.WHITE, 0.06f))
            })
        }
        if (gps != null) {
            val lat = gps[0]
            val lon = gps[1]
            sheet.row(R.drawable.ic_info, "지도에서 보기", "${ExifText.gps(lat, lon)}", Palette.ACCENT) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon")))
                } catch (e: Exception) {
                    toast("지도 앱을 열지 못했습니다")
                }
            }
        }
        sheet.row(R.drawable.ic_share, "정보 복사", "사진 정보를 글자로 복사합니다") {
            val sb = StringBuilder()
            for ((label, value) in rows) sb.append(label).append(": ").append(value).append("\n")
            val cm = getSystemService(CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("사진 정보", sb.toString().trim()))
            toast("복사했습니다")
        }
        sheet.show()
    }

    /** EXIF 의 위·경도 문자열(도/분/초)을 십진수로. */
    private fun readGps(exif: ExifInterface): DoubleArray? {
        val lat = exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE) ?: return null
        val lon = exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE) ?: return null
        val latRef = exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE_REF)
        val lonRef = exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF)
        val l = dms(lat) ?: return null
        val g = dms(lon) ?: return null
        return doubleArrayOf(
            if (latRef.equals("S", true)) -l else l,
            if (lonRef.equals("W", true)) -g else g
        )
    }

    /** `37/1,38/1,5870/100` 꼴을 십진수로. */
    private fun dms(raw: String): Double? {
        val parts = raw.split(",").map { it.trim() }
        if (parts.size < 3) return null
        fun num(v: String): Double? {
            val slash = v.indexOf('/')
            return if (slash > 0) {
                val a = v.substring(0, slash).toDoubleOrNull() ?: return null
                val b = v.substring(slash + 1).toDoubleOrNull() ?: return null
                if (b == 0.0) null else a / b
            } else v.toDoubleOrNull()
        }
        val d = num(parts[0]) ?: return null
        val m = num(parts[1]) ?: return null
        val s = num(parts[2]) ?: return null
        return ExifText.dmsToDecimal(d, m, s, false)
    }

    private fun readExif(p: PhotoInfo): ExifInterface? {
        return try {
            val input: InputStream = contentResolver.openInputStream(Uri.parse(p.uriString)) ?: return null
            input.use { ExifInterface(it) }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    private fun prettifyExifDate(raw: String): String {
        return try {
            val parsed = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.KOREA).parse(raw)
            if (parsed == null) raw else SimpleDateFormat("yyyy년 M월 d일 a h:mm", Locale.KOREA).format(Date(parsed.time))
        } catch (e: Exception) {
            raw
        }
    }

    // ---------------------------------------------------------------- 이동·이름 변경
    private fun showEditMenu() {
        val p = list.getOrNull(index) ?: return
        video.pause()
        val sheet = SlideUpSheet(this)
        sheet.title("사진 정리")
            .subtitle("${p.name}\nAndroid 11 이상에서 폴더·이름을 바꿀 수 있습니다. 확인창이 나오면 '허용'을 눌러 주세요.")
            .row(R.drawable.ic_folder, "폴더로 옮기기", p.relPath.ifBlank { p.bucket }) { chooseFolder(p) }
            .row(R.drawable.ic_edit, "이름 바꾸기", p.name) { renamePhoto(p) }
            .row(R.drawable.ic_trash, "휴지통으로", "30일 동안 복원할 수 있습니다", Palette.DANGER) { trashCurrent() }
        sheet.show()
    }

    private fun chooseFolder(p: PhotoInfo) {
        if (Build.VERSION.SDK_INT < 29) {
            toast("폴더 이동은 Android 10 이상에서 됩니다")
            return
        }
        val folders = repo.loadMedia().map { it.relPath }.filter { it.isNotBlank() }.distinct().sorted()
        val labels = folders.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("어디로 옮길까요?")
            .setItems(labels) { _, which ->
                moveTo(p, folders[which])
            }
            .setNeutralButton("새 폴더") { _, _ -> newFolder(p) }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun newFolder(p: PhotoInfo) {
        val input = EditText(this).apply {
            hint = "예: DCIM/가족"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(p.relPath.trimEnd('/').substringBeforeLast('/', "DCIM"))
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("새 폴더로 옮기기")
            .setView(input)
            .setPositiveButton("옮기기") { _, _ ->
                val path = input.text.toString().trim().trim('/')
                if (path.isNotBlank()) moveTo(p, path + "/")
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun moveTo(p: PhotoInfo, relPath: String) {
        val target = if (relPath.endsWith("/")) relPath else "$relPath/"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.RELATIVE_PATH, target)
        }
        applyUpdate(p, values, "폴더를 '$target'로 옮겼습니다")
    }

    private fun renamePhoto(p: PhotoInfo) {
        val dot = p.name.lastIndexOf('.')
        val base = if (dot > 0) p.name.substring(0, dot) else p.name
        val ext = if (dot > 0) p.name.substring(dot) else ""
        val input = EditText(this).apply {
            setText(base)
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        AlertDialog.Builder(this)
            .setTitle("이름 바꾸기")
            .setMessage(if (ext.isNotEmpty()) "확장자($ext)는 그대로 붙습니다." else null)
            .setView(input)
            .setPositiveButton("바꾸기") { _, _ ->
                val newBase = TextUtil.sanitizeFileName(input.text.toString().trim(), base)
                if (newBase.isNotBlank()) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, newBase + ext)
                    }
                    applyUpdate(p, values, "이름을 바꿨습니다")
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    /** MediaStore 갱신 — 권한이 필요하면 안드로이드 확인창을 띄우고 허용 뒤 다시 시도한다. */
    private fun applyUpdate(p: PhotoInfo, values: ContentValues, successMsg: String) {
        val uri = Uri.parse(p.uriString)
        try {
            contentResolver.update(uri, values, null, null)
            afterEdit(p, successMsg)
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    val pi = MediaStore.createWriteRequest(contentResolver, listOf(uri))
                    pendingWriteValues = values
                    pendingWriteUri = uri
                    pendingMessage = successMsg
                    startIntentSenderForResult(pi.intentSender, REQ_WRITE, null, 0, 0, 0)
                } catch (e2: Exception) {
                    toast("이 사진을 바꿀 수 없습니다: ${e2.message}")
                }
            } else {
                toast("이 사진을 바꿀 권한이 없습니다")
            }
        } catch (e: Exception) {
            toast("바꾸지 못했습니다: ${e.message}")
        }
    }

    private var pendingMessage = ""

    private fun afterEdit(old: PhotoInfo, msg: String) {
        changed = true
        toast(msg)
        Thread {
            val fresh = runCatching { repo.loadMediaByIds(listOf(old.id)).firstOrNull() }.getOrNull()
            runOnUiThread {
                if (fresh != null) {
                    list = list.map { if (it.id == old.id) fresh else it }
                    applyViewer()
                }
            }
        }.start()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_EDIT) {
            if (resultCode == RESULT_OK) {
                afterEditResult(data?.getLongExtra(PhotoEditorActivity.EXTRA_NEW_ID, 0L) ?: 0L)
            }
            return
        }
        if (requestCode == REQ_WRITE) {
            val values = pendingWriteValues
            val uri = pendingWriteUri
            pendingWriteValues = null
            pendingWriteUri = null
            if (resultCode == RESULT_OK && values != null && uri != null) {
                try {
                    contentResolver.update(uri, values, null, null)
                    val p = list.getOrNull(index)
                    if (p != null) afterEdit(p, pendingMessage) else toast(pendingMessage)
                } catch (e: Exception) {
                    toast("바꾸지 못했습니다: ${e.message}")
                }
            } else {
                toast("취소했습니다")
            }
        }
        if (requestCode == REQ_DELETE && resultCode == RESULT_OK) {
            val p = list.getOrNull(index) ?: return
            list = list.filter { it.id != p.id }
            changed = true
            if (list.isEmpty()) finishWithResult() else {
                if (index >= list.size) index = list.size - 1
                applyViewer()
            }
        }
    }

    // ---------------------------------------------------------------- 마무리
    private fun finishWithResult() {
        video.release()
        setResult(if (changed) RESULT_OK else RESULT_CANCELED)
        finish()
    }

    override fun onPause() {
        super.onPause()
        if (::video.isInitialized) video.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::video.isInitialized) video.release()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
