package com.kimdongyun.jimigallery

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.kimdongyun.jimigallery.core.CategoryClassifier
import com.kimdongyun.jimigallery.core.DupFinder
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.Plan
import com.kimdongyun.jimigallery.core.PlanParser
import com.kimdongyun.jimigallery.core.TextUtil
import com.kimdongyun.jimigallery.core.UploadProgress
import com.kimdongyun.jimigallery.core.UploadStatus

class MainActivity : ComponentActivity() {

    companion object {
        private const val REQ_PERM = 101
        private const val REQ_TREE = 102
        private const val REQ_DELETE = 103
        private const val REQ_PHOTO = 104
        private const val REQ_NOTIF = 105
        private const val TAB_PHOTOS = 0
        private const val TAB_FOLDERS = 1
        private const val TAB_CLEAN = 2
        const val TAB_JIMI = 3
        const val EXTRA_START_TAB = "start_tab"
        private const val MAX_DELETE_BATCH = 800
        private const val JIMI_POLL_MS = 5000L
        private const val DOUBLE_BACK_MS = 2000L
        private val FILTERS = listOf("전체", "중요 ★", "스크린샷", "큰 사진(10MB↑)")
    }

    private lateinit var prefs: AppPrefs
    private lateinit var repo: PhotoRepository
    private lateinit var thumbs: ThumbCache

    private lateinit var content: FrameLayout
    private lateinit var progress: ProgressBar
    private lateinit var statusText: TextView
    private lateinit var selectionBar: LinearLayout
    private lateinit var selCountText: TextView
    private lateinit var selAllButton: Button
    private lateinit var tabViews: List<TextView>
    private lateinit var navItems: List<LinearLayout>
    private lateinit var navIcons: List<ImageView>
    private lateinit var searchRow: LinearLayout
    private lateinit var searchInput: EditText

    private var photos: List<PhotoInfo> = emptyList()
    private var filtered: List<PhotoInfo> = emptyList()

    /** 지금 화면에 깔린 사진 목록(사진 탭·앨범 상세·정리 결과). 선택과 크게 보기의 기준. */
    private var screenPhotos: List<PhotoInfo> = emptyList()
    private var currentTab = TAB_PHOTOS
    private var groupByDate = true
    private var filterIndex = 0
    private var adapter: GalleryListAdapter? = null

    /** v1.0.6: 지금 그리드의 드래그 다중 선택 도우미. */
    private var gridDrag: GridDragSelector? = null
    private var busy = false

    /** 앨범 탭에서 연 앨범(상세 보기). null 이면 앨범 목록. */
    private var albumDetail: Album? = null

    /** 정리 탭에서 연 결과 화면(중복·스크린샷·큰 사진). null 이면 정리 홈. */
    private var cleanScreen: CleanScreen? = null
    private var searchQuery = ""
    private var photoCountText: TextView? = null

    /** 홈에서 뒤로가기를 두 번 눌렀는지 판정하는 시계(테스트에서 바꿔 끼울 수 있게 분리). */
    internal var backClock: () -> Long = { System.currentTimeMillis() }
    private var lastBackAt = 0L

    private var pendingDeleteMsg = ""
    private var resultPhotos: List<PhotoInfo> = emptyList()

    // 삭제 확인창은 한 번에 800장까지만 받는다 — 많은 양은 나눠 차례로 띄운다.
    private var deleteQueue: List<PhotoInfo> = emptyList()
    private var deleteQueueFromPending = false
    private var deleteQueueDeleted = 0

    /** 지금 화면에 그려진 상태. 상태가 바뀌면 버튼까지 다시 그린다. */
    private var lastJimiStatus: UploadStatus = UploadStatus.IDLE

    // 지미 진행 상황(지미 탭)
    private lateinit var jobStore: JimiJobStore
    private var jimiBar: ProgressBar? = null
    private var jimiCountText: TextView? = null
    private var jimiStateText: TextView? = null
    private var jimiNoteText: TextView? = null
    private var checkingJimi = false
    private val pollHandler = Handler(Looper.getMainLooper())
    private val uploadListener: () -> Unit = {
        runOnUiThread { if (currentTab == TAB_JIMI) syncJimiViews() }
    }
    private val pollRunnable = object : Runnable {
        override fun run() {
            if (currentTab != TAB_JIMI) return
            val job = jobStore.load()
            if (job.status == UploadStatus.WAITING_JIMI && !busy) {
                checkJimiProgress(silent = true, showSpinner = false)
            } else {
                syncJimiViews()
            }
            pollHandler.postDelayed(this, JIMI_POLL_MS)
        }
    }

    // ---------------------------------------------------------------- lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = AppPrefs(this)
        repo = PhotoRepository(this)
        thumbs = ThumbCache(this)
        jobStore = JimiJobStore(this)

        content = findViewById(R.id.content)
        progress = findViewById(R.id.progress)
        statusText = findViewById(R.id.statusText)
        selectionBar = findViewById(R.id.selectionBar)
        selCountText = findViewById(R.id.selCount)
        selAllButton = findViewById(R.id.selAll)
        tabViews = listOf(
            findViewById<TextView>(R.id.tab0),
            findViewById<TextView>(R.id.tab1),
            findViewById<TextView>(R.id.tab2),
            findViewById<TextView>(R.id.tab3)
        )
        navItems = listOf(
            findViewById(R.id.nav0),
            findViewById(R.id.nav1),
            findViewById(R.id.nav2),
            findViewById(R.id.nav3)
        )
        navIcons = listOf(
            findViewById(R.id.navIcon0),
            findViewById(R.id.navIcon1),
            findViewById(R.id.navIcon2),
            findViewById(R.id.navIcon3)
        )
        tabViews.forEachIndexed { i, v -> v.setOnClickListener { selectTab(i) } }
        navItems.forEachIndexed { i, v -> v.setOnClickListener { selectTab(i) } }

