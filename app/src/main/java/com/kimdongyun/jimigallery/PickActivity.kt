package com.kimdongyun.jimigallery

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.kimdongyun.jimigallery.core.MediaGrouping
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.PhotoOrder
import com.kimdongyun.jimigallery.core.ViewMode

/**
 * v2.2.3 — **다른 앱에서 사진을 고를 때** 뜨는 지미 갤러리 선택 화면.
 *
 * 피클·메시지·메일 같은 앱이 `ACTION_PICK` / `ACTION_GET_CONTENT`(이미지·동영상)로
 * 사진을 요청하면 이 화면이 선택지에 뜬다. 고른 사진의 MediaStore 주소를
 * `FLAG_GRANT_READ_URI_PERMISSION` 과 함께 돌려주므로 받는 앱이 바로 읽을 수 있다.
 *
 * - `ACTION_PICK`(한 장): 사진을 누르면 그 자리에서 돌려주고 닫힌다.
 * - `ACTION_GET_CONTENT` + `EXTRA_ALLOW_MULTIPLE`(여러 장): 눌러서 고르고 아래 `선택` 을 누른다.
 * - 요청한 형식(`image`·`video`, `EXTRA_MIME_TYPES`)에 맞는 것만 보여 준다.
 */
class PickActivity : ComponentActivity() {

    companion object {
        private const val REQ_PERM = 301

        /** 한 번에 돌려줄 수 있는 최대 장수(너무 많으면 받는 앱이 느려진다). */
        const val MAX_MULTI = 100
    }

    private lateinit var repo: PhotoRepository
    private lateinit var thumbs: ThumbCache
    private lateinit var prefs: AppPrefs
    private lateinit var container: FrameLayout

