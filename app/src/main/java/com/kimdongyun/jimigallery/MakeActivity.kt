package com.kimdongyun.jimigallery

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.kimdongyun.jimigallery.core.CollageLayout
import com.kimdongyun.jimigallery.core.GifEncoder
import com.kimdongyun.jimigallery.core.PhotoInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * 만들기 — 콜라주와 GIF 애니메이션 (v2.2.0).
 *
 * 고른 사진으로 한 장(콜라주)이나 움직이는 사진(GIF)을 만들어 갤러리에 저장한다.
 * 결과는 `Pictures/JimiGallery` 에 들어가고, 곧바로 갤러리 목록에 나타난다.
 */
class MakeActivity : ComponentActivity() {

    companion object {
        const val EXTRA_MODE = "make_mode"
        const val EXTRA_IDS = "make_ids"
        const val EXTRA_DELAY_MS = "make_delay_ms"
        const val MODE_COLLAGE = "collage"
        const val MODE_GIF = "gif"
        const val REQ_MAKE = 107

        /** GIF 프레임 상한(너무 많으면 파일이 커진다). */
        const val MAX_GIF_FRAMES = 30

        /** 콜라주 결과 긴 변(px). */
        const val COLLAGE_SIDE = 1800

        /** GIF 한 변(px). */
        const val GIF_SIDE = 480

        fun startCollage(activity: ComponentActivity, ids: LongArray, requestCode: Int) {
            val i = Intent(activity, MakeActivity::class.java).apply {
                putExtra(EXTRA_MODE, MODE_COLLAGE)
                putExtra(EXTRA_IDS, ids)
            }
            activity.startActivityForResult(i, requestCode)
        }

        fun startGif(activity: ComponentActivity, ids: LongArray, delayMs: Int, requestCode: Int) {
            val i = Intent(activity, MakeActivity::class.java).apply {
                putExtra(EXTRA_MODE, MODE_GIF)
                putExtra(EXTRA_IDS, ids)
                putExtra(EXTRA_DELAY_MS, delayMs)
            }
            activity.startActivityForResult(i, requestCode)
        }
    }

    private lateinit var ops: MediaOps
    private var mode = MODE_COLLAGE
    private var ids: LongArray = LongArray(0)
    private var photos: List<PhotoInfo> = emptyList()
    private var delayMs = 500