        searchRow = findViewById(R.id.searchRow)
        searchInput = findViewById(R.id.searchInput)
        findViewById<ImageView>(R.id.btnSearch).setOnClickListener { openSearch() }
        findViewById<TextView>(R.id.searchClear).setOnClickListener { closeSearch() }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim().orEmpty()
                if (q == searchQuery) return
                searchQuery = q
                if (currentTab == TAB_PHOTOS) refreshPhotoList()
            }
        })

        // 안드로이드 표준 뒤로가기(OnBackPressedDispatcher) — 단계별로 되돌리고, 홈에서는 두 번 눌러야 종료된다.
        onBackPressedDispatcher.addCallback(this, backCallback)

        findViewById<ImageView>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<Button>(R.id.selJimi).setOnClickListener {
            val sel = selectedPhotos()
            hideSelectionBar()
            jimiUpload(sel)
        }
        findViewById<Button>(R.id.selSd).setOnClickListener {
            val sel = selectedPhotos()
            hideSelectionBar()
            moveToSd(sel) { CategoryClassifier.classify(it) }
        }
        findViewById<Button>(R.id.selDrive).setOnClickListener {
            val sel = selectedPhotos()
            hideSelectionBar()
            chooseDriveAction(sel)
        }
        findViewById<Button>(R.id.selDelete).setOnClickListener {
            val sel = selectedPhotos()
            hideSelectionBar()
            confirmDelete(sel)
        }
        findViewById<Button>(R.id.selClear).setOnClickListener {
            hideSelectionBar()
            status("선택을 해제했습니다")
        }
        selAllButton.setOnClickListener { toggleSelectAll() }

        selectTab(intent?.getIntExtra(EXTRA_START_TAB, TAB_PHOTOS) ?: TAB_PHOTOS)
        if (hasPhotoPermission()) {
            refreshPhotos()
        } else {
            requestPermissions(requiredPermissions(), REQ_PERM)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        val tab = intent?.getIntExtra(EXTRA_START_TAB, TAB_PHOTOS) ?: TAB_PHOTOS
        selectTab(tab)
    }

    override fun onResume() {
        super.onResume()
        // 백그라운드 작업이 시스템에 의해 중단됐으면 그 사실을 상태에 남긴다(이어서 하기 가능).
        val job = jobStore.load()
        if (job.status == UploadStatus.UPLOADING && !JimiUploadService.running) {
            jobStore.save(
                job.copy(
                    status = UploadStatus.FAILED,
                    error = "작업이 중단되었습니다. '이어서 업로드'를 누르면 ${job.done}장 다음부터 계속합니다.",
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        if (job.status == UploadStatus.APPLYING && !JimiApplyService.running) {
            jobStore.save(
                job.copy(
                    status = UploadStatus.FAILED,
                    op = JimiJob.OP_APPLY,
                    currentFolder = "",
                    error = "복사가 중단되었습니다. 'SD 카드에 적용'을 다시 누르면 이미 복사된 사진은 건너뛰고 나머지를 이어서 복사합니다.",
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        JimiUploadBus.add(uploadListener)
        if (hasPhotoPermission() && photos.isEmpty()) refreshPhotos()
        if (currentTab == TAB_JIMI) {
            showJimiScreen()
            startJimiPolling()
        }
    }

    override fun onPause() {
        super.onPause()
        JimiUploadBus.remove(uploadListener)
        pollHandler.removeCallbacks(pollRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        pollHandler.removeCallbacks(pollRunnable)
        gridDrag?.cancel()
        thumbs.clear()
    }

    private fun requiredPermissions(): Array<String> {
        val list = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            list.add(Manifest.permission.READ_MEDIA_IMAGES)
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            list.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        return list.toTypedArray()
    }

    private fun hasPhotoPermission(): Boolean =
        repo.accessState() != PhotoAccess.NONE

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERM) {
            if (hasPhotoPermission()) refreshPhotos() else showPermissionCard()
        }
    }

    // ---------------------------------------------------------------- data
    private fun refreshPhotos(extra: String? = null) {
        status("사진 목록을 읽는 중…")
        Thread {
            val list = repo.loadAll()
            val access = repo.accessState()
            runOnUiThread {
                photos = list
                applyFilter()
                rebuildScreen()
                val base = if (list.isEmpty()) "사진이 없습니다. 사진 권한을 확인해 주세요."
                else "사진 ${list.size}장 · ${TextUtil.formatBytes(list.sumOf { it.size })}"
                val notice = if (access == PhotoAccess.PARTIAL_SELECTED)
                    UploadProgress.partialAccessNote()
                else null
                status(listOfNotNull(base, notice, extra).joinToString("\n"))
            }
        }.start()
    }

    private fun applyFilter() {
        var list = photos
        if (searchQuery.isNotBlank()) {
            val q = searchQuery
            list = list.filter { it.name.contains(q, true) || it.bucket.contains(q, true) }
        }
        list = when (filterIndex) {
            1 -> list.filter { prefs.isImportant(it.id) }
            2 -> list.filter { it.isScreenshot }
            3 -> DupFinder.findLarge(list)
            else -> list
        }
        filtered = list
    }

    private fun rebuildScreen() {
        applyFilter()
        when (currentTab) {
            TAB_PHOTOS -> showPhotosScreen()
            TAB_FOLDERS -> if (albumDetail == null) showAlbumsScreen() else showAlbumDetail(albumDetail!!)
            TAB_CLEAN -> {
                val res = cleanScreen
                if (res == null) showCleanupScreen() else showCleanScreen(res)
            }
            else -> showJimiScreen()
        }
        updateNav()
    }

    private fun selectTab(index: Int) {
        currentTab = index
        albumDetail = null
        cleanScreen = null
        hideSelectionBar()
        if (index != TAB_PHOTOS && searchRow.visibility == View.VISIBLE) closeSearch(rebuild = false)
        rebuildScreen()
        if (index == TAB_JIMI) startJimiPolling() else pollHandler.removeCallbacks(pollRunnable)
    }

    /** 하단 알약 네비게이션의 선택 표시(파란 포인트 + 둥근 배경). */
    private fun updateNav() {
        tabViews.forEachIndexed { i, v ->
            val on = i == currentTab
            v.setTextColor(if (on) Palette.ACCENT else Palette.SUB_2)
            v.typeface = Typeface.create(Typeface.DEFAULT, if (on) Typeface.BOLD else Typeface.NORMAL)
        }
        navItems.forEachIndexed { i, v -> v.isSelected = i == currentTab }
        navIcons.forEachIndexed { i, v ->
            v.setColorFilter(if (i == currentTab) Palette.ACCENT else Palette.SUB_2)
        }
    }

    // ---------------------------------------------------------------- tab 1: 사진
    private fun showPhotosScreen() {
        content.removeAllViews()
        adapter = null
        photoCountText = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        content.addView(root, matchParent())

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(2), dp(12), dp(8))
        }
        header.addView(chip(if (groupByDate) "날짜별" else "폴더별") {
            groupByDate = !groupByDate
            rebuildScreen()
        })
        header.addView(chip(FILTERS[filterIndex]) { showFilterDialog() })
        val count = TextView(this).apply {
            text = "${filtered.size}장"
            textSize = 15f
            setTextColor(Palette.SUB)
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setPadding(dp(6), 0, dp(4), 0)
        }
        header.addView(count, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        photoCountText = count
        root.addView(header)

        if (filtered.isEmpty()) {
            screenPhotos = emptyList()
            root.addView(emptyView(if (photos.isEmpty()) "사진이 없습니다" else "조건에 맞는 사진이 없습니다"))
            return
        }

        val listView = ListView(this).apply {
            divider = null
            dividerHeight = 0
            setBackgroundColor(Palette.BG)
        }
        val ad = GalleryListAdapter(
            this, thumbs, prefs, cellPx(),
            { p -> onPhotoClick(p) },
            { p -> selectPhoto(p) },
            { v, e -> gridDrag?.onCellTouch(v, e) == true }
        )
        ad.rows = buildRows(filtered)
        screenPhotos = filtered
        attachGrid(listView, ad)
        root.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /**
     * 검색어·필터가 바뀔 때 목록만 다시 그린다.
     * 화면을 통째로 다시 만들면 검색 입력의 포커스와 커서가 사라지므로 목록만 바꾼다.
     */
    private fun refreshPhotoList() {
        applyFilter()
        val ad = adapter
        if (ad != null && currentTab == TAB_PHOTOS && albumDetail == null && cleanScreen == null) {
            screenPhotos = filtered
            ad.rows = buildRows(filtered)
            photoCountText?.text = "${filtered.size}장"
        } else {
            rebuildScreen()
        }
    }

    private fun buildRows(list: List<PhotoInfo>): List<GalleryListAdapter.Row> {
        val rows = ArrayList<GalleryListAdapter.Row>()
        if (groupByDate) {
            val groups = list.groupBy { TextUtil.dayKey(it.time) }.toList().sortedByDescending { it.first }
            for ((_, group) in groups) {
                rows.add(
                    GalleryListAdapter.Row.Header(
                        TextUtil.dayLabel(group.first().time),
                        "${group.size}장 · ${TextUtil.formatBytes(group.sumOf { it.size })}"
                    )
                )
                group.sortedByDescending { it.time }.chunked(3)
                    .forEach { rows.add(GalleryListAdapter.Row.PhotoRow(it)) }
            }
        } else {
            val groups = list.groupBy { it.bucket }.toList().sortedByDescending { it.second.size }
            for ((bucket, group) in groups) {
                rows.add(
                    GalleryListAdapter.Row.Header(
                        bucket,
                        "${group.size}장 · ${TextUtil.formatBytes(group.sumOf { it.size })}"
                    )
                )
                group.sortedByDescending { it.time }.chunked(3)
                    .forEach { rows.add(GalleryListAdapter.Row.PhotoRow(it)) }
            }
        }
        return rows
    }

    private fun onPhotoClick(p: PhotoInfo) {
        val ad = adapter
        if (ad != null && ad.selected.isNotEmpty()) {
            ad.toggleSelection(p)
            if (ad.selected.isEmpty()) hideSelectionBar() else showSelectionBar()
            return
        }
        PhotoActivity.start(this, p.id, screenPhotos.map { it.id }, REQ_PHOTO)
    }

    private fun selectPhoto(p: PhotoInfo) {
        val ad = adapter ?: return
        ad.toggleSelection(p)
        if (ad.selected.isEmpty()) hideSelectionBar() else showSelectionBar()
    }

    private fun showFilterDialog() {
        AlertDialog.Builder(this)
            .setTitle("무엇을 볼까요?")
            .setItems(FILTERS.toTypedArray()) { _, which ->
                filterIndex = which
                rebuildScreen()
            }
            .show()
    }

    // ---------------------------------------------------------------- tab 2: 앨범
    /** 앨범 목록 — 삼성 갤러리처럼 3열 정사각 둥근 카드. */
    private fun showAlbumsScreen() {
        content.removeAllViews()
        adapter = null
        screenPhotos = emptyList()
        val scroll = ScrollView(this).apply { setBackgroundColor(Palette.BG) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(2), dp(6), dp(24))
        }
        scroll.addView(box)
        content.addView(scroll, matchParent())

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(2), dp(8), dp(10))
        }
        head.addView(TextView(this).apply {
            text = "앨범"
            textSize = 25f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Palette.TEXT)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(TextView(this).apply {
            text = "${photos.size}장"
            textSize = 14f
            setTextColor(Palette.SUB)
        })
        box.addView(head)

        val list = albums()
        if (list.isEmpty()) {
            box.addView(emptyView("앨범이 없습니다"))
            return
        }

        val grid = LinearLayout(this).apply {
            id = R.id.albumGrid
            orientation = LinearLayout.VERTICAL
        }
        box.addView(grid)
        val size = albumCellPx()
        for (row in list.chunked(3)) {
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (a in row) line.addView(albumCard(a, size))
            for (i in row.size until 3) {
                line.addView(View(this), LinearLayout.LayoutParams(size, size).apply {
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                })
            }
            grid.addView(line)
        }
    }

    private fun albumCellPx(): Int {
        val w = resources.displayMetrics.widthPixels
        // 바깥 여백 6dp×2 + 카드 사이 여백 3dp×2×3
        return (w - dp(12) - dp(18)) / 3
    }

    /** 기본 앨범(최근 항목·즐겨찾기·스크린샷) + 폰의 폴더(다운로드·세방·버스·카메라…). */
    private fun albums(): List<Album> {
        val out = ArrayList<Album>()
        val important = photos.filter { prefs.isImportant(it.id) }
        val shots = photos.filter { it.isScreenshot }
        if (photos.isNotEmpty()) {
            out.add(Album("최근 항목", photos.size, photos.sumOf { it.size }, photos.first(), photos))
        }
        out.add(
            Album(
                "즐겨찾기", important.size, important.sumOf { it.size },
                important.firstOrNull(), important
            )
        )
        out.add(Album("스크린샷", shots.size, shots.sumOf { it.size }, shots.firstOrNull(), shots))
        for ((name, count, bytes) in repo.folders(photos)) {
            if (name == "스크린샷" && shots.isNotEmpty()) continue
            val inFolder = photos.filter { it.bucket == name }.sortedByDescending { it.time }
            out.add(Album(name, count, bytes, inFolder.firstOrNull(), inFolder))
        }
        return out
    }

    /** 앨범 카드 하나 — 대표 사진 위에 아래쪽 어두운 그라데이션 + 큼지막한 이름 + 장수. */
    private fun albumCard(a: Album, size: Int): FrameLayout {
        val card = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                setMargins(dp(3), dp(3), dp(3), dp(3))
            }
            background = roundedBackground(Palette.CARD, dp(16))
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
            contentDescription = "앨범 ${a.title} ${a.count}장"
            setOnClickListener {
                albumDetail = a
                rebuildScreen()
            }
        }
        card.addView(View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Palette.CARD_2)
        })

        val thumb = a.thumb
        if (thumb != null) {
            val iv = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = a.title
            }
            card.addView(iv)
            thumbs.load(thumb, size) { bmp -> if (bmp != null) iv.setImageBitmap(bmp) }
        } else {
            card.addView(ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(44), dp(44)).apply { gravity = Gravity.CENTER }
                setImageResource(if (a.title == "즐겨찾기") R.drawable.ic_clean else R.drawable.ic_albums)
                setColorFilter(Palette.SUB_2)
            })
        }

        card.addView(View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            background = bottomFade()
        })

        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(9))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.BOTTOM }
        }
        texts.addView(TextView(this).apply {
            text = if (a.title == "즐겨찾기") "즐겨찾기 ★" else a.title
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Palette.TEXT)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        })
        texts.addView(TextView(this).apply {
            text = "${a.count}"
            textSize = 13f
            setTextColor(Palette.SUB)
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        })
        card.addView(texts)
        return card
    }

    /** 앨범 카드를 눌렀을 때 — 그 앨범 사진만 3열로 보여 준다. 뒤로가기로 앨범 목록에 돌아온다. */
    private fun showAlbumDetail(stored: Album) {
        // 사진 목록이 바뀌었으면(삭제·정리 후) 앨범 내용을 다시 계산한다.
        val a = albums().firstOrNull { it.title == stored.title }
            ?: if (stored.title == "최근 항목") Album(stored.title, 0, 0, null, emptyList()) else stored
        albumDetail = a
        content.removeAllViews()
        adapter = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        content.addView(root, matchParent())

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(2), dp(14), dp(6))
        }
        head.addView(TextView(this).apply {
            id = R.id.albumBack
            text = "‹"
            textSize = 30f
            setTextColor(Palette.TEXT)
            gravity = Gravity.CENTER
            setPadding(dp(10), 0, dp(10), dp(2))
            contentDescription = "앨범 목록으로"
            setOnClickListener {
                albumDetail = null
                rebuildScreen()
            }
        })
        head.addView(TextView(this).apply {
            text = if (a.title == "즐겨찾기") "즐겨찾기 ★" else a.title
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Palette.TEXT)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(TextView(this).apply {
            text = "${a.photos.size}장"
            textSize = 14f
            setTextColor(Palette.SUB)
        })
        root.addView(head)

        val list = a.photos.sortedByDescending { it.time }
        screenPhotos = list
        if (list.isEmpty()) {
            root.addView(emptyView("이 앨범에는 사진이 없습니다"))
            return
        }
        val listView = ListView(this).apply {
            divider = null
            dividerHeight = 0
            setBackgroundColor(Palette.BG)
        }
        val ad = GalleryListAdapter(
            this, thumbs, prefs, cellPx(),
            { p -> onPhotoClick(p) },
            { p -> selectPhoto(p) },
            { v, e -> gridDrag?.onCellTouch(v, e) == true }
        )
        ad.rows = buildRows(list)
        attachGrid(listView, ad)
        root.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    // ---------------------------------------------------------------- tab 3: 정리
    private fun showCleanupScreen() {
        content.removeAllViews()
        adapter = null
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(20))
        }
        scroll.addView(box)
        content.addView(scroll, matchParent())

        box.addView(card(
            "내 사진 현황",
            "사진 ${photos.size}장 · 합계 ${TextUtil.formatBytes(photos.sumOf { it.size })}\n" +
                "스크린샷 ${DupFinder.findScreenshots(photos).size}장 · " +
                "큰 사진(10MB↑) ${DupFinder.findLarge(photos).size}장\n" +
                "원본은 서버에 올라가지 않습니다. 폰과 SD 카드에만 있습니다.",
            emptyList()
        ))

        val dups = DupFinder.findDuplicates(photos)
        box.addView(card(
            "중복·유사 사진",
            if (dups.isEmpty()) "중복으로 보이는 사진이 없습니다."
            else "중복 묶음 ${dups.size}개 · 정리하면 약 ${TextUtil.formatBytes(dups.sumOf { it.wastedBytes })} 절약",
            listOf("중복 찾아 정리" to { openDupScreen(dups) })
        ))

        val shots = DupFinder.findScreenshots(photos)
        box.addView(card(
            "스크린샷",
            if (shots.isEmpty()) "스크린샷이 없습니다."
            else "스크린샷 ${shots.size}장 (${TextUtil.formatBytes(shots.sumOf { it.size })})",
            listOf("스크린샷 보기" to { openPhotoScreen("스크린샷", "지우거나 SD 카드로 옮길 수 있습니다", shots) })
        ))

        val big = DupFinder.findLarge(photos)
        box.addView(card(
            "큰 사진 (10MB 이상)",
            if (big.isEmpty()) "10MB가 넘는 사진이 없습니다."
            else "${big.size}장 · ${TextUtil.formatBytes(big.sumOf { it.size })}",
            listOf("큰 사진 보기" to { openPhotoScreen("큰 사진", "폰 용량을 많이 차지합니다", big) })
        ))

        val tree = prefs.treeUri
        box.addView(card(
            "SD 카드 폴더",
            if (tree == null) "아직 폴더를 고르지 않았습니다. 'SD 카드 고르기'를 눌러 한 번만 지정하면 됩니다."
            else "지정된 폴더: ${prettyTree(tree)}",
            listOf("SD 카드 고르기" to { chooseSdFolder() })
        ))
    }

    // ---------------------------------------------------------------- tab 3 결과 화면
    /** 앨범 카드 하나(최근 항목·즐겨찾기·스크린샷·폰 폴더). */
    private data class Album(
        val title: String,
        val count: Int,
        val bytes: Long,
        val thumb: PhotoInfo?,
        val photos: List<PhotoInfo>
    )

    /** 정리 탭의 결과 화면(중복 묶음 / 사진 목록). 뒤로가기 한 번이면 정리 홈으로 돌아온다. */
    private sealed class CleanScreen {
        class Dup(val groups: List<DupFinder.DupGroup>) : CleanScreen()
        class Photos(val title: String, val subtitle: String, val list: List<PhotoInfo>) : CleanScreen()
    }

    private fun showCleanScreen(screen: CleanScreen) {
        when (screen) {
            is CleanScreen.Dup -> showDupResult(screen.groups)
            is CleanScreen.Photos -> showPhotoResult(screen.title, screen.subtitle, screen.list)
        }
    }

    private fun openDupScreen(dups: List<DupFinder.DupGroup>) {
        if (dups.isEmpty()) {
            toast("중복 사진이 없습니다")
            return
        }
        cleanScreen = CleanScreen.Dup(dups)
        rebuildScreen()
    }

    private fun openPhotoScreen(title: String, subtitle: String, list: List<PhotoInfo>) {
        cleanScreen = CleanScreen.Photos(title, subtitle, list)
        rebuildScreen()
    }

    /** 결과 화면을 닫고 정리 홈으로 돌아간다. */
    private fun closeCleanScreen() {
        cleanScreen = null
        rebuildScreen()
    }

    private fun showDupResult(dups: List<DupFinder.DupGroup>) {
        // 사진을 지운 뒤 다시 그릴 때는 이미 지워진 사진을 빼고 보여 준다.
        val alive = photos.mapTo(HashSet()) { it.id }
        val groups = dups.mapNotNull { g ->
            val left = g.photos.filter { alive.contains(it.id) }
            if (left.isEmpty()) null else DupFinder.DupGroup(left, g.reason)
        }
        val removable = groups.flatMap { it.removable }
        resultPhotos = removable
        content.removeAllViews()
        adapter = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        content.addView(root, matchParent())
        root.addView(titleBar("중복 ${groups.size}묶음"))
        root.addView(TextView(this).apply {
            text = "묶음마다 큰 사진(★ 없는 쪽)을 남기고 나머지를 지웁니다.\n" +
                "지우기 전에 SD 카드로 옮길 수 있습니다.\n대상 ${removable.size}장 · 약 ${TextUtil.formatBytes(groups.sumOf { it.wastedBytes })}"
            textSize = 15f
            setTextColor(Palette.SUB)
            setPadding(dp(18), dp(2), dp(18), dp(8))
        })
        val listView = ListView(this).apply { setBackgroundColor(Palette.BG) }
        val ad = GalleryListAdapter(
            this, thumbs, prefs, cellPx(),
            { p -> onPhotoClick(p) },
            { p -> selectPhoto(p) },
            { v, e -> gridDrag?.onCellTouch(v, e) == true }
        )
        val rows = ArrayList<GalleryListAdapter.Row>()
        for ((i, g) in groups.withIndex()) {
            rows.add(GalleryListAdapter.Row.Header("묶음 ${i + 1}", "${g.photos.size}장 중 ${g.removable.size}장 삭제 추천 · ${g.reason}"))
            rows.add(GalleryListAdapter.Row.PhotoRow(g.photos))
        }
        ad.rows = rows
        screenPhotos = groups.flatMap { it.photos }
        attachGrid(listView, ad)
        root.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        bar.addView(button("SD 카드로 옮기기") { moveToSd(resultPhotos) { CategoryClassifier.classify(it) } }, weight())
        bar.addView(button("지우기") { confirmDelete(resultPhotos) }, weight())
        bar.addView(button("닫기") { closeCleanScreen() }, weight())
        root.addView(bar)
    }

    private fun showPhotoResult(title: String, subtitle: String, list0: List<PhotoInfo>) {
        // 사진을 지운 뒤 다시 그릴 때는 이미 지워진 사진을 빼고 보여 준다.
        val alive = photos.mapTo(HashSet()) { it.id }
        val list = list0.filter { alive.contains(it.id) }
        content.removeAllViews()
        adapter = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        content.addView(root, matchParent())
        root.addView(titleBar("$title · ${list.size}장"))
        root.addView(TextView(this).apply {
            text = subtitle
            textSize = 15f
            setTextColor(Palette.SUB)
            setPadding(dp(18), dp(2), dp(18), dp(8))
        })
        screenPhotos = list
        if (list.isEmpty()) {
            root.addView(emptyView("해당 사진이 없습니다"))
            return
        }
        val listView = ListView(this).apply { setBackgroundColor(Palette.BG) }
        val ad = GalleryListAdapter(
            this, thumbs, prefs, cellPx(),
            { p -> onPhotoClick(p) },
            { p -> selectPhoto(p) },
            { v, e -> gridDrag?.onCellTouch(v, e) == true }
        )
        ad.rows = list.chunked(3).map { GalleryListAdapter.Row.PhotoRow(it) }
        attachGrid(listView, ad)
        root.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun chosen(): List<PhotoInfo> {
            val sel = list.filter { ad.selected.contains(it.id) }
            return if (sel.isEmpty()) list else sel
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        bar.addView(button("전체 선택") {
            list.forEach { ad.selected.add(it.id) }
            ad.notifyDataSetChanged()
            toast("${list.size}장 선택")
        }, weight())
        bar.addView(button("SD로") { moveToSd(chosen()) { CategoryClassifier.classify(it) } }, weight())
        bar.addView(button("지우기") { confirmDelete(chosen()) }, weight())
        bar.addView(button("닫기") { closeCleanScreen() }, weight())
        root.addView(bar)
    }

    // ---------------------------------------------------------------- tab 4: 지미
    /**
     * '지미' 탭 — 한 번에 1단계만.
     * 맨 위 카드에 지금 상태에서 할 일 한 가지(필요할 때만 보조 하나)만 크게 보여 준다.
     * 서버 연결·서버 썸네일 정리 같은 설정성 기능은 '설정' 화면으로 옮겼다(v1.0.4).
     */
    private fun showJimiScreen() {
        content.removeAllViews()
        adapter = null
        jimiBar = null
        jimiCountText = null
        jimiStateText = null
        jimiNoteText = null
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(20))
        }
        scroll.addView(box)
        content.addView(scroll, matchParent())

        val job = jobStore.load()
        lastJimiStatus = job.status

        // 서버가 아직 연결되지 않았을 때만 맨 위에 한 줄로 알린다.
        if (prefs.apiToken.isBlank()) {
            box.addView(serverNeededBanner())
        }

        box.addView(jimiHeroCard(job))

        val important = photos.filter { prefs.isImportant(it.id) }
        box.addView(if (important.isEmpty()) collapsedDriveRow() else driveCard(important))

        box.addView(card(
            "이렇게 쓰면 됩니다",
            "위 카드의 버튼만 순서대로 누르면 됩니다.\n" +
                "사진 보내기 → (지미가 정리안 작성) → SD 카드에 적용 → 남은 원본 정리\n" +
                "보내기와 적용 모두 앱을 나가거나 화면을 꺼도 계속됩니다. " +
                "SD 카드에 이미 있는 사진은 복사하지 않고 폴더만 옮깁니다.",
            emptyList()
        ))
    }

    /** 서버 주소·토큰이 없을 때의 한 줄 안내(평상시에는 보이지 않는다). */
    private fun serverNeededBanner(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(8), dp(10))
            background = roundedBackground(Color.parseColor("#2A2210"), dp(14))
        }
        row.addView(TextView(this).apply {
            text = "서버 연결 필요 — 설정에서 서버 주소와 API 토큰을 넣어 주세요"
            textSize = 15f
            setTextColor(Palette.WARN)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(smallButton("설정 열기") { openSettings() })
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(0, dp(6), 0, dp(2))
        row.layoutParams = lp
        return row
    }

    private fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))

    /** 보낼 사진: 화면에서 폴더·필터를 골랐으면 그 목록, 아니면 전체. */
    private fun uploadTarget(): List<PhotoInfo> =
        albumDetail?.photos
            ?: if (filterIndex != 0 || searchQuery.isNotBlank()) filtered else photos

    /**
     * 지미 탭의 메인 카드. 상태마다 '지금 할 일' 한 가지(필요하면 보조 하나)만 보여 준다.
     * - IDLE: 지미에게 정리 맡기기
     * - UPLOADING: 진행률 + 업로드 취소
     * - WAITING_JIMI: 지미가 올려 둔 정리안 확인
     * - READY: 정리안 요약 + SD 카드에 적용 (보조: 미리보기)
     * - APPLYING: 진행률·현재 폴더 + 적용 중단
     * - APPLIED(원본 남음): 남은 옛날 원본 정리하기
     * - APPLIED(남은 원본 없음): 새로 정리 맡기기
     * - FAILED: 오류 사유 + 이어서 하기 / 처음부터 다시 하기
     */
    private fun jimiHeroCard(job: JimiJob): LinearLayout {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = roundedBackground(Palette.CARD, dp(18), Palette.DIVIDER)
        }

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "지미 정리"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Palette.TEXT)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(TextView(this).apply {
            text = job.status.label
            textSize = 15f
            setTextColor(statusColor(job.status))
            setPadding(dp(10), dp(3), dp(10), dp(3))
            background = roundedBackground(statusBackground(job.status), dp(12))
        })
        box.addView(head)

        val showProgress = job.status == UploadStatus.UPLOADING ||
            job.status == UploadStatus.APPLYING ||
            (job.status == UploadStatus.FAILED && job.total > 0)
        if (showProgress) {
            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = job.barPercent
                progressTintList = ColorStateList.valueOf(statusColor(job.status))
                progressBackgroundTintList = ColorStateList.valueOf(Palette.DIVIDER)
            }
            val barLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(18))
            barLp.topMargin = dp(10)
            box.addView(bar, barLp)
            jimiBar = bar

            val count = TextView(this).apply {
                text = UploadProgress.countPercent(job.done, job.total)
                textSize = 26f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Palette.TEXT)
                setPadding(0, dp(8), 0, 0)
            }
            box.addView(count)
            jimiCountText = count
        }

        val state = TextView(this).apply {
            text = jimiStateLine(job)
            textSize = 17f
            setTextColor(Palette.ACCENT)
            setPadding(0, if (showProgress) dp(2) else dp(8), 0, 0)
        }
        box.addView(state)
        jimiStateText = state

        val note = TextView(this).apply {
            text = UploadProgress.statusNote(job.status, job.updatedAt, job.error)
            textSize = 15f
            setTextColor(Palette.SUB)
            setPadding(0, dp(4), 0, dp(2))
        }
        box.addView(note)
        jimiNoteText = note

        val pending = jobStore.pendingDeleteIds()
        when (job.status) {
            UploadStatus.IDLE -> {
                val target = uploadTarget()
                box.addView(bodyText(
                    "썸네일(긴 변 640px, 30~60KB)과 사진 정보만 서울 서버로 보냅니다. 원본은 보내지 않습니다.\n" +
                        "보낼 사진: ${target.size}장"
                ))
                box.addView(mainAction("지미에게 정리 맡기기 (${target.size}장)") { jimiUpload(target) })
            }
            UploadStatus.UPLOADING -> {
                box.addView(mainAction("업로드 취소") { cancelJimiUpload() })
            }
            UploadStatus.WAITING_JIMI -> {
                box.addView(bodyText("지미가 알아서 확인하고 정리안을 올려 둡니다. 이 화면에서도 자동으로 확인합니다."))
                box.addView(secondaryAction("정리안 지금 확인") { jimiFetchPlan() })
            }
            UploadStatus.READY -> {
                planPreviewLines()?.let { box.addView(bodyText(it)) }
                box.addView(mainAction("SD 카드에 적용") { jimiApplyPlan() })
                box.addView(secondaryAction("미리보기") { jimiPreviewPlan() })
            }
            UploadStatus.APPLYING -> {
                box.addView(mainAction("적용 중단") { cancelApply() })
            }
            UploadStatus.APPLIED -> {
                if (pending.isNotEmpty()) {
                    box.addView(bodyText("SD 카드로 정리된 사진의 폰·옛 폴더 원본 ${pending.size}장이 남아 있습니다.\n" +
                        "확인창에서 '허용'을 누르면 지웁니다. 800장씩 나눠 확인합니다."))
                    box.addView(mainAction("남은 옛날 원본 정리하기 (${pending.size}장)") { startPendingDelete() })
                } else {
                    box.addView(bodyText("SD 카드로 정리가 모두 끝났습니다. 지울 원본도 남아 있지 않습니다."))
                    box.addView(mainAction("새로 정리 맡기기") { jimiUpload(uploadTarget()) })
                }
            }
            UploadStatus.FAILED -> {
                if (job.isApplyOp) {
                    box.addView(mainAction("이어서 하기") { jimiApplyPlan() })
                } else if (UploadProgress.canResume(job.status, job.done, job.total)) {
                    box.addView(mainAction("이어서 하기") { resumeJimiUpload() })
                    box.addView(secondaryAction("처음부터 다시 하기") { jimiUpload(uploadTarget()) })
                } else {
                    box.addView(mainAction("처음부터 다시 하기") { jimiUpload(uploadTarget()) })
                }
            }
        }

        val wrapLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        wrapLp.setMargins(0, dp(6), 0, dp(6))
        wrap.addView(box, wrapLp)
        return wrap
    }

    /** 큰 메인 버튼 — 지금 할 일 하나(파란 채움). */
    private fun mainAction(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 19f
        isAllCaps = false
        minHeight = dp(62)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.WHITE)
        background = roundedBackground(Palette.ACCENT, dp(16))
        setPadding(dp(10), 0, dp(10), 0)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) }
    }

    /** 보조 버튼 — 있어도 그만인 확인용(어두운 테두리). */
    private fun secondaryAction(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 16f
        isAllCaps = false
        minHeight = dp(48)
        setTextColor(Palette.ACCENT)
        background = roundedBackground(Palette.CARD_2, dp(14), Palette.DIVIDER)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) }
    }

    private fun bodyText(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 15f
        setTextColor(Palette.SUB)
        setPadding(0, dp(8), 0, 0)
    }

    /** READY 상태에서 정리안 요약(폴더별 장수 상위 5개)을 한눈에. */
    private fun planPreviewLines(): String? {
        val plan = currentPlan() ?: return null
        if (plan.items.isEmpty()) return null
        val folders = plan.countByFolder().entries.sortedByDescending { it.value }
        val shown = folders.take(5).joinToString(" · ") { "${it.key} ${it.value}" }
        val more = if (folders.size > 5) " 외 ${folders.size - 5}개 폴더" else ""
        return "대상 ${plan.items.size}장 · 폴더 ${folders.size}개\n$shown$more"
    }

    /** 중요 ★ 사진이 없을 때는 드라이브 백업 카드를 한 줄로 접어 둔다. */
    private fun collapsedDriveRow(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundedBackground(Palette.CARD, dp(18), Palette.DIVIDER)
        }
        row.addView(TextView(this).apply {
            text = "중요 ★ 사진 드라이브 백업 — ★ 표시한 사진이 없습니다"
            textSize = 15f
            setTextColor(Palette.SUB)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(0, dp(6), 0, dp(6))
        row.layoutParams = lp
        return row
    }

    private fun driveCard(important: List<PhotoInfo>): LinearLayout = card(
        "중요 사진 드라이브 백업",
        "중요 ★ 표시한 사진: ${important.size}장\n" +
            "① 지미에게 맡기기: 고화질 원본을 서울 서버 대기열에 올리면 지미가 구글 드라이브 폴더로 옮겨 둡니다.\n" +
            "② 드라이브 앱으로 보내기: 폰의 드라이브 앱으로 바로 공유합니다.",
        listOf(
            "지미에게 드라이브 백업" to { jimiQueueDrive(important) },
            "드라이브 앱으로 보내기" to { sendToDriveApp(important) }
        )
    )

    private fun jimiStateLine(job: JimiJob): String = when (job.status) {
        UploadStatus.IDLE -> "아직 보낸 작업이 없습니다"
        UploadStatus.UPLOADING -> UploadProgress.uploadLabel(job.done, job.total)
        UploadStatus.WAITING_JIMI -> UploadProgress.waitingLabel(
            if (job.serverCount > 0) job.serverCount else job.total,
            job.lastCheckAt
        )
        UploadStatus.READY -> UploadProgress.readyLabel(
            if (job.planTotal > 0) job.planTotal else job.total,
            job.planFolders
        )
        UploadStatus.APPLYING -> UploadProgress.copyStateLine(job.currentFolder)
        UploadStatus.APPLIED -> job.planSummary.ifBlank {
            UploadProgress.appliedLabel(job.total, job.done, 0)
        }
        UploadStatus.FAILED -> when {
            job.isApplyOp -> "복사 중단 · ${UploadProgress.countPercent(job.done, job.total)}"
            else -> UploadProgress.failedLabel(job.done, job.total)
        }
    }

    private fun currentPlan(): Plan? =
        prefs.lastPlanJson?.let { runCatching { PlanParser.parse(it) }.getOrNull() }

    private fun statusColor(status: UploadStatus): Int = when (status) {
        UploadStatus.UPLOADING -> Color.parseColor("#7FB2FF")
        UploadStatus.WAITING_JIMI -> Palette.WARN
        UploadStatus.READY -> Palette.OK
        UploadStatus.APPLYING -> Color.parseColor("#C4B5FD")
        UploadStatus.APPLIED -> Color.parseColor("#5EEAD4")
        UploadStatus.FAILED -> Palette.DANGER
        UploadStatus.IDLE -> Palette.SUB
    }

    private fun statusBackground(status: UploadStatus): Int = when (status) {
        UploadStatus.UPLOADING -> Palette.ACCENT_SOFT
        UploadStatus.WAITING_JIMI -> Color.parseColor("#2E2410")
        UploadStatus.READY -> Color.parseColor("#12281A")
        UploadStatus.APPLYING -> Color.parseColor("#221633")
        UploadStatus.APPLIED -> Color.parseColor("#0F2624")
        UploadStatus.FAILED -> Color.parseColor("#3A1518")
        UploadStatus.IDLE -> Color.parseColor("#1F1F23")
    }

    /** 저장된 상태를 화면(진행 카드)에 반영한다. 지미 탭이 아니면 아무 것도 하지 않는다. */
    private fun updateJimiViews(job: JimiJob) {
        val bar = jimiBar ?: return
        if (bar.isIndeterminate) return
        bar.progress = job.barPercent
        bar.progressTintList = ColorStateList.valueOf(statusColor(job.status))
        jimiCountText?.text = UploadProgress.countPercent(job.done, job.total)
        jimiStateText?.text = jimiStateLine(job)
        jimiNoteText?.text = UploadProgress.statusNote(job.status, job.updatedAt, job.error)
    }

    /**
     * 저장된 진행 상태를 화면에 반영한다.
     * 상태가 바뀌었으면(예: 복사 중 → 적용 완료) 버튼·카드까지 다시 그린다.
     */
    private fun syncJimiViews() {
        val job = jobStore.load()
        if (job.status != lastJimiStatus) {
            val before = lastJimiStatus
            lastJimiStatus = job.status
            showJimiScreen()
            if (before == UploadStatus.APPLYING && job.status == UploadStatus.APPLIED) {
                toast(
                    if (jobStore.pendingDeleteIds().isEmpty()) "SD 카드 복사 완료!"
                    else "SD 카드 복사 완료! '원본 정리'를 눌러 주세요."
                )
            }
        } else {
            updateJimiViews(job)
        }
    }

    private fun startJimiPolling() {
        pollHandler.removeCallbacks(pollRunnable)
        pollHandler.postDelayed(pollRunnable, JIMI_POLL_MS)
    }

    // ---------------------------------------------------------------- 지미 작업
    private fun jimiUpload(list: List<PhotoInfo>) {
        if (!ensureServerReady()) return
        if (list.isEmpty()) {
            toast("보낼 사진이 없습니다")
            return
        }
        if (JimiUploadService.running) {
            toast("이미 지미에게 보내는 중입니다. 위 진행률을 봐 주세요.")
            return
        }
        if (busy) {
            toast("지금 다른 작업 중입니다(사진 옮기기·복사). 끝난 뒤 다시 눌러 주세요.")
            return
        }
        askNotificationPermissionIfNeeded()
        val ids = list.map { it.id }.toLongArray()
        val prev = jobStore.load()
        jobStore.save(
            prev.copy(
                status = UploadStatus.UPLOADING,
                op = JimiJob.OP_UPLOAD,
                total = list.size,
                done = 0,
                failed = 0,
                error = null,
                planTotal = 0,
                planFolders = 0,
                planSummary = "",
                updatedAt = System.currentTimeMillis()
            )
        )
        try {
            JimiUploadService.start(this, ids)
        } catch (e: Exception) {
            jobStore.save(
                jobStore.load().copy(
                    status = UploadStatus.FAILED,
                    error = "백그라운드 업로드를 시작하지 못했습니다: ${e.message}",
                    updatedAt = System.currentTimeMillis()
                )
            )
            toast("업로드를 시작하지 못했습니다: ${e.message}")
            showJimiScreen()
            return
        }
        status("지미에게 보내기 시작… 화면을 나가도 계속됩니다.")
        if (currentTab != TAB_JIMI) {
            currentTab = TAB_JIMI
            rebuildScreen()
        } else {
            showJimiScreen()
        }
        startJimiPolling()
    }

    private fun resumeJimiUpload() {
        if (!ensureServerReady()) return
        if (JimiUploadService.running) {
            toast("이미 지미에게 보내는 중입니다.")
            return
        }
        val ids = jobStore.jobIds()
        if (ids.isEmpty()) {
            toast("이어서 보낼 사진 목록이 없습니다. 처음부터 다시 보내 주세요.")
            return
        }
        askNotificationPermissionIfNeeded()
        try {
            JimiUploadService.start(this, ids.toLongArray())
            status("${jobStore.load().done}장 다음부터 이어서 보냅니다…")
            startJimiPolling()
        } catch (e: Exception) {
            toast("이어서 시작하지 못했습니다: ${e.message}")
        }
    }

    private fun cancelJimiUpload() {
        val job = jobStore.load()
        AlertDialog.Builder(this)
            .setTitle("업로드를 취소할까요?")
            .setMessage("지금까지 보낸 ${job.done}장은 서버에 남습니다. 나머지 ${(job.total - job.done).coerceAtLeast(0)}장은 보내지 않습니다.")
            .setPositiveButton("취소하기") { _, _ ->
                JimiUploadService.cancel(this)
                toast("업로드를 취소했습니다")
            }
            .setNegativeButton("계속 보내기", null)
            .show()
    }

    private fun askNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
    }

    /** '정리안 지금 확인' — 서버에서 지미 정리안을 확인하고 화면 상태를 갱신한다. */
    private fun jimiFetchPlan() {
        if (!ensureServerReady()) return
        checkJimiProgress(silent = false, showSpinner = true)
    }

    private fun checkJimiProgress(silent: Boolean, showSpinner: Boolean) {
        val job = jobStore.load()
        val sid = job.sessionId ?: prefs.sessionId
        if (sid.isNullOrBlank()) {
            if (!silent) toast("먼저 '지미에게 정리 맡기기'를 눌러 주세요")
            return
        }
        if (job.isUploading) {
            if (!silent) toast("아직 업로드 중입니다 · ${UploadProgress.uploadLabel(job.done, job.total)}")
            updateJimiViews(job)
            return
        }
        if (checkingJimi) return
        if (prefs.apiToken.isBlank()) {
            if (!silent) toast("설정에서 API 토큰을 넣어 주세요")
            return
        }
        checkingJimi = true
        if (showSpinner) {
            progress.visibility = View.VISIBLE
            jimiBar?.isIndeterminate = true
            jimiStateText?.text = "서버에서 지미 정리안 확인 중…"
            jimiNoteText?.text = "잠시만 기다려 주세요."
            status("서버에서 지미 정리안 확인 중…")
        }
        Thread {
            var updated: JimiJob? = null
            var msg: String
            var arrived = false
            try {
                val client = JimiClient(prefs.serverUrl, prefs.apiToken)
                val info = client.sessionInfo(sid)
                val now = System.currentTimeMillis()
                val count = info?.photoCount ?: job.total
                if (info == null) {
                    msg = "세션을 찾지 못했습니다. 서버 썸네일을 지웠거나 서버 주소가 다를 수 있습니다."
                } else if (info.photoCount <= 0 && !info.planReady &&
                    job.status != UploadStatus.APPLIED && job.status != UploadStatus.READY
                ) {
                    // 서버에 한 장도 없다면 '분류 대기'로 보이면 안 된다(0장 완료 오표시 방지).
                    updated = job.copy(
                        status = UploadStatus.FAILED,
                        done = 0,
                        serverCount = 0,
                        error = "서버에 올라간 사진이 0장입니다. 사진 접근 권한을 확인하고 '처음부터 다시 보내기'를 눌러 주세요.",
                        lastCheckAt = now,
                        updatedAt = now
                    )
                    msg = "서버에 사진이 0장입니다 — 다시 보내 주세요"
                } else if (info.planReady) {
                    val res = client.fetchPlan(sid)
                    if (res == null) {
                        updated = job.copy(
                            status = UploadStatus.WAITING_JIMI, lastCheckAt = now,
                            serverCount = count, updatedAt = now
                        )
                        msg = UploadProgress.waitingLabel(count, now)
                    } else {
                        prefs.lastPlanJson = res.second
                        val p = res.first
                        arrived = job.status != UploadStatus.READY
                        updated = job.copy(
                            status = UploadStatus.READY,
                            planTotal = p.items.size,
                            planFolders = p.countByFolder().size,
                            planSummary = p.summary,
                            serverCount = count,
                            lastCheckAt = now,
                            error = null,
                            updatedAt = now
                        )
                        msg = UploadProgress.readyLabel(p.items.size, p.countByFolder().size)
                    }
                } else {
                    updated = job.copy(
                        status = UploadStatus.WAITING_JIMI, lastCheckAt = now,
                        serverCount = count, updatedAt = now
                    )
                    msg = UploadProgress.waitingLabel(count, now)
                }
            } catch (e: Exception) {
                msg = "지미 정리안 확인 실패: ${e.message ?: e.javaClass.simpleName}"
            }
            runOnUiThread {
                checkingJimi = false
                progress.visibility = View.GONE
                jimiBar?.isIndeterminate = false
                updated?.let { jobStore.save(it) }
                status(msg)
                if (arrived) {
                    toast("정리안 도착! ${jobStore.load().planFolders}개 폴더로 분류했습니다")
                    showJimiScreen()
                } else {
                    updateJimiViews(jobStore.load())
                }
            }
        }.start()
    }

    private fun jimiPreviewPlan() {
        val plan = currentPlan()
        if (plan == null || plan.items.isEmpty()) {
            toast("먼저 정리안을 불러와 주세요")
            return
        }
        val folders = plan.countByFolder().entries.sortedByDescending { it.value }
        val sb = StringBuilder()
        sb.append("대상 ${plan.items.size}장 · 옮김 ${plan.countAction("move")} · 지움 ${plan.countAction("delete")}")
        sb.append(" · 드라이브 ${plan.driveTargets().size}\n\n")
        for ((folder, count) in folders) {
            sb.append("· $folder  ${count}장\n")
        }
        if (plan.summary.isNotBlank()) sb.append("\n").append(plan.summary)
        AlertDialog.Builder(this)
            .setTitle("정리안 미리보기")
            .setMessage(sb.toString().trim())
            .setPositiveButton("SD 카드에 적용") { _, _ -> jimiApplyPlan() }
            .setNegativeButton("닫기", null)
            .show()
    }

    /**
     * 'SD 카드에 적용'.
     * 정리를 실제로 하는 일은 [JimiApplyService](포그라운드 서비스)가 맡는다.
     * 앱을 나가거나 화면을 꺼도 끝까지 진행되고, 진행률은 상단 알림과 '지미' 탭 진행 카드에 보인다.
     * 같은 SD 카드 안에 있는 사진은 복사하지 않고 폴더만 옮긴다.
     */
    private fun jimiApplyPlan() {
        val raw = prefs.lastPlanJson
        val tree = prefs.treeUri
        if (raw.isNullOrBlank()) {
            toast("먼저 정리안을 불러와 주세요")
            return
        }
        if (tree == null) {
            toast("먼저 SD 카드 폴더를 골라 주세요")
            chooseSdFolder()
            return
        }
        if (!ensureWritable(tree)) return
        val plan = runCatching { PlanParser.parse(raw) }.getOrNull()
        if (plan == null || plan.items.isEmpty()) {
            toast("정리안이 비어 있습니다")
            return
        }
        if (JimiApplyService.running) {
            toast("이미 SD 카드로 정리하는 중입니다. 위 진행률을 봐 주세요.")
            return
        }
        if (JimiUploadService.running) {
            toast("지미에게 보내는 중입니다. 끝난 뒤 다시 눌러 주세요.")
            return
        }
        askNotificationPermissionIfNeeded()

        // 서비스를 띄우기 전에 상태를 적어 둔다 — 서비스가 뜨지 못해도 화면에 실패로 남는다.
        val prev = jobStore.load()
        jobStore.save(
            prev.copy(
                status = UploadStatus.APPLYING,
                op = JimiJob.OP_APPLY,
                sessionId = prefs.sessionId ?: prev.sessionId,
                total = plan.items.size,
                done = 0,
                failed = 0,
                error = null,
                currentFolder = "",
                planTotal = plan.items.size,
                planFolders = plan.countByFolder().size,
                updatedAt = System.currentTimeMillis()
            )
        )
        try {
            JimiApplyService.start(this)
        } catch (e: Exception) {
            jobStore.save(
                jobStore.load().copy(
                    status = UploadStatus.FAILED,
                    op = JimiJob.OP_APPLY,
                    error = "SD 카드 정리를 시작하지 못했습니다: ${e.message}",
                    updatedAt = System.currentTimeMillis()
                )
            )
            toast("정리를 시작하지 못했습니다: ${e.message}")
            showJimiScreen()
            return
        }
        status("SD 카드로 정리 시작… 화면을 나가도 계속됩니다.")
        if (currentTab != TAB_JIMI) {
            currentTab = TAB_JIMI
            rebuildScreen()
        } else {
            showJimiScreen()
        }
        startJimiPolling()
    }

    /** 복사·이동을 도중에 멈춘다. 다시 누르면 이미 된 사진은 건너뛰고 이어서 한다. */
    private fun cancelApply() {
        val job = jobStore.load()
        AlertDialog.Builder(this)
            .setTitle("정리를 멈출까요?")
            .setMessage(
                "지금까지 ${job.done} / ${job.total}장을 처리했습니다.\n" +
                    "다시 'SD 카드에 적용'을 누르면 이미 정리된 사진은 건너뛰고 나머지를 이어서 합니다."
            )
            .setPositiveButton("멈추기") { _, _ ->
                JimiApplyService.cancel(this)
                toast("정리를 멈춥니다")
            }
            .setNegativeButton("계속", null)
            .show()
    }

    private fun jimiQueueDrive(list: List<PhotoInfo>) {
        if (!ensureServerReady()) return
        if (list.isEmpty()) {
            toast("중요 ★ 표시한 사진이 없습니다. 사진 화면에서 ★를 눌러 주세요.")
            return
        }
        runTask("드라이브 백업 대기열에 올리는 중… (${list.size}장)", onDone = { showJimiScreen() }) {
            val client = JimiClient(prefs.serverUrl, prefs.apiToken)
            var ok = 0
            var fail = 0
            for ((i, p) in list.withIndex()) {
                try {
                    uploadOriginal(client, p)
                    ok++
                } catch (e: Exception) {
                    fail++
                }
                postStatus("드라이브 대기열 ${i + 1}/${list.size} — ${p.name}")
            }
            "드라이브 대기열에 ${ok}장 올렸습니다" + (if (fail > 0) " (${fail}장 실패)" else "") +
                "\n지미가 확인해 구글 드라이브로 옮겨 둡니다."
        }
    }

    private fun uploadOriginal(client: JimiClient, p: PhotoInfo) {
        val folderHint = CategoryClassifier.classify(p)
        val id = client.driveInit(p.name, folderHint, p.time, p.size)
        val input = contentResolver.openInputStream(Uri.parse(p.uriString))
            ?: throw IllegalStateException("사진을 열 수 없습니다: ${p.name}")
        input.use { ins ->
            val buf = ByteArray(4 * 1024 * 1024)
            var offset = 0L
            while (true) {
                var read = 0
                while (read < buf.size) {
                    val n = ins.read(buf, read, buf.size - read)
                    if (n <= 0) break
                    read += n
                }
                if (read <= 0) break
                client.driveChunk(id, offset, buf.copyOf(read))
                offset += read
            }
        }
        client.driveFinish(id)
    }

    private fun chooseDriveAction(list: List<PhotoInfo>) {
        if (list.isEmpty()) {
            toast("사진을 먼저 골라 주세요")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("드라이브로 (${list.size}장)")
            .setItems(arrayOf("드라이브 앱으로 바로 보내기", "지미에게 백업 맡기기 (서버 대기열)")) { _, which ->
                if (which == 0) sendToDriveApp(list) else jimiQueueDrive(list)
            }
            .show()
    }

    private fun sendToDriveApp(list: List<PhotoInfo>) {
        if (list.isEmpty()) {
            toast("보낼 사진이 없습니다")
            return
        }
        val uris = ArrayList<Uri>()
        for (p in list) uris.add(Uri.parse(p.uriString))
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, uris[0])
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = android.content.ClipData.newRawUri("사진", uris[0]).apply {
            for (i in 1 until uris.size) addItem(android.content.ClipData.Item(uris[i]))
        }
        try {
            startActivity(Intent.createChooser(intent, "드라이브로 보내기"))
        } catch (e: Exception) {
            toast("공유할 앱을 찾지 못했습니다")
        }
    }

    // ---------------------------------------------------------------- SD 카드
    private fun chooseSdFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        try {
            startActivityForResult(intent, REQ_TREE)
        } catch (e: Exception) {
            toast("폴더 선택 화면을 열 수 없습니다: ${e.message}")
        }
    }

    private fun moveToSd(list: List<PhotoInfo>, folderFor: (PhotoInfo) -> String) {
        if (list.isEmpty()) {
            toast("옮길 사진이 없습니다")
            return
        }
        val tree = prefs.treeUri
        if (tree == null) {
            toast("먼저 SD 카드 폴더를 골라 주세요")
            chooseSdFolder()
            return
        }
        if (!ensureWritable(tree)) return
        val treeUri = Uri.parse(tree)
        var toDelete = emptyList<PhotoInfo>()
        runTask("SD 카드로 정리하는 중… (${list.size}장)", onDone = { msg ->
            status(msg)
            if (toDelete.isNotEmpty()) {
                deleteWithSystem(toDelete, msg)
            } else {
                showPhotosScreen()
            }
        }) {
            val store = SdCardStore(applicationContext, treeUri)
            val deletable = ArrayList<PhotoInfo>()
            var doneCount = 0
            var movedInSd = 0
            var copiedCount = 0
            var already = 0
            var fail = 0
            for ((i, p) in list.withIndex()) {
                val folder = folderFor(p)
                val res = store.applyPhoto(p, folder)
                when (res.outcome) {
                    SdCardStore.Outcome.MOVED_IN_SD -> movedInSd++
                    SdCardStore.Outcome.COPIED -> copiedCount++
                    SdCardStore.Outcome.ALREADY_THERE -> already++
                    SdCardStore.Outcome.FAILED -> fail++
                }
                if (res.outcome != SdCardStore.Outcome.FAILED) doneCount++
                // 같은 SD 카드 안에서 옮긴 사진은 원본이 곧 그 파일이라 지우면 안 된다.
                if (res.deleteOriginal) deletable.add(p)
                postStatus("SD 카드로 정리하는 중… ${i + 1}/${list.size} — $folder")
            }
            toDelete = deletable
            "SD 카드로 ${doneCount}장 정리 완료 (바로 옮김 ${movedInSd} · 복사 ${copiedCount} · 이미 있음 ${already})" +
                (if (fail > 0) " · ${fail}장 실패" else "")
        }
    }

    private fun ensureWritable(tree: String): Boolean {
        return try {
            val uri = Uri.parse(tree)
            val perm = contentResolver.persistedUriPermissions.find { it.uri == uri }
            if (perm != null && perm.isWritePermission) true else {
                toast("SD 카드 폴더 쓰기 권한이 없습니다. 다시 골라 주세요")
                chooseSdFolder()
                false
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun prettyTree(tree: String): String {
        val u = Uri.parse(tree)
        val last = u.lastPathSegment ?: return tree
        return Uri.decode(last).replace("primary:", "내장 저장소/").replace(":", "/")
    }

    // ---------------------------------------------------------------- 삭제
    private fun confirmDelete(list: List<PhotoInfo>) {
        if (list.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle("${list.size}장을 지울까요?")
            .setMessage("폰에서 완전히 지웁니다. 되돌릴 수 없습니다.\nSD 카드로 먼저 옮겨 두는 것이 안전합니다.")
            .setPositiveButton("지우기") { _, _ -> deleteWithSystem(list, "${list.size}장 삭제") }
            .setNegativeButton("취소", null)
            .show()
    }

    /**
     * SD 카드 복사가 확인된 원본을 지운다.
     * 목록은 복사가 끝난 서비스가 남겨 둔 것이라, 앱을 다시 열었을 때도 이 버튼으로 이어서 정리할 수 있다.
     * 이미 지워진 사진은 빼고 진행한다.
     */
    private fun startPendingDelete() {
        val ids = jobStore.pendingDeleteIds()
        if (ids.isEmpty()) {
            toast("정리할 원본이 없습니다")
            return
        }
        if (busy) {
            toast("지금 다른 작업 중입니다. 잠시만 기다려 주세요.")
            return
        }
        status("지울 원본을 확인하는 중…")
        Thread {
            val alive = repo.loadByIds(ids)
            runOnUiThread {
                if (alive.isEmpty()) {
                    jobStore.clearPendingDelete()
                    status("이미 정리되어 지울 원본이 없습니다")
                    rebuildScreen()
                    return@runOnUiThread
                }
                deleteQueue = alive
                deleteQueueDeleted = 0
                deleteQueueFromPending = true
                pendingDeleteMsg = "원본 정리"
                status("${alive.size}장을 지웁니다. 확인창에서 '허용'을 눌러 주세요.")
                nextDeleteBatch()
            }
        }.start()
    }

    /**
     * 시스템 삭제 확인창을 띄운다.
     * 한 번에 [MAX_DELETE_BATCH]장까지만 받는 API 라 그보다 많으면 나눠 차례로 띄운다(4,683장 대응).
     */
    private fun deleteWithSystem(list: List<PhotoInfo>, message: String) {
        if (list.isEmpty()) return
        deleteQueue = list
        deleteQueueDeleted = 0
        deleteQueueFromPending = false
        pendingDeleteMsg = message
        nextDeleteBatch()
    }

    private fun nextDeleteBatch() {
        val batch = deleteQueue.take(MAX_DELETE_BATCH)
        if (batch.isEmpty()) {
            finishDeleteFlow()
            return
        }
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val uris = ArrayList<Uri>()
                for (p in batch) uris.add(Uri.parse(p.uriString))
                val pi = MediaStore.createDeleteRequest(contentResolver, uris)
                startIntentSenderForResult(pi.intentSender, REQ_DELETE, null, 0, 0, 0)
                return
            } catch (e: Exception) {
                status("삭제 확인 창을 열지 못했습니다: ${e.message}")
            }
        }
        // Android 10 이하: 확인창 없이 바로 지운다.
        val all = deleteQueue
        runTask("지우는 중…", onDone = { finishDeleteFlow() }) {
            var n = 0
            for (p in all) {
                val ok = runCatching { contentResolver.delete(Uri.parse(p.uriString), null, null) }.getOrDefault(0)
                if (ok > 0) n++
            }
            deleteQueueDeleted = n
            deleteQueue = emptyList()
            if (deleteQueueFromPending) jobStore.removePendingDeleteIds(all.map { it.id })
            "$pendingDeleteMsg — ${n}장 완료"
        }
    }

    /** 확인창 한 묶음을 마쳤을 때. 남은 묶음이 있으면 이어서 띄운다. */
    private fun onDeleteBatchApproved() {
        val batch = deleteQueue.take(MAX_DELETE_BATCH)
        deleteQueue = deleteQueue.drop(batch.size)
        deleteQueueDeleted += batch.size
        if (deleteQueueFromPending) jobStore.removePendingDeleteIds(batch.map { it.id })
        if (deleteQueue.isNotEmpty()) {
            status("${deleteQueueDeleted}장 지움 · 남은 ${deleteQueue.size}장 확인 중…")
            nextDeleteBatch()
            return
        }
        finishDeleteFlow()
    }

    private fun finishDeleteFlow() {
        val fromPending = deleteQueueFromPending
        if (fromPending) jobStore.clearPendingDelete()
        val msg = if (deleteQueueDeleted > 0) "$pendingDeleteMsg — ${deleteQueueDeleted}장 완료"
        else pendingDeleteMsg
        deleteQueue = emptyList()
        deleteQueueFromPending = false
        status(msg)
        refreshPhotos(extra = msg)
        if (fromPending) showJimiScreen()
    }

    // ---------------------------------------------------------------- 공통
    private fun ensureServerReady(): Boolean {
        if (prefs.apiToken.isBlank()) {
            toast("설정에서 API 토큰을 먼저 넣어 주세요")
            startActivity(Intent(this, SettingsActivity::class.java))
            return false
        }
        return true
    }

    private fun runTask(label: String, onDone: ((String) -> Unit)? = null, work: () -> String) {
        if (busy) {
            toast("지금 작업 중입니다. 잠시만 기다려 주세요.")
            return
        }
        busy = true
        progress.visibility = View.VISIBLE
        status(label)
        Thread {
            val msg = try {
                work()
            } catch (e: Exception) {
                "오류: ${e.message ?: e.javaClass.simpleName}"
            }
            runOnUiThread {
                busy = false
                progress.visibility = View.GONE
                status(msg)
                onDone?.invoke(msg)
            }
        }.start()
    }

    private fun postStatus(msg: String) {
        runOnUiThread { statusText.text = msg }
    }

    private fun status(msg: String) {
        statusText.text = msg
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun selectedPhotos(): List<PhotoInfo> {
        val ids = adapter?.selected ?: return emptyList()
        if (ids.isEmpty()) return emptyList()
        return screenPhotos.filter { ids.contains(it.id) }
    }

    /**
     * 사진 그리드를 화면에 붙이고 v1.0.6 드래그 다중 선택을 연결한다.
     * 사진 탭·앨범 상세·정리 결과가 모두 같은 방식으로 동작한다.
     */
    private fun attachGrid(listView: ListView, ad: GalleryListAdapter) {
        gridDrag?.cancel()
        adapter = ad
        listView.adapter = ad
        gridDrag = GridDragSelector(
            listView = listView,
            adapter = { adapter },
            density = resources.displayMetrics.density,
            onSelectionChanged = { showSelectionBar() }
        )
    }

    /** 선택 메뉴 바 — 지금 화면(screenPhotos) 기준으로 장수와 전체 선택 상태를 갱신한다. */
    private fun showSelectionBar() {
        val sel = adapter?.selected
        if (sel.isNullOrEmpty()) {
            selectionBar.visibility = View.GONE
            return
        }
        selectionBar.visibility = View.VISIBLE
        selCountText.text = "선택 ${sel.size}장"
        val all = screenPhotos.isNotEmpty() && screenPhotos.all { sel.contains(it.id) }
        selAllButton.text = if (all) "전체 해제" else "전체 선택"
        status("선택 ${sel.size}장 — 아래 버튼을 눌러 주세요")
    }

    /** 전체 선택 ↔ 전체 해제. 이미 다 골랐으면 바로 풀린다. */
    private fun toggleSelectAll() {
        val ad = adapter ?: return
        if (screenPhotos.isEmpty()) return
        val ids = screenPhotos.map { it.id }
        if (ids.all { ad.selected.contains(it) }) {
            ad.clearSelection()
            hideSelectionBar()
            status("선택을 모두 해제했습니다")
        } else {
            ad.setSelection(ids)
            showSelectionBar()
            toast("${ids.size}장을 모두 선택했습니다")
        }
    }

    private fun hideSelectionBar() {
        adapter?.clearSelection()
        gridDrag?.let { if (it.dragging) it.cancel() }
        selectionBar.visibility = View.GONE
    }

    /** 선택 중이면 선택만 해제한다(뒤로가기 1단계). */
    private fun clearSelectionIfAny(): Boolean {
        val ad = adapter ?: return false
        if (ad.selected.isEmpty()) return false
        ad.clearSelection()
        selectionBar.visibility = View.GONE
        status("선택을 해제했습니다")
        return true
    }

    // ---------------------------------------------------------------- 뒤로가기
    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() = handleBack()
    }

    /**
     * 안드로이드 표준 뒤로가기(OnBackPressedDispatcher).
     * 선택 해제 → 정리 결과 닫기 → 앨범 상세에서 앨범 목록 → 검색 해제 → 필터 해제
     * → 다른 탭에서 사진 탭 → (사진 탭 맨 위에서) 두 번 눌러 종료 순서로 되돌린다.
     * 사진 전체화면(PhotoActivity)·확인창(AlertDialog)은 안드로이드 기본대로 먼저 닫힌다.
     */
    private fun handleBack() {
        if (clearSelectionIfAny()) return
        if (cleanScreen != null) {
            closeCleanScreen()
            return
        }
        if (albumDetail != null) {
            albumDetail = null
            rebuildScreen()
            return
        }
        if (searchRow.visibility == View.VISIBLE || searchQuery.isNotBlank()) {
            closeSearch()
            return
        }
        if (filterIndex != 0) {
            filterIndex = 0
            rebuildScreen()
            status("필터를 해제했습니다")
            return
        }
        if (currentTab != TAB_PHOTOS) {
            selectTab(TAB_PHOTOS)
            return
        }
        val now = backClock()
        if (lastBackAt > 0 && now - lastBackAt in 0..DOUBLE_BACK_MS) {
            lastBackAt = 0
            finish()
        } else {
            lastBackAt = now
            toast("한 번 더 누르면 앱이 종료됩니다")
        }
    }

    /** 상단 검색 아이콘 — 검색 줄을 연다. */
    private fun openSearch() {
        if (currentTab != TAB_PHOTOS) selectTab(TAB_PHOTOS)
        searchRow.visibility = View.VISIBLE
        searchInput.requestFocus()
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
        status("사진 이름이나 폴더 이름으로 찾아보세요")
    }

    /** 검색어와 검색 줄을 닫는다(뒤로가기·취소). */
    private fun closeSearch(rebuild: Boolean = true) {
        searchQuery = ""
        if (searchInput.text.isNotEmpty()) searchInput.setText("")
        searchRow.visibility = View.GONE
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)
        if (rebuild) refreshPhotoList()
        status("검색을 닫았습니다")
    }

    private fun cellPx(): Int {
        val w = resources.displayMetrics.widthPixels
        return (w - dp(12)) / 3
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun matchParent() = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
    )

    private fun weight() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    /** 어두운 바탕의 기본 버튼(파란 글씨 + 얇은 테두리). */
    private fun button(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 16f
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(48)
        setTextColor(Palette.ACCENT)
        background = roundedBackground(Palette.CARD_2, dp(12), Palette.DIVIDER, dp(1))
        setPadding(dp(8), 0, dp(8), 0)
        setOnClickListener { onClick() }
    }

    private fun smallButton(text: String, onClick: () -> Unit): Button = button(text, onClick)

    /** 둥근 칩(날짜별·필터). */
    private fun chip(text: String, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = "$text ▾"
        textSize = 14f
        setTextColor(Palette.TEXT)
        gravity = Gravity.CENTER
        setPadding(dp(13), dp(8), dp(13), dp(8))
        background = getDrawable(R.drawable.bg_chip)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { rightMargin = dp(8) }
        setOnClickListener { onClick() }
    }

    private fun titleBar(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 21f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Palette.TEXT)
        setBackgroundColor(Palette.BG)
        setPadding(dp(18), dp(10), dp(18), dp(8))
    }

    private fun emptyView(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 17f
        gravity = Gravity.CENTER
        setTextColor(Palette.SUB)
        setPadding(dp(20), dp(40), dp(20), dp(40))
    }

    private fun divider(): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        setBackgroundColor(Palette.DIVIDER)
    }

    private fun card(title: String, body: String, buttons: List<Pair<String, () -> Unit>>): LinearLayout {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundedBackground(Palette.CARD, dp(18), Palette.DIVIDER, dp(1))
        }
        box.addView(TextView(this).apply {
            text = title
            textSize = 19f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Palette.TEXT)
        })
        box.addView(TextView(this).apply {
            text = body
            textSize = 15f
            setTextColor(Palette.SUB)
            setPadding(0, dp(6), 0, dp(4))
        })
        for ((label, action) in buttons) {
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(6)
            box.addView(button(label, action), lp)
        }
        val wrapLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        wrapLp.setMargins(0, dp(6), 0, dp(6))
        wrap.addView(box, wrapLp)
        return wrap
    }

    private fun showPermissionCard() {
        content.removeAllViews()
        val partial = repo.accessState() == PhotoAccess.PARTIAL_SELECTED
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        box.addView(TextView(this).apply {
            text = if (partial) {
                "지금은 고른 사진만 볼 수 있습니다.\n'모든 사진 허용'을 선택하면 전체 사진을 보고 지미에게 보낼 수 있습니다."
            } else {
                "사진을 보려면 권한이 필요합니다.\n'사진 및 동영상' 접근을 허용해 주세요."
            }
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Palette.TEXT)
        })
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = dp(16)
        box.addView(button(if (partial) "모든 사진 허용하기" else "권한 허용하기") {
            requestPermissions(requiredPermissions(), REQ_PERM)
        }, lp)
        content.addView(box, matchParent())
    }

    // ---------------------------------------------------------------- 결과 처리
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_TREE -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) {
                    try {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                        prefs.treeUri = uri.toString()
                        status("SD 카드 폴더를 지정했습니다: ${prettyTree(uri.toString())}\n이제 '지미 정리안 → SD 카드에 적용'을 쓸 수 있습니다.")
                        rebuildScreen()
                    } catch (e: Exception) {
                        status("폴더 권한을 저장하지 못했습니다: ${e.message}")
                    }
                }
            }
            REQ_DELETE -> {
                if (resultCode == RESULT_OK) {
                    onDeleteBatchApproved()
                } else {
                    status("삭제를 취소했습니다. (SD 카드로 정리한 사진은 그대로 있고, 남은 원본은 나중에 '원본 정리'로 정리할 수 있습니다)")
                    deleteQueue = emptyList()
                    refreshPhotos()
                }
            }
            REQ_PHOTO -> refreshPhotos()
        }
    }
}