    private var adapter: GalleryListAdapter? = null
    private var photos: List<PhotoInfo> = emptyList()
    private var columns = 3
    private var multi = false
    private var limit = 1
    private var mimes: List<String> = emptyList()
    private var countText: TextView? = null
    private var confirmButton: TextView? = null
    private var bar: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = PhotoRepository(this)
        thumbs = ThumbCache(this)
        prefs = AppPrefs(this)
        columns = prefs.gridColumns.coerceIn(3, 5)
        multi = intent?.action == Intent.ACTION_GET_CONTENT &&
            intent?.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false) == true
        limit = if (multi) MAX_MULTI else 1
        mimes = wantedMimes()
        setContentView(buildUi())
        if (repo.accessState() != PhotoAccess.NONE) {
            load()
        } else {
            requestPermissions(neededPermissions(), REQ_PERM)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        thumbs.shutdown()
    }

    // ---------------------------------------------------------------- 요청 해석
    /** 받는 앱이 요청한 형식들. 비어 있으면 사진·동영상 모두. */
    private fun wantedMimes(): List<String> {
        val list = ArrayList<String>()
        intent?.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.forEach {
            val m = it.lowercase().trim()
            if (m.isNotEmpty()) list.add(m)
        }
        val single = intent?.type?.lowercase()?.trim().orEmpty()
        if (single.isNotEmpty()) list.add(single)
        return list.distinct()
    }

    private fun accepted(p: PhotoInfo): Boolean {
        if (mimes.isEmpty()) return true
        val type = p.mime.lowercase()
        return mimes.any { m ->
            m == "*/*" || m == type || (m.endsWith("/*") && type.startsWith(m.dropLast(1)))
        }
    }

    private fun neededPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_PERM) return
        if (repo.accessState() != PhotoAccess.NONE) {
            load()
        } else {
            toast("사진을 고르려면 사진 접근을 허용해 주세요")
            cancelPick()
        }
    }

    // ---------------------------------------------------------------- 화면
    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(14), dp(6))
        }
        top.addView(Ui.text(this, "취소", 15f, Palette.SUB).apply {
            id = R.id.pickCancel
            setPadding(dp(14), dp(12), dp(14), dp(12))
            isClickable = true
            contentDescription = "사진 고르기 취소"
            setOnClickListener { cancelPick() }
        })
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(Ui.text(this, if (multi) "사진 고르기" else "사진 고르기", 17f, Palette.TEXT, bold = true, maxLines = 1))
        titles.addView(Ui.text(this, if (multi) "여러 장을 고를 수 있습니다" else "보낼 사진을 누르세요", 12f, Palette.SUB_2, maxLines = 1))
        top.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        countText = Ui.text(this, "", 13f, Palette.SUB_2, maxLines = 1).apply { id = R.id.pickCount }
        top.addView(countText)
        root.addView(top)

        container = FrameLayout(this)
        root.addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        container.addView(loadingText("사진을 불러오는 중…"), centerParams())

        if (multi) {
            val bottom = LinearLayout(this).apply {
                id = R.id.pickBar
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(10))
                setBackgroundColor(Palette.SURFACE)
            }
            confirmButton = Ui.text(this, "선택", 15f, Palette.BG, bold = true).apply {
                id = R.id.pickConfirm
                gravity = Gravity.CENTER
                setPadding(dp(26), dp(12), dp(26), dp(12))
                background = roundedBackground(Palette.ACCENT, dp(22))
                isClickable = true
                contentDescription = "고른 사진 보내기"
                setOnClickListener { returnSelected() }
            }
            bottom.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            bottom.addView(confirmButton)
            bar = bottom
            root.addView(bottom)
            updateBar()
        }
        return root
    }

    private fun loadingText(msg: String): TextView =
        Ui.text(this, msg, 15f, Palette.SUB_2, maxLines = 0).apply {
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }

    private fun centerParams() = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { gravity = Gravity.CENTER }

    private fun load() {
        Thread {
            val all = runCatching { repo.loadMedia() }.getOrDefault(emptyList())
            val list = all.filter { accepted(it) }
            runOnUiThread {
                photos = list
                showGrid()
            }
        }.start()
    }

    private fun showGrid() {
        container.removeAllViews()
        if (photos.isEmpty()) {
            container.addView(loadingText("보낼 수 있는 사진이 없습니다"), centerParams())
            return
        }
        val grid = PinchGridView(this).apply {
            id = R.id.pickGrid
            isScrollingCacheEnabled = false
            cacheColorHint = Palette.BG
            columns = this@PickActivity.columns
        }
        val ad = GalleryListAdapter(
            this, thumbs, prefs, cellPx(),
            { p -> onPick(p) },
            { p -> onPick(p) }
        )
        ad.columns = columns
        ad.rows = GalleryListAdapter.toRows(
            MediaGrouping.groups(photos, ViewMode.DAY, order = PhotoOrder.NEWEST),
            columns
        )
        adapter = ad
        grid.adapter = ad
        grid.onColumnsChange = { proposed -> setColumns(proposed) }
        container.addView(grid, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        updateBar()
        Ui.riseIn(grid)
    }

    private fun cellPx(): Int {
        val w = resources.displayMetrics.widthPixels
        val gaps = dp(2) * columns + dp(2)
        return ((w - gaps) / columns).coerceAtLeast(dp(60))
    }

    private fun setColumns(newColumns: Int) {
        val cols = newColumns.coerceIn(3, 5)
        if (cols == columns) return
        columns = cols
        prefs.gridColumns = cols
        adapter?.updateLayout(cols, cellPx())
        findGrid()?.columns = cols
    }

    private fun findGrid(): PinchGridView? {
        for (i in 0 until container.childCount) {
            val v = container.getChildAt(i)
            if (v is PinchGridView) return v
        }
        return null
    }

    // ---------------------------------------------------------------- 고르기
    private fun onPick(p: PhotoInfo) {
        if (!multi) {
            returnPicked(listOf(p))
            return
        }
        val ad = adapter ?: return
        if (!ad.selected.remove(p.id)) {
            if (ad.selected.size >= limit) {
                toast("한 번에 ${limit}장까지 고를 수 있습니다")
                return
            }
            ad.selected.add(p.id)
        }
        ad.notifyDataSetChanged()
        updateBar()
    }

    private fun updateBar() {
        val n = adapter?.selected?.size ?: 0
        countText?.text = if (multi) "${n}장 선택" else ""
        val button = confirmButton ?: return
        button.isEnabled = n > 0
        button.alpha = if (n > 0) 1f else 0.45f
        button.text = if (n > 0) "선택 ($n)" else "선택"
    }

    private fun returnSelected() {
        val ad = adapter ?: return
        val picked = photos.filter { ad.selected.contains(it.id) }
        if (picked.isEmpty()) {
            toast("사진을 먼저 골라 주세요")
            return
        }
        returnPicked(picked)
    }

    /** 고른 사진의 MediaStore 주소를 읽기 권한과 함께 돌려주고 닫는다. */
    private fun returnPicked(items: List<PhotoInfo>) {
        val uris = items.mapNotNull { runCatching { Uri.parse(it.uriString) }.getOrNull() }
        if (uris.isEmpty()) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        val out = Intent().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        out.data = uris.first()
        if (uris.size > 1) {
            val clip = ClipData.newRawUri(null, uris.first())
            for (u in uris.drop(1)) clip.addItem(ClipData.Item(u))
            out.clipData = clip
        }
        setResult(RESULT_OK, out)
        finish()
    }

    private fun cancelPick() {
        setResult(RESULT_CANCELED)
        finish()
    }

    // ---------------------------------------------------------------- 작은 도우미
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