    private lateinit var preview: ImageView
    private lateinit var stage: FrameLayout
    private lateinit var saveButton: TextView
    private lateinit var infoText: TextView
    private lateinit var busy: View
    private lateinit var progressBar: ProgressBar
    private lateinit var progressText: TextView
    private var previewBitmap: Bitmap? = null
    private var saving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ops = MediaOps(this)
        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_COLLAGE
        ids = intent.getLongArrayExtra(EXTRA_IDS) ?: LongArray(0)
        delayMs = intent.getIntExtra(EXTRA_DELAY_MS, 500).coerceIn(100, 3000)
        window.setBackgroundDrawableResource(R.color.bg)
        setContentView(buildUi())
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        load()
    }

    private fun buildUi(): View {
        val outer = FrameLayout(this).apply { setBackgroundColor(Palette.BG) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        outer.addView(root, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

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
            contentDescription = "닫기"
            isClickable = true
            setOnClickListener { leave() }
        })
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(Ui.text(
            this,
            if (mode == MODE_GIF) "GIF 애니메이션 만들기" else "콜라주 만들기",
            17f, Palette.TEXT, bold = true, maxLines = 1
        ))
        infoText = Ui.text(this, "", 12f, Palette.SUB_2, maxLines = 1, ellipsizeEnd = true)
        titles.addView(infoText)
        top.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        saveButton = Ui.text(this, "저장", 15f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = roundedBackground(Palette.ACCENT, dp(22))
            isClickable = true
            setOnClickListener { save() }
        }
        top.addView(saveButton)
        root.addView(top)

        stage = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setBackgroundColor(Color.BLACK)
        }
        preview = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "미리보기"
        }
        stage.addView(preview)
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6)
            ).apply { gravity = Gravity.BOTTOM }
        }
        stage.addView(progressBar)
        root.addView(stage)

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.SURFACE)
            setPadding(dp(12), dp(10), dp(12), dp(14))
        }
        if (mode == MODE_GIF) {
            panel.addView(Ui.text(this, "사진이 넘어가는 간격", 13f, Palette.SUB).apply {
                setPadding(dp(2), 0, dp(2), dp(6))
            })
            val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val labels = listOf("0.2초" to 200, "0.5초" to 500, "1초" to 1000)
            for ((label, ms) in labels) {
                chips.addView(pillChip(this, label, ms == delayMs) {
                    delayMs = ms
                    rebuildChips(chips, labels, ms)
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(dp(3), 0, dp(3), 0) })
            }
            panel.addView(chips)
            panel.addView(Ui.text(
                this,
                "사진 ${photos.size}장 · ${GIF_SIDE}px · 반복 재생\n많을수록 파일이 커집니다(최대 $MAX_GIF_FRAMES 장).",
                12f, Palette.SUB_2
            ).apply {
                setPadding(dp(2), dp(8), dp(2), 0)
                Ui.lineSpacing(this, 2f)
            })
        } else {
            panel.addView(Ui.text(this, "배치", 13f, Palette.SUB).apply {
                setPadding(dp(2), 0, dp(2), dp(6))
            })
            val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chips.addView(Ui.text(this, CollageLayout.describe(photos.size) + " 자동 배치", 14f, Palette.ACCENT).apply {
                setPadding(dp(4), dp(4), dp(4), dp(4))
            })
            panel.addView(chips)
            panel.addView(Ui.text(
                this,
                "최대 ${CollageLayout.MAX_PHOTOS}장 · ${COLLAGE_SIDE}px 정사각 · 사진은 칸에 꽉 차게 잘라 넣습니다.",
                12f, Palette.SUB_2
            ).apply {
                setPadding(dp(2), dp(8), dp(2), 0)
                Ui.lineSpacing(this, 2f)
            })
        }
        root.addView(panel)

        val busyView = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(0xB3000000.toInt())
            isClickable = true
        }
        busy = busyView
        val busyBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER }
            addView(ProgressBar(this@MakeActivity))
            progressText = Ui.text(this@MakeActivity, "만드는 중…", 14f, Palette.TEXT).apply {
                setPadding(0, dp(10), 0, 0)
                gravity = Gravity.CENTER
            }
            addView(progressText)
        }
        busyView.addView(busyBox)
        outer.addView(busyView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        return outer
    }

    private fun rebuildChips(row: LinearLayout, labels: List<Pair<String, Int>>, selected: Int) {
        row.removeAllViews()
        for ((label, ms) in labels) {
            row.addView(pillChip(this, label, ms == selected) {
                delayMs = ms
                rebuildChips(row, labels, ms)
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
    }

    // ---------------------------------------------------------------- 불러오기
    private fun load() {
        if (ids.isEmpty()) {
            toast("사진을 먼저 골라 주세요")
            leave()
            return
        }
        infoText.text = "${ids.size}장"
        Thread {
            val repo = PhotoRepository(this)
            val loaded = repo.loadMediaByIds(ids.toList()).filter { !it.isVideo }
            runOnUiThread {
                photos = loaded
                if (photos.isEmpty()) {
                    toast("사진을 열 수 없습니다")
                    leave()
                    return@runOnUiThread
                }
                infoText.text = "사진 ${photos.size}장"
                if (mode == MODE_COLLAGE) buildCollagePreview() else buildGifPreview()
            }
        }.start()
    }

    private fun buildCollagePreview() {
        val list = photos.take(CollageLayout.MAX_PHOTOS)
        Thread {
            val bmp = makeCollage(list, 1080)
            runOnUiThread {
                previewBitmap = bmp
                preview.setImageBitmap(bmp)
                if (bmp == null) toast("미리보기를 만들지 못했습니다")
            }
        }.start()
    }

    private fun buildGifPreview() {
        Thread {
            val first = PhotoExport.decode(this, Uri.parse(photos[0].uriString), GIF_SIDE)
            runOnUiThread {
                preview.setImageBitmap(first)
                previewBitmap = first
            }
        }.start()
    }

    /** 콜라주 — 사진을 칸에 꽉 차게 잘라 넣는다. */
    fun makeCollage(list: List<PhotoInfo>, side: Int): Bitmap? {
        if (list.isEmpty()) return null
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(CollageLayout.BACKGROUND)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val cells = CollageLayout.cells(list.size)
        for ((i, p) in list.withIndex()) {
            val cell = cells.getOrNull(i) ?: break
            val bmp = PhotoExport.decode(this, Uri.parse(p.uriString), 1200) ?: continue
            val px = CollageLayout.pixelRect(cell, side)
            val dst = Rect(px[0], px[1], px[0] + px[2], px[1] + px[3])
            val cover = CollageLayout.coverRect(dst.width().toFloat(), dst.height().toFloat(), bmp.width, bmp.height)
            val src = Rect(
                (cover.x * bmp.width).toInt().coerceIn(0, max(0, bmp.width - 1)),
                (cover.y * bmp.height).toInt().coerceIn(0, max(0, bmp.height - 1)),
                ((cover.x + cover.w) * bmp.width).toInt().coerceIn(1, bmp.width),
                ((cover.y + cover.h) * bmp.height).toInt().coerceIn(1, bmp.height)
            )
            canvas.drawBitmap(bmp, src, dst, paint)
            bmp.recycle()
        }
        return out
    }

    /** GIF 프레임 — 정사각에 맞춰 가운데 넣는다. */
    private fun gifFrame(p: PhotoInfo): IntArray? {
        val bmp = PhotoExport.decode(this, Uri.parse(p.uriString), GIF_SIDE) ?: return null
        val out = Bitmap.createBitmap(GIF_SIDE, GIF_SIDE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        val scale = min(GIF_SIDE.toFloat() / bmp.width, GIF_SIDE.toFloat() / bmp.height)
        val w = (bmp.width * scale).toInt()
        val h = (bmp.height * scale).toInt()
        val dst = Rect((GIF_SIDE - w) / 2, (GIF_SIDE - h) / 2, (GIF_SIDE + w) / 2, (GIF_SIDE + h) / 2)
        canvas.drawBitmap(bmp, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        bmp.recycle()
        val pixels = IntArray(GIF_SIDE * GIF_SIDE)
        out.getPixels(pixels, 0, GIF_SIDE, 0, 0, GIF_SIDE, GIF_SIDE)
        out.recycle()
        return pixels
    }

    // ---------------------------------------------------------------- 저장
    private fun save() {
        if (saving) return
        if (photos.isEmpty()) return
        saving = true
        busy.visibility = View.VISIBLE
        progressBar.visibility = View.VISIBLE
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.KOREA).format(Date())
        Thread {
            var done: Uri? = null
            var message = ""
            try {
                if (mode == MODE_COLLAGE) {
                    progressText.text = "콜라주를 만드는 중…"
                    val bmp = makeCollage(photos.take(CollageLayout.MAX_PHOTOS), COLLAGE_SIDE)
                    if (bmp != null) {
                        done = ops.saveBitmap(bmp, "지미_콜라주_$stamp.jpg")
                        bmp.recycle()
                    }
                    message = if (done != null) "콜라주를 저장했습니다" else "콜라주를 저장하지 못했습니다"
                } else {
                    val frames = photos.take(MAX_GIF_FRAMES)
                    val encoder = GifEncoder(GIF_SIDE, GIF_SIDE, delayMs / 10)
                    for ((i, p) in frames.withIndex()) {
                        val pixels = gifFrame(p)
                        if (pixels != null) encoder.addFrame(pixels)
                        runOnUiThread {
                            progressBar.progress = ((i + 1) * 100 / frames.size)
                            progressText.text = "GIF ${i + 1} / ${frames.size}"
                        }
                    }
                    val bytes = encoder.finish()
                    done = ops.saveBytes(bytes, "지미_GIF_$stamp.gif", "image/gif")
                    message = if (done != null) {
                        "GIF를 저장했습니다 (${frames.size}장 · ${bytes.size / 1024}KB)"
                    } else "GIF를 저장하지 못했습니다"
                }
            } catch (e: Exception) {
                message = "만들지 못했습니다: ${e.message}"
            } catch (e: OutOfMemoryError) {
                message = "사진이 너무 커서 만들지 못했습니다"
            }
            runOnUiThread {
                saving = false
                busy.visibility = View.GONE
                progressBar.visibility = View.GONE
                toast(message)
                if (done != null) {
                    setResult(RESULT_OK, Intent().putExtra("uri", done.toString()))
                    finish()
                }
            }
        }.start()
    }

    private fun leave() {
        if (saving) return
        setResult(RESULT_CANCELED)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        previewBitmap?.recycle()
        previewBitmap = null
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
