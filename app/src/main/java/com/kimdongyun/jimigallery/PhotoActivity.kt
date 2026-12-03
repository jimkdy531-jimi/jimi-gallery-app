package com.kimdongyun.jimigallery

import android.app.AlertDialog
import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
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
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.viewpager2.widget.ViewPager2
import com.kimdongyun.jimigallery.core.ExifText
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.TextUtil
import com.kimdongyun.jimigallery.core.TrashLog
import com.kimdongyun.jimigallery.core.ViewerOrder
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 사진·동영상 전체화면 보기 v2.2.5.
 *
 * - 좌우로 밀어 이전/다음 — 사진마다 자기 페이지를 가진 `ViewPager2` 라 손가락에 붙어 부드럽게 넘어간다.
 *   (v2.2.4 까지는 한 화면에 비트맵을 갈아 끼워 넘길 때마다 깜빡였다.)
 * - 사진은 두 손가락 핀치 줌·두 번 탭 확대. 확대한 상태에서는 옆으로 밀어도 페이지가 넘어가지 않는다.
 * - 아래로 밀어 닫기, 위로 밀어 정보(EXIF) 보기.
 * - 동영상은 내장 플레이어로 재생(재생/일시정지·시크바·음소거·시간).
 * - 아래 떠 있는 버튼: 즐겨찾기 · 편집 · 정보 · 공유 · 휴지통.
 */
class PhotoActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_ID = "photo_id"
        private const val EXTRA_IDS = "photo_ids"
        private const val EXTRA_SLIDESHOW_MS = "slideshow_ms"

        /** v2.2.3 — 결과에 실어 보내는 '마지막으로 보던 사진 id'. 그리드가 그 사진 자리로 따라간다. */
        const val EXTRA_LAST_ID = "last_photo_id"
        private const val REQ_WRITE = 203
        private const val REQ_DELETE = 201
        private const val REQ_EDIT = 204

        /** v2.2.2 — 폰 공용 휴지통으로 옮기기(MediaStore.createTrashRequest). */
        private const val REQ_TRASH = 205

        fun start(activity: ComponentActivity, photoId: Long, ids: List<Long>, requestCode: Int) {
            val i = Intent(activity, PhotoActivity::class.java)
            i.putExtra(EXTRA_ID, photoId)
            i.putExtra(EXTRA_IDS, ids.toLongArray())
            activity.startActivityForResult(i, requestCode)
        }

        /** v2.2.0 — 슬라이드쇼: 고른 사진을 [intervalMs] 간격으로 넘긴다. */
        fun startSlideshow(activity: ComponentActivity, ids: LongArray, intervalMs: Long, requestCode: Int) {
            val i = Intent(activity, PhotoActivity::class.java)
            i.putExtra(EXTRA_ID, ids.firstOrNull() ?: -1L)
            i.putExtra(EXTRA_IDS, ids)
            i.putExtra(EXTRA_SLIDESHOW_MS, intervalMs)
            activity.startActivityForResult(i, requestCode)
        }

        /**
         * v2.2.6 — 화면에서 넘겨받은 순서 그대로 뷰어 목록을 만든다.
         * 목록(갤러리)에 없는 사진(휴지통 화면에서 연 사진)은 [extra] 에서 찾는다.
         * 테스트도 이 함수를 부른다.
         */
        internal fun arrangeViewer(
            all: List<PhotoInfo>,
            ids: List<Long>,
            extra: List<PhotoInfo> = emptyList()
        ): List<PhotoInfo> {
            if (ids.isEmpty()) return all
            val byId = HashMap<Long, PhotoInfo>(all.size + extra.size)
            for (p in all) byId[p.id] = p
            for (p in extra) if (!byId.containsKey(p.id)) byId[p.id] = p
            return ViewerOrder.arrange(ids, byId)
        }
    }

    private lateinit var prefs: AppPrefs
    private lateinit var repo: PhotoRepository
    private var list: List<PhotoInfo> = emptyList()
    private var index = 0
    private var changed = false

    private lateinit var root: FrameLayout
    private lateinit var pagerBox: FrameLayout
    private lateinit var pager: ViewPager2
    private lateinit var pageAdapter: PhotoPagerAdapter
    private val images = PhotoPageImages()
    private lateinit var video: VideoPlayerView
    private lateinit var topBar: View
    private lateinit var bottomBar: View
    private lateinit var titleText: TextView
    private lateinit var counterText: TextView
    private lateinit var heart: ImageView
    private var chromeVisible = true

    private var pendingWriteValues: ContentValues? = null
    private var pendingWriteUri: Uri? = null

    // v2.2.0 — 슬라이드쇼·회전·화면 채우기
    private var slideshowMs = 0L
    private var slideshowRunning = false
    private var rotateDegrees = 0
    private var fillMode = false
    private val slideshowHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val slideshowTick = object : Runnable {
        override fun run() {
            if (!slideshowRunning) return
            if (list.isEmpty()) return
            goTo(if (index < list.size - 1) index + 1 else 0)
            slideshowHandler.postDelayed(this, slideshowMs)
        }
    }

    /** 우리가(프로그램이) 페이지를 옮기는 중인가 — 그때의 페이지 선택 알림은 무시한다. */
    private var movingProgrammatically = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AppPrefs(this)
        repo = PhotoRepository(this)
        window.setBackgroundDrawableResource(android.R.color.black)
        val targetId = intent.getLongExtra(EXTRA_ID, -1L)
        slideshowMs = intent.getLongExtra(EXTRA_SLIDESHOW_MS, 0L)
        val ids = intent.getLongArrayExtra(EXTRA_IDS)?.toList() ?: emptyList()

        setContentView(buildUi())
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finishWithResult()
        })

        Thread {
            val all = repo.loadMedia()
            val picked = if (ids.isEmpty()) {
                all
            } else {
                // v2.2.6 — 화면에서 넘겨준 순서가 곧 뷰어의 순서다.
                // (v2.2.5 까지는 시간순으로 다시 늘어놓아, 이름순·크기순·날짜 묶음 화면에서
                //  연 사진이 아니라 다른 사진이 나왔다 — 사용자 제보 1)
                // v2.2.2 — 휴지통 화면에서 연 사진은 갤러리 목록에 없다. 공용 휴지통에서 이어 읽는다.
                val have = all.mapTo(HashSet()) { it.id }
                val extra = if (ids.any { it !in have } && SystemTrash.canUse()) {
                    runCatching { repo.loadTrashed() }.getOrDefault(emptyList())
                } else emptyList()
                arrangeViewer(all, ids, extra)
            }
            runOnUiThread {
                list = picked
                index = ViewerOrder.indexOf(picked, targetId).coerceAtLeast(0)
                if (picked.isEmpty()) {
                    titleText.text = "사진을 찾지 못했습니다"
                } else {
                    applyViewer()
                    if (slideshowMs > 0) startSlideshow()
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

        pageAdapter = PhotoPagerAdapter(this, images).apply {
            onTap = { position ->
                if (position == index) {
                    if (slideshowRunning) stopSlideshow() else setChrome(!chromeVisible)
                }
            }
            onSwipe = { position, dx, dy -> handlePageSwipe(position, dx, dy) }
            onDismissDrag = { position, progress -> if (position == index) fadeForDismiss(progress) }
            onDismissEnd = { position, close ->
                if (position == index) {
                    if (close > 0.5f) dismissAnimated() else restoreAfterDismiss()
                }
            }
            onZoomChanged = { position, scale ->
                // 확대한 사진에서는 옆으로 밀어도 페이지가 넘어가지 않게 잠근다.
                if (position == index) pager.isUserInputEnabled = scale <= ZoomImageView.ZOOMED
            }
            onImageFailed = { position ->
                if (position == index) toast("사진을 열 수 없습니다")
            }
        }

        pager = ViewPager2(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            orientation = ViewPager2.ORIENTATION_HORIZONTAL
            adapter = pageAdapter
            // 앞뒤 한 장을 미리 만들어 두어 민 쪽 사진이 곧바로 따라온다.
            offscreenPageLimit = 1
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    if (movingProgrammatically) return
                    if (position == index) return
                    // 사용자가 손가락으로 넘겼다 — 동영상은 멈추고 새 사진을 보여 준다.
                    stopVideo()
                    index = position
                    rotateDegrees = 0
                    bindCurrent(keepChrome = false)
                }

                override fun onPageScrollStateChanged(state: Int) {
                    // 미는 동안 확대 상태로 들어가면 잠그고, 멈추면 풀어 준다.
                    if (state == ViewPager2.SCROLL_STATE_IDLE) {
                        val zoom = pageAdapter.zoomAt(index)
                        pager.isUserInputEnabled = zoom == null || !zoom.isZoomed()
                    }
                }
            })
        }
        pagerBox.addView(pager)

        video = VideoPlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
            onSwipe = { dir ->
                if (dir < 0f) goTo(index + 1) else goTo(index - 1)
            }
        }
        pagerBox.addView(video)
        root.addView(pagerBox)

        // ---------------------------------------------------------------- 위쪽
        // 삼성 갤러리와 같은 모양: 왼쪽 원형 뒤로가기, 오른쪽 알약 캡슐(슬라이드쇼·화면·더보기).
        val top = FrameLayout(this).apply {
            setPadding(dp(10), dp(12), dp(10), dp(12))
            background = topFade()
        }
        top.addView(
            SamsungUi.roundButton(this, R.drawable.ic_back, "닫기") { finishWithResult() },
            FrameLayout.LayoutParams(dp(46), dp(46)).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }
        )
        val capsule = SamsungUi.capsuleBar(
            this,
            listOf(
                Triple(R.drawable.ic_slideshow, "슬라이드쇼") { toggleSlideshow() },
                Triple(R.drawable.ic_fit, "화면 맞춤·채우기") { toggleFill() },
                Triple(R.drawable.ic_more, "더보기") { showMoreMenu() }
            )
        )
        top.addView(
            capsule,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        )
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(60), 0, dp(60), 0)
        }
        titleText = TextView(this).apply {
            text = ""
            textSize = 12f
            setTextColor(Color.parseColor("#D9FFFFFF"))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            gravity = Gravity.CENTER
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        }
        counterText = TextView(this).apply {
            text = ""
            textSize = 11f
            setTextColor(Color.parseColor("#B3FFFFFF"))
            maxLines = 1
            gravity = Gravity.CENTER
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        }
        titles.addView(titleText)
        titles.addView(counterText)
        top.addView(
            titles,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER }
        )
        topBar = top
        root.addView(top, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.TOP })

        // ---------------------------------------------------------------- 아래쪽
        // 삼성 갤러리와 같은 5칸 알약: ♡ 즐겨찾기 · ✎ 편집 · ⓘ 정보 · 공유 · 🗑 휴지통
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(4), dp(6), dp(4))
            background = roundedBackground(Color.parseColor("#D9121214"), dp(30), Color.parseColor("#26FFFFFF"))
        }
        heart = iconAction(R.drawable.ic_heart, "즐겨찾기") { toggleFavorite() }
        bar.addView(heart, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(iconAction(R.drawable.ic_edit, "편집") { openEditor() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(iconAction(R.drawable.ic_info, "상세정보") { showInfo() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(iconAction(R.drawable.ic_share, "공유") { shareCurrent() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(iconAction(R.drawable.ic_trash, "휴지통") { trashCurrent() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bottomBar = bar
        root.addView(bar, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM
            setMargins(dp(22), 0, dp(22), dp(22))
        })
        return root
    }

    private fun iconAction(res: Int, description: String, onClick: () -> Unit): ImageView =
        ImageView(this).apply {
            setImageResource(res)
            setColorFilter(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
            setPadding(dp(11), dp(11), dp(11), dp(11))
            contentDescription = description
            isClickable = true
            setOnClickListener { onClick() }
        }

    // ---------------------------------------------------------------- 슬라이드쇼·화면 맞춤
    private fun toggleSlideshow() {
        if (slideshowRunning) stopSlideshow() else startSlideshow()
    }

    private fun startSlideshow() {
        if (list.isEmpty()) return
        slideshowRunning = true
        if (slideshowMs <= 0) slideshowMs = 3000L
        slideshowHandler.removeCallbacks(slideshowTick)
        slideshowHandler.postDelayed(slideshowTick, slideshowMs)
        setChrome(false)
        toast("슬라이드쇼 · ${slideshowMs / 1000}초마다 넘깁니다 (화면을 누르면 멈춤)")
    }

    private fun stopSlideshow() {
        slideshowRunning = false
        slideshowHandler.removeCallbacks(slideshowTick)
        setChrome(true)
        toast("슬라이드쇼를 멈췄습니다")
    }

    private fun toggleFill() {
        fillMode = !fillMode
        pageAdapter.setFillMode(fillMode)
        toast(if (fillMode) "화면에 꽉 채웁니다" else "사진 전체가 보이게 맞춥니다")
    }

    /** v2.2.0 — ⋮ 더보기: 슬라이드쇼·화면·회전·배경화면·PDF·인쇄·이름·이동·정보. */
    private fun showMoreMenu() {
        val p = list.getOrNull(index) ?: return
        video.pause()
        chromeVisible = true
        val sheet = SlideUpSheet(this)
        sheet.title("더보기")
            .subtitle(p.name)
            .row(R.drawable.ic_slideshow, if (slideshowRunning) "슬라이드쇼 멈추기" else "슬라이드쇼 시작", "${slideshowMs / 1000}초마다 넘기기") {
                toggleSlideshow()
            }
            .row(R.drawable.ic_fit, if (fillMode) "화면 맞춤" else "화면 채우기", if (fillMode) "사진 전체가 보이게" else "여백 없이 꽉 채우기") {
                toggleFill()
            }
            .row(R.drawable.ic_rotate_right, "회전", "지금: ${rotateDegrees}° · 볼 때만 돌립니다") { rotateView() }
            .row(R.drawable.ic_heart, if (prefs.isFavorite(p.id)) "즐겨찾기 해제" else "즐겨찾기") { toggleFavorite() }
        if (!p.isVideo) {
            sheet.row(R.drawable.ic_wallpaper, "배경화면으로 설정", "홈 화면 배경으로") { setWallpaper(p) }
                .row(R.drawable.ic_pdf, "PDF로 저장", "Documents/JimiGallery") { savePdf(p) }
                .row(R.drawable.ic_print, "인쇄", "안드로이드 인쇄 창") { printPhoto(p) }
        }
        sheet.row(R.drawable.ic_edit, "이름 바꾸기", p.name) { renamePhoto(p) }
            .row(R.drawable.ic_folder, "폴더로 옮기기", p.relPath.ifBlank { p.bucket }) { chooseFolder(p) }
            .row(R.drawable.ic_info, "상세 정보", "촬영·크기·경로") { showInfo() }
            .row(R.drawable.ic_trash, "휴지통으로", "30일 동안 복원", Palette.DANGER) { trashCurrent() }
        sheet.show()
    }

    private fun rotateView() {
        rotateDegrees = (rotateDegrees + 90) % 360
        pageAdapter.rotatePosition = index
        pageAdapter.rotateDegrees = rotateDegrees
        pageAdapter.notifyItemChanged(index)
        bindCurrent(keepChrome = true)
        toast("화면에서 ${rotateDegrees}° 돌려 봅니다")
    }

    private fun setWallpaper(p: PhotoInfo) {
        Thread {
            val ok = PhotoExport.setWallpaper(this, p)
            runOnUiThread { toast(if (ok) "배경화면으로 설정했습니다" else "배경화면을 바꾸지 못했습니다") }
        }.start()
    }

    private fun savePdf(p: PhotoInfo) {
        Thread {
            val name = PhotoExport.pdfName(listOf(p))
            val uri = PhotoExport.savePdf(this, listOf(p), name)
            runOnUiThread {
                toast(if (uri == null) "PDF를 만들지 못했습니다" else "PDF를 저장했습니다 · Documents/JimiGallery/$name.pdf")
            }
        }.start()
    }

    private fun printPhoto(p: PhotoInfo) {
        try {
            PhotoExport.print(this, listOf(p), p.name)
        } catch (e: Exception) {
            toast("인쇄 창을 열지 못했습니다: ${e.message}")
        }
    }

    private fun setChrome(visible: Boolean) {
        chromeVisible = visible
        topBar.animate().alpha(if (visible) 1f else 0f).setDuration(160L).start()
        bottomBar.animate().alpha(if (visible) 1f else 0f).setDuration(160L).start()
        topBar.visibility = View.VISIBLE
        bottomBar.visibility = View.VISIBLE
    }

    // ---------------------------------------------------------------- 표시
    /**
     * 목록·자리를 화면에 반영한다. 편집·삭제처럼 목록이 바뀐 뒤에 부른다.
     * (테스트도 이 이름으로 부른다.)
     */
    private fun applyViewer(keepChrome: Boolean = false) {
        syncPager()
        bindCurrent(keepChrome)
    }

    /** 목록이 바뀌었으면 페이저에 갈아 끼우고 지금 자리로 옮긴다. */
    private fun syncPager() {
        if (list.isEmpty()) return
        if (index !in list.indices) index = 0
        val sameItems = pageAdapter.ids() == list.map { it.id }
        if (!sameItems) {
            movingProgrammatically = true
            pageAdapter.submit(list)
            pager.setCurrentItem(index, false)
            movingProgrammatically = false
        } else if (pager.currentItem != index) {
            movingProgrammatically = true
            pager.setCurrentItem(index, false)
            movingProgrammatically = false
        }
        pageAdapter.rotatePosition = index
        pageAdapter.rotateDegrees = rotateDegrees
    }

    /** 지금 사진의 이름·장수·즐겨찾기와 동영상 재생을 화면에 반영한다. */
    private fun bindCurrent(keepChrome: Boolean = false) {
        val p = list.getOrNull(index) ?: return
        titleText.text = p.name
        counterText.text = buildString {
            append("${index + 1} / ${list.size}")
            if (p.isVideo) append(" · 동영상")
            if (rotateDegrees != 0 && !p.isVideo) append(" · ${rotateDegrees}°")
            append(" · ")
            append(TextUtil.formatDate(p.time, "yyyy.M.d a h:mm"))
        }
        updateHeart(p)

        if (p.isVideo) {
            video.visibility = View.VISIBLE
            video.open(Uri.parse(p.uriString), p.mime)
        } else {
            stopVideo()
            val zoom = pageAdapter.zoomAt(index)
            pager.isUserInputEnabled = zoom == null || !zoom.isZoomed()
        }
        if (!keepChrome) setChrome(true)
    }

    private fun stopVideo() {
        video.pause()
        video.release()
        video.visibility = View.GONE
    }

    /** 페이지 위에서 손가락을 뗐을 때 — 위로 밀면 정보, 그 밖의 가로 이동은 Pager 가 맡는다. */
    private fun handlePageSwipe(position: Int, dx: Float, dy: Float): Boolean {
        if (position != index) return false
        if (Math.abs(dy) > Math.abs(dx) && dy < -60f * resources.displayMetrics.density) {
            showInfo()
            return true
        }
        return false
    }

    /** 아래로 밀어 닫는 동안 배경·버튼을 흐리게. */
    private fun fadeForDismiss(progress: Float) {
        val p = progress.coerceIn(0f, 1f)
        root.setBackgroundColor(Color.argb((255 * (1f - p * 0.9f)).toInt(), 0, 0, 0))
        topBar.alpha = 1f - p
        bottomBar.alpha = 1f - p
    }

    /** 닫지 않고 손을 뗐다 — 제자리로. */
    private fun restoreAfterDismiss() {
        root.setBackgroundColor(Color.BLACK)
        topBar.animate().alpha(if (chromeVisible) 1f else 0f).setDuration(120L).start()
        bottomBar.animate().alpha(if (chromeVisible) 1f else 0f).setDuration(120L).start()
    }

    private fun updateHeart(p: PhotoInfo) {
        val on = prefs.isFavorite(p.id)
        heart.setImageResource(if (on) R.drawable.ic_heart_filled else R.drawable.ic_heart)
        heart.setColorFilter(if (on) Palette.STAR else Color.WHITE)
        heart.contentDescription = if (on) "즐겨찾기 해제" else "즐겨찾기"
    }

    /** 이전/다음으로 — Pager 가 옆 사진을 붙여 밀어 준다. */
    private fun goTo(newIndex: Int) {
        if (newIndex !in list.indices) {
            toast(if (newIndex < 0) "첫 사진입니다" else "마지막 사진입니다")
            return
        }
        if (newIndex == index) return
        stopVideo()
        index = newIndex
        rotateDegrees = 0
        movingProgrammatically = true
        pager.setCurrentItem(newIndex, true)
        movingProgrammatically = false
        pageAdapter.rotatePosition = index
        pageAdapter.rotateDegrees = 0
        bindCurrent(keepChrome = false)
    }

    private fun dismissAnimated() {
        pagerBox.animate().translationY(pagerBox.height.toFloat()).alpha(0f).setDuration(180L).withEndAction {
            finishWithResult()
        }.start()
        root.animate().alpha(0f).setDuration(200L).start()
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

    /** 삭제 — 안드로이드 11+ 는 폰 공용 휴지통(삼성 갤러리와 같은 곳), 그 이하는 앱 휴지통. */
    private fun trashCurrent() {
        val p = list.getOrNull(index) ?: return
        if (p.trashed) {
            toast("이미 휴지통에 있습니다 — 복원은 갤러리의 휴지통에서")
            return
        }
        val system = SystemTrash.canUse()
        AlertDialog.Builder(this)
            .setTitle("휴지통으로 옮길까요?")
            .setMessage(
                "${p.name}\n" + if (system)
                    "폰 공용 휴지통으로 옮깁니다. 삼성 갤러리에서도 바로 빠집니다."
                else "30일 동안 복원할 수 있습니다. 파일은 지워지지 않고 갤러리에서만 감춥니다."
            )
            .setPositiveButton("휴지통으로") { _, _ ->
                if (system) {
                    val opened = SystemTrash.open(this, listOf(Uri.parse(p.uriString)), true, REQ_TRASH)
                    if (!opened) {
                        legacyTrash(p)
                        toast("폰 휴지통 확인창을 열지 못해 앱 휴지통으로 옮겼습니다")
                    }
                } else {
                    legacyTrash(p)
                    toast("휴지통으로 옮겼습니다")
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    /** 예전 방식 — 앱 안 목록에서만 감춘다(안드로이드 10 이하). */
    private fun legacyTrash(p: PhotoInfo) {
        prefs.addToTrash(listOf(TrashLog.from(p, System.currentTimeMillis())))
        changed = true
        removeFromList(p)
    }

    private fun removeFromList(p: PhotoInfo) {
        list = list.filter { it.id != p.id }
        if (list.isEmpty()) finishWithResult()
        else {
            if (index >= list.size) index = list.size - 1
            applyViewer()
        }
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
        // v2.2.2 — 폰 공용 휴지통으로 옮겼다.
        if (requestCode == REQ_TRASH) {
            val p = list.getOrNull(index) ?: return
            if (resultCode == RESULT_OK) {
                // 예전 앱 휴지통 기록이 있으면 지운다(같은 사진을 두 번 관리하지 않게).
                prefs.restoreFromTrash(listOf(p.id))
                changed = true
                toast("휴지통으로 옮겼습니다 · 삼성 갤러리에서도 빠졌습니다")
                removeFromList(p)
            } else {
                toast("휴지통으로 옮기지 않았습니다")
            }
        }
    }

    // ---------------------------------------------------------------- 마무리
    private fun finishWithResult() {
        if (::video.isInitialized) video.release()
        // v2.2.3 — 마지막으로 보던 사진을 결과에 실어 보낸다(좌우로 넘겨 봤으면 그 자리로 돌아가게).
        val lastId = list.getOrNull(index)?.id ?: -1L
        setResult(
            if (changed) RESULT_OK else RESULT_CANCELED,
            Intent().putExtra(EXTRA_LAST_ID, lastId)
        )
        finish()
    }

    override fun onPause() {
        super.onPause()
        if (::video.isInitialized) video.pause()
        slideshowRunning = false
        slideshowHandler.removeCallbacks(slideshowTick)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::video.isInitialized) video.release()
        if (::pageAdapter.isInitialized) pageAdapter.close()
        images.clear()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
