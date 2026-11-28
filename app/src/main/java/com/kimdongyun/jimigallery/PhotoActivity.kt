package com.kimdongyun.jimigallery

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.TextUtil

/** 사진 한 장 크게 보기. 좌우로 밀면 이전/다음, 위로 밀면 지우기 확인, 아래로 밀면 닫기. */
class PhotoActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_ID = "photo_id"
        private const val EXTRA_IDS = "photo_ids"
        private const val REQ_DELETE = 201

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

    private lateinit var image: ImageView
    private lateinit var info: TextView
    private lateinit var starButton: Button
    private lateinit var gesture: GestureDetector
    private var changed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AppPrefs(this)
        repo = PhotoRepository(this)
        val targetId = intent.getLongExtra(EXTRA_ID, -1L)
        val ids = intent.getLongArrayExtra(EXTRA_IDS)?.toSet() ?: emptySet()

        setContentView(buildUi())

        // 안드로이드 표준 뒤로가기 — 크게 보기를 닫고 이전 목록으로 돌아간다.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finishWithResult()
        })

        Thread {
            val all = repo.loadAll()
            val picked = if (ids.isEmpty()) all else all.filter { ids.contains(it.id) }
            runOnUiThread {
                list = picked
                index = picked.indexOfFirst { it.id == targetId }.coerceAtLeast(0)
                show()
            }
        }.start()

        gesture = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null || e2 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (Math.abs(dy) > Math.abs(dx) * 1.5f) {
                    if (dy < -140) confirmDeleteCurrent() else if (dy > 140) finishWithResult()
                } else if (Math.abs(dx) > 140) {
                    if (dx < 0) next() else prev()
                }
                return true
            }
        })
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        info = TextView(this).apply {
            textSize = 15f
            setTextColor(Palette.TEXT)
            maxLines = 2
        }
        top.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(smallButton("닫기") { finishWithResult() })
        root.addView(top)

        val imageBox = FrameLayout(this)
        image = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnTouchListener { v, ev ->
                gesture.onTouchEvent(ev)
                v.performClick()
                true
            }
        }
        imageBox.addView(image)
        val hint = TextView(this).apply {
            text = "좌우로 밀면 이전·다음\n위로 밀면 지우기 · 아래로 밀면 닫기"
            textSize = 14f
            setTextColor(Palette.SUB_2)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.BOTTOM }
        }
        imageBox.addView(hint)
        root.addView(imageBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(6), dp(4), dp(6))
            setBackgroundColor(Palette.CARD)
        }
        bar.addView(smallButton("◀ 이전") { prev() }, weight())
        starButton = smallButton("★ 중요") { toggleStar() }
        bar.addView(starButton, weight())
        bar.addView(smallButton("드라이브") { shareToDrive() }, weight())
        bar.addView(smallButton("지우기") { confirmDeleteCurrent() }, weight())
        bar.addView(smallButton("다음 ▶") { next() }, weight())
        root.addView(bar)
        return root
    }

    private fun weight() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    private fun show() {
        val p = list.getOrNull(index) ?: run {
            info.text = "사진을 찾지 못했습니다"
            return
        }
        info.text = "${p.name}\n${TextUtil.formatDate(p.time)} · ${TextUtil.formatBytes(p.size)} · ${p.bucket} · ${index + 1}/${list.size}"
        starButton.text = if (prefs.isImportant(p.id)) "★ 중요됨" else "☆ 중요"
        starButton.setTextColor(if (prefs.isImportant(p.id)) Color.parseColor("#FFC53D") else Palette.ACCENT)

        val w = resources.displayMetrics.widthPixels
        val h = resources.displayMetrics.heightPixels
        Thread {
            val bmp = loadBitmap(p, w, h)
            runOnUiThread {
                if (bmp != null) image.setImageBitmap(bmp) else image.setImageDrawable(null)
            }
        }.start()
    }

    private fun loadBitmap(p: PhotoInfo, targetW: Int, targetH: Int): Bitmap? {
        return try {
            val uri = Uri.parse(p.uriString)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                while (bounds.outWidth / (sample * 2) >= targetW && bounds.outHeight / (sample * 2) >= targetH) {
                    sample *= 2
                }
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    private fun next() {
        if (index < list.size - 1) {
            index++
            show()
        } else {
            toast("마지막 사진입니다")
        }
    }

    private fun prev() {
        if (index > 0) {
            index--
            show()
        } else {
            toast("첫 사진입니다")
        }
    }

    private fun toggleStar() {
        val p = list.getOrNull(index) ?: return
        prefs.toggleImportant(p.id)
        changed = true
        show()
    }

    private fun confirmDeleteCurrent() {
        val p = list.getOrNull(index) ?: return
        AlertDialog.Builder(this)
            .setTitle("이 사진을 지울까요?")
            .setMessage("${p.name}\n폰에서 완전히 지웁니다. 되돌릴 수 없습니다.")
            .setPositiveButton("지우기") { _, _ -> doDelete(p) }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun doDelete(p: PhotoInfo) {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val pi = MediaStore.createDeleteRequest(contentResolver, listOf(Uri.parse(p.uriString)))
                startIntentSenderForResult(pi.intentSender, REQ_DELETE, null, 0, 0, 0)
                return
            } catch (e: Exception) {
                toast("삭제 창을 열지 못했습니다: ${e.message}")
            }
        }
        runCatching { contentResolver.delete(Uri.parse(p.uriString), null, null) }
        changed = true
        finishWithResult()
    }

    private fun shareToDrive() {
        val p = list.getOrNull(index) ?: return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, Uri.parse(p.uriString))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, "드라이브로 보내기"))
        } catch (e: Exception) {
            toast("공유할 앱을 찾지 못했습니다")
        }
    }

    private fun finishWithResult() {
        if (changed) setResult(RESULT_OK) else setResult(RESULT_CANCELED)
        finish()
    }

    override fun finish() {
        super.finish()
        if (changed) setResult(RESULT_OK)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_DELETE && resultCode == RESULT_OK) {
            val p = list.getOrNull(index)
            if (p != null) {
                list = list.filter { it.id != p.id }
                if (index >= list.size) index = (list.size - 1).coerceAtLeast(0)
            }
            changed = true
            if (list.isEmpty()) finishWithResult() else show()
        }
    }

    private fun smallButton(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 15f
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(50)
        setPadding(dp(4), 0, dp(4), 0)
        setOnClickListener { onClick() }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
