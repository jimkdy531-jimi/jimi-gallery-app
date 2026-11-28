package com.kimdongyun.jimigallery

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.kimdongyun.jimigallery.core.CategoryClassifier
import com.kimdongyun.jimigallery.core.DupFinder
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.PlanParser
import com.kimdongyun.jimigallery.core.TextUtil

class MainActivity : Activity() {

    companion object {
        private const val REQ_PERM = 101
        private const val REQ_TREE = 102
        private const val REQ_DELETE = 103
        private const val REQ_PHOTO = 104
        private const val TAB_PHOTOS = 0
        private const val TAB_FOLDERS = 1
        private const val TAB_CLEAN = 2
        private const val TAB_JIMI = 3
        private const val MAX_DELETE_BATCH = 800
        private val FILTERS = listOf("전체", "중요 ★", "스크린샷", "큰 사진(10MB↑)")
    }

    private lateinit var prefs: AppPrefs
    private lateinit var repo: PhotoRepository
    private lateinit var thumbs: ThumbCache

    private lateinit var content: FrameLayout
    private lateinit var progress: ProgressBar
    private lateinit var statusText: TextView
    private lateinit var selectionBar: HorizontalScrollView
    private lateinit var tabViews: List<TextView>

    private var photos: List<PhotoInfo> = emptyList()
    private var filtered: List<PhotoInfo> = emptyList()
    private var currentTab = TAB_PHOTOS
    private var groupByDate = true
    private var bucketFilter: String? = null
    private var filterIndex = 0
    private var adapter: GalleryListAdapter? = null
    private var busy = false

    private var pendingDelete: List<PhotoInfo> = emptyList()
    private var pendingDeleteMsg = ""
    private var pendingPost: (() -> Unit)? = null
    private var resultPhotos: List<PhotoInfo> = emptyList()

    // ---------------------------------------------------------------- lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = AppPrefs(this)
        repo = PhotoRepository(this)
        thumbs = ThumbCache(this)

        content = findViewById(R.id.content)
        progress = findViewById(R.id.progress)
        statusText = findViewById(R.id.statusText)
        selectionBar = findViewById(R.id.selectionBar)
        tabViews = listOf(
            findViewById<TextView>(R.id.tab0),
            findViewById<TextView>(R.id.tab1),
            findViewById<TextView>(R.id.tab2),
            findViewById<TextView>(R.id.tab3)
        )
        tabViews.forEachIndexed { i, v -> v.setOnClickListener { selectTab(i) } }

        findViewById<Button>(R.id.btnSettings).setOnClickListener {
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
        findViewById<Button>(R.id.selClear).setOnClickListener { hideSelectionBar() }

        selectTab(TAB_PHOTOS)
        if (hasPhotoPermission()) {
            refreshPhotos()
        } else {
            requestPermissions(requiredPermissions(), REQ_PERM)
        }
    }

    override fun onResume() {
        super.onResume()
        if (hasPhotoPermission() && photos.isEmpty()) refreshPhotos()
    }

    override fun onDestroy() {
        super.onDestroy()
        thumbs.clear()
    }

    private fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    private fun hasPhotoPermission(): Boolean =
        checkSelfPermission(requiredPermissions()[0]) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERM) {
            if (hasPhotoPermission()) refreshPhotos() else showPermissionCard()
        }
    }

    // ---------------------------------------------------------------- data
    private fun refreshPhotos() {
        status("사진 목록을 읽는 중…")
        Thread {
            val list = repo.loadAll()
            runOnUiThread {
                photos = list
                applyFilter()
                rebuildScreen()
                status(
                    if (list.isEmpty()) "사진이 없습니다. 사진 권한을 확인해 주세요."
                    else "사진 ${list.size}장 · ${TextUtil.formatBytes(list.sumOf { it.size })}"
                )
            }
        }.start()
    }

    private fun applyFilter() {
        var list = photos
        bucketFilter?.let { b -> list = list.filter { it.bucket == b } }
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
            TAB_FOLDERS -> showFoldersScreen()
            TAB_CLEAN -> showCleanupScreen()
            TAB_JIMI -> showJimiScreen()
        }
        updateTabColors()
    }

    private fun selectTab(index: Int) {
        currentTab = index
        hideSelectionBar()
        rebuildScreen()
    }

    private fun updateTabColors() {
        tabViews.forEachIndexed { i, v ->
            v.setTextColor(if (i == currentTab) Color.parseColor("#93C5FD") else Color.parseColor("#E2E8F0"))
            v.setBackgroundColor(if (i == currentTab) Color.parseColor("#1E3A8A") else Color.parseColor("#1E293B"))
        }
    }

    // ---------------------------------------------------------------- tab 1: 사진
    private fun showPhotosScreen() {
        content.removeAllViews()
        adapter = null
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(root, matchParent())

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setBackgroundColor(Color.WHITE)
        }
        header.addView(smallButton(if (groupByDate) "날짜별 ▾" else "폴더별 ▾") {
            groupByDate = !groupByDate
            rebuildScreen()
        })
        header.addView(smallButton(FILTERS[filterIndex] + " ▾") { showFilterDialog() })
        header.addView(TextView(this).apply {
            text = "${filtered.size}장"
            textSize = 17f
            setTextColor(Color.parseColor("#334155"))
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setPadding(dp(6), 0, dp(4), 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(header)

        if (bucketFilter != null) {
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(Color.parseColor("#DBEAFE"))
                setPadding(dp(10), dp(4), dp(6), dp(4))
            }
            chip.addView(TextView(this).apply {
                text = "폴더: $bucketFilter"
                textSize = 16f
                setTextColor(Color.parseColor("#1E3A8A"))
                setPadding(0, 0, dp(10), 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            chip.addView(smallButton("전체 보기") { bucketFilter = null; rebuildScreen() })
            root.addView(chip)
        }

        if (filtered.isEmpty()) {
            root.addView(emptyView(if (photos.isEmpty()) "사진이 없습니다" else "조건에 맞는 사진이 없습니다"))
            return
        }

        val listView = ListView(this).apply {
            divider = null
            dividerHeight = 0
            setBackgroundColor(Color.parseColor("#F1F5F9"))
        }
        val ad = GalleryListAdapter(
            this, thumbs, prefs, cellPx(),
            { p -> onPhotoClick(p) },
            { p -> selectPhoto(p) }
        )
        ad.rows = buildRows(filtered)
        adapter = ad
        listView.adapter = ad
        root.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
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
        PhotoActivity.start(this, p.id, filtered.map { it.id }, REQ_PHOTO)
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

    // ---------------------------------------------------------------- tab 2: 폴더
    private fun showFoldersScreen() {
        content.removeAllViews()
        adapter = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        content.addView(root, matchParent())
        root.addView(titleBar("폴더별 사진"))

        val folders = repo.folders(photos)
        if (folders.isEmpty()) {
            root.addView(emptyView("폴더가 없습니다"))
            return
        }
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(box)
        for ((name, count, bytes) in folders) {
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(14), dp(14), dp(14))
            }
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(this).apply {
                text = name
                textSize = 19f
                setTextColor(Color.parseColor("#0B1220"))
                setTypeface(typeface, Typeface.BOLD)
            })
            texts.addView(TextView(this).apply {
                text = "${count}장 · ${TextUtil.formatBytes(bytes)}"
                textSize = 15f
                setTextColor(Color.parseColor("#475569"))
            })
            rowView.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            rowView.addView(TextView(this).apply {
                text = "›"
                textSize = 26f
                setTextColor(Color.parseColor("#64748B"))
            })
            rowView.setOnClickListener {
                bucketFilter = name
                currentTab = TAB_PHOTOS
                rebuildScreen()
            }
            box.addView(rowView)
            box.addView(divider())
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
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
            listOf("중복 찾아 정리" to { showDupResult(dups) })
        ))

        val shots = DupFinder.findScreenshots(photos)
        box.addView(card(
            "스크린샷",
            if (shots.isEmpty()) "스크린샷이 없습니다."
            else "스크린샷 ${shots.size}장 (${TextUtil.formatBytes(shots.sumOf { it.size })})",
            listOf("스크린샷 보기" to { showPhotoResult("스크린샷", "지우거나 SD 카드로 옮길 수 있습니다", shots) })
        ))

        val big = DupFinder.findLarge(photos)
        box.addView(card(
            "큰 사진 (10MB 이상)",
            if (big.isEmpty()) "10MB가 넘는 사진이 없습니다."
            else "${big.size}장 · ${TextUtil.formatBytes(big.sumOf { it.size })}",
            listOf("큰 사진 보기" to { showPhotoResult("큰 사진", "폰 용량을 많이 차지합니다", big) })
        ))

        val tree = prefs.treeUri
        box.addView(card(
            "SD 카드 폴더",
            if (tree == null) "아직 폴더를 고르지 않았습니다. 'SD 카드 고르기'를 눌러 한 번만 지정하면 됩니다."
            else "지정된 폴더: ${prettyTree(tree)}",
            listOf("SD 카드 고르기" to { chooseSdFolder() })
        ))
    }

    private fun showDupResult(dups: List<DupFinder.DupGroup>) {
        if (dups.isEmpty()) {
            toast("중복 사진이 없습니다")
            return
        }
        val removable = dups.flatMap { it.removable }
        resultPhotos = removable
        var adRef: GalleryListAdapter? = null
        content.removeAllViews()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F1F5F9"))
        }
        content.addView(root, matchParent())
        root.addView(titleBar("중복 ${dups.size}묶음"))
        root.addView(TextView(this).apply {
            text = "묶음마다 큰 사진(★ 없는 쪽)을 남기고 나머지를 지웁니다.\n" +
                "지우기 전에 SD 카드로 옮길 수 있습니다.\n대상 ${removable.size}장 · 약 ${TextUtil.formatBytes(dups.sumOf { it.wastedBytes })}"
            textSize = 16f
            setTextColor(Color.parseColor("#334155"))
            setBackgroundColor(Color.WHITE)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        })
        val listView = ListView(this)
        val ad = GalleryListAdapter(this, thumbs, prefs, cellPx(), { p -> PhotoActivity.start(this, p.id, dups.flatMap { it.photos }.map { it.id }, REQ_PHOTO) }, { p -> adRef?.toggleSelection(p) })
        adRef = ad
        val rows = ArrayList<GalleryListAdapter.Row>()
        for ((i, g) in dups.withIndex()) {
            rows.add(GalleryListAdapter.Row.Header("묶음 ${i + 1}", "${g.photos.size}장 중 ${g.removable.size}장 삭제 추천 · ${g.reason}"))
            rows.add(GalleryListAdapter.Row.PhotoRow(g.photos))
        }
        ad.rows = rows
        listView.adapter = ad
        root.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#1E293B"))
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        bar.addView(button("SD 카드로 옮기기") { moveToSd(resultPhotos) { CategoryClassifier.classify(it) } }, weight())
        bar.addView(button("지우기") { confirmDelete(resultPhotos) }, weight())
        bar.addView(button("닫기") { selectTab(TAB_CLEAN) }, weight())
        root.addView(bar)
    }

    private fun showPhotoResult(title: String, subtitle: String, list: List<PhotoInfo>) {
        content.removeAllViews()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F1F5F9"))
        }
        content.addView(root, matchParent())
        root.addView(titleBar("$title · ${list.size}장"))
        root.addView(TextView(this).apply {
            text = subtitle
            textSize = 16f
            setTextColor(Color.parseColor("#334155"))
            setBackgroundColor(Color.WHITE)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        })
        if (list.isEmpty()) {
            root.addView(emptyView("해당 사진이 없습니다"))
            return
        }
        val listView = ListView(this)
        var adRef: GalleryListAdapter? = null
        val ad = GalleryListAdapter(this, thumbs, prefs, cellPx(), { p -> adRef?.toggleSelection(p) }, { p -> adRef?.toggleSelection(p) })
        adRef = ad
        ad.rows = list.chunked(3).map { GalleryListAdapter.Row.PhotoRow(it) }
        listView.adapter = ad
        root.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun chosen(): List<PhotoInfo> {
            val sel = list.filter { ad.selected.contains(it.id) }
            return if (sel.isEmpty()) list else sel
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#1E293B"))
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        bar.addView(button("전체 선택") {
            list.forEach { ad.selected.add(it.id) }
            ad.notifyDataSetChanged()
            toast("${list.size}장 선택")
        }, weight())
        bar.addView(button("SD로") { moveToSd(chosen()) { CategoryClassifier.classify(it) } }, weight())
        bar.addView(button("지우기") { confirmDelete(chosen()) }, weight())
        bar.addView(button("닫기") { selectTab(TAB_CLEAN) }, weight())
        root.addView(bar)
    }

    // ---------------------------------------------------------------- tab 4: 지미
    private fun showJimiScreen() {
        content.removeAllViews()
        adapter = null
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(20))
        }
        scroll.addView(box)
        content.addView(scroll, matchParent())

        val tokenSet = prefs.apiToken.isNotBlank()
        box.addView(card(
            "서버 연결",
            "주소: ${prefs.serverUrl}\n토큰: " + if (tokenSet) "설정됨 ✓" else "없음 — 설정에서 넣어 주세요",
            listOf(
                "연결 확인" to { checkServer() },
                "설정 열기" to { startActivity(Intent(this, SettingsActivity::class.java)) }
            )
        ))

        val sid = prefs.sessionId
        val important = photos.filter { prefs.isImportant(it.id) }
        val target = if (bucketFilter != null || filterIndex != 0) filtered else photos
        box.addView(card(
            "지미에게 정리 맡기기",
            "썸네일(긴 변 640px, 30~60KB)과 사진 정보만 서울 서버로 보냅니다. 원본은 보내지 않습니다.\n" +
                "지미가 썸네일을 보고 '어느 폴더로 옮길지·지울지·드라이브에 백업할지' 정리안을 만들어 줍니다.\n" +
                "보낼 사진: ${target.size}장",
            listOf(
                "지미에게 정리 맡기기" to { jimiUpload(target) },
                "중요 ★ 사진만" to { jimiUpload(important) }
            )
        ))

        val plan = prefs.lastPlanJson?.let { runCatching { PlanParser.parse(it) }.getOrNull() }
        box.addView(card(
            "지미 정리안",
            if (plan == null || plan.items.isEmpty()) {
                if (sid == null) "아직 보낸 세션이 없습니다. 먼저 '지미에게 정리 맡기기'를 눌러 주세요."
                else "정리안을 아직 받지 못했습니다. 조금 뒤 '정리안 불러오기'를 눌러 주세요.\n세션: $sid"
            } else {
                plan.summary.ifBlank { "지미가 정리안을 만들었습니다." } +
                    "\n\n대상 ${plan.items.size}장 · 옮김 ${plan.countAction("move")} · 지움 ${plan.countAction("delete")} · 드라이브 ${plan.driveTargets().size}" +
                    "\n폴더: " + plan.countByFolder().entries.joinToString(", ") { "${it.key} ${it.value}" }
            },
            listOf(
                "정리안 불러오기" to { jimiFetchPlan() },
                "SD 카드에 적용" to { jimiApplyPlan() }
            )
        ))

        box.addView(card(
            "중요 사진 드라이브 백업",
            "중요 ★ 표시한 사진: ${important.size}장\n" +
                "① 지미에게 맡기기: 고화질 원본을 서울 서버 대기열에 올리면 지미가 구글 드라이브 폴더로 옮겨 둡니다.\n" +
                "② 드라이브 앱으로 보내기: 폰의 드라이브 앱으로 바로 공유합니다.",
            listOf(
                "지미에게 드라이브 백업" to { jimiQueueDrive(important) },
                "드라이브 앱으로 보내기" to { sendToDriveApp(important) }
            )
        ))

        if (sid != null) {
            box.addView(card(
                "세션 정리",
                "세션: $sid\n정리가 끝났으면 서버의 썸네일을 지워 개인정보를 남기지 않습니다.",
                listOf("서버 썸네일 지우기" to { jimiDeleteSession() })
            ))
        }

        box.addView(card(
            "이렇게 쓰면 됩니다",
            "1) 사진 탭에서 사진을 봅니다.\n" +
                "2) '지미' 탭 → 지미에게 정리 맡기기\n" +
                "3) 잠시 뒤 '정리안 불러오기'\n" +
                "4) 'SD 카드에 적용' → 폴더별로 옮기고, 지울 사진은 확인 후 삭제\n" +
                "5) '서버 썸네일 지우기'로 마무리",
            emptyList()
        ))
    }

    // ---------------------------------------------------------------- 지미 작업
    private fun jimiUpload(list: List<PhotoInfo>) {
        if (!ensureServerReady()) return
        if (list.isEmpty()) {
            toast("보낼 사진이 없습니다")
            return
        }
        runTask("썸네일 준비 중… (${list.size}장)", onDone = { showJimiScreen() }) {
            val client = JimiClient(prefs.serverUrl, prefs.apiToken)
            val sid = client.createSession("${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE}")
            var sent = 0
            var done = 0
            for (batch in list.chunked(8)) {
                val items = batch.mapNotNull { ThumbnailBuilder.build(applicationContext, it) }
                sent += client.uploadPhotos(sid, items)
                done += batch.size
                postStatus("지미에게 보내는 중… $done/${list.size}")
            }
            prefs.sessionId = sid
            "지미에게 ${sent}장 보냈습니다.\n잠시 뒤 '정리안 불러오기'를 눌러 주세요.\n세션: $sid"
        }
    }

    private fun jimiFetchPlan() {
        if (!ensureServerReady()) return
        val sid = prefs.sessionId
        if (sid.isNullOrBlank()) {
            toast("먼저 '지미에게 정리 맡기기'를 눌러 주세요")
            return
        }
        runTask("지미 정리안을 확인하는 중…", onDone = { showJimiScreen() }) {
            val client = JimiClient(prefs.serverUrl, prefs.apiToken)
            val res = client.fetchPlan(sid)
            if (res == null) {
                "아직 지미 정리안이 없습니다. 지미가 확인하는 데 시간이 걸릴 수 있습니다.\n조금 뒤 다시 '정리안 불러오기'를 눌러 주세요."
            } else {
                prefs.lastPlanJson = res.second
                val p = res.first
                "정리안 도착: ${p.items.size}장\n옮김 ${p.countAction("move")} · 지움 ${p.countAction("delete")} · 드라이브 ${p.driveTargets().size}\n" +
                    p.countByFolder().entries.joinToString(", ") { "${it.key} ${it.value}" } +
                    "\n\n${p.summary}"
            }
        }
    }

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
        val plan = runCatching { PlanParser.parse(raw) }.getOrNull()
        if (plan == null || plan.items.isEmpty()) {
            toast("정리안이 비어 있습니다")
            return
        }
        val byId = photos.associateBy { it.id.toString() }
        val treeUri = Uri.parse(tree)
        val sid = prefs.sessionId

        runTask("정리안을 적용하는 중…", onDone = { msg ->
            status(msg)
            if (pendingDelete.isNotEmpty()) {
                deleteWithSystem(pendingDelete, pendingDeleteMsg)
            } else {
                val post = pendingPost
                pendingPost = null
                post?.invoke()
                showJimiScreen()
            }
        }) {
            val store = SdCardStore(applicationContext, treeUri)
            val toDelete = ArrayList<PhotoInfo>()
            var moved = 0
            var failed = 0
            for ((i, item) in plan.items.withIndex()) {
                val p = byId[item.photoId]
                if (p == null) {
                    failed++
                    continue
                }
                when (item.action) {
                    "move", "drive" -> {
                        val folder = item.folder.ifBlank { "일상" }
                        if (store.copyPhoto(p, folder) != null) {
                            moved++
                            toDelete.add(p)
                        } else {
                            failed++
                        }
                    }
                    "delete" -> toDelete.add(p)
                    else -> { /* keep */ }
                }
                postStatus("적용 중… ${i + 1}/${plan.items.size} — ${item.folder.ifBlank { item.action }}")
            }
            pendingDelete = toDelete
            pendingDeleteMsg = "SD 카드로 ${moved}장 옮김 · 원본 ${toDelete.size}장 정리" +
                if (failed > 0) " · ${failed}장 건너뜀" else ""
            pendingPost = {
                if (sid != null) {
                    runTask("지미에게 결과 알리는 중…", onDone = { showJimiScreen() }) {
                        JimiClient(prefs.serverUrl, prefs.apiToken).complete(sid, moved)
                        "정리를 마쳤습니다. 지미에게 결과를 알렸습니다."
                    }
                }
            }
            pendingDeleteMsg
        }
    }

    private fun jimiDeleteSession() {
        if (!ensureServerReady()) return
        val sid = prefs.sessionId ?: return
        AlertDialog.Builder(this)
            .setTitle("서버 썸네일 지우기")
            .setMessage("서울 서버에 올린 썸네일과 사진 정보를 지웁니다. 폰 사진은 그대로입니다.")
            .setPositiveButton("지우기") { _, _ ->
                runTask("서버 썸네일을 지우는 중…", onDone = { showJimiScreen() }) {
                    JimiClient(prefs.serverUrl, prefs.apiToken).deleteSession(sid)
                    prefs.sessionId = null
                    prefs.lastPlanJson = null
                    "서버에서 세션을 지웠습니다"
                }
            }
            .setNegativeButton("취소", null)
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
        runTask("SD 카드로 복사하는 중… (${list.size}장)", onDone = { msg ->
            status(msg)
            if (pendingDelete.isNotEmpty()) {
                deleteWithSystem(pendingDelete, msg)
            } else {
                showPhotosScreen()
            }
        }) {
            val store = SdCardStore(applicationContext, treeUri)
            val copied = ArrayList<PhotoInfo>()
            var fail = 0
            for ((i, p) in list.withIndex()) {
                val folder = folderFor(p)
                val res = store.copyPhoto(p, folder)
                if (res != null) copied.add(p) else fail++
                postStatus("SD 카드로 복사 중… ${i + 1}/${list.size} — $folder")
            }
            pendingDelete = copied
            "SD 카드로 ${copied.size}장 복사 완료" + (if (fail > 0) " · ${fail}장 실패" else "")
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

    private fun deleteWithSystem(list: List<PhotoInfo>, message: String) {
        if (list.isEmpty()) return
        if (list.size > MAX_DELETE_BATCH) {
            toast("한 번에 ${MAX_DELETE_BATCH}장까지 지울 수 있습니다")
            return
        }
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val uris = ArrayList<Uri>()
                for (p in list) uris.add(Uri.parse(p.uriString))
                val pi = MediaStore.createDeleteRequest(contentResolver, uris)
                pendingDeleteMsg = message
                startIntentSenderForResult(pi.intentSender, REQ_DELETE, null, 0, 0, 0)
                return
            } catch (e: Exception) {
                status("삭제 확인 창을 열지 못했습니다: ${e.message}")
            }
        }
        runTask("지우는 중…", onDone = {
            val post = pendingPost
            pendingPost = null
            post?.invoke()
            refreshPhotos()
        }) {
            var n = 0
            for (p in list) {
                val ok = runCatching { contentResolver.delete(Uri.parse(p.uriString), null, null) }.getOrDefault(0)
                if (ok > 0) n++
            }
            "$message — ${n}장 완료"
        }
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

    private fun checkServer() {
        runTask("서버 연결 확인 중…", onDone = { showJimiScreen() }) {
            val client = JimiClient(prefs.serverUrl, prefs.apiToken)
            val v = client.health()
            if (v == null) "서버에 닿지 않습니다. 주소와 인터넷 연결을 확인해 주세요.\n(${prefs.serverUrl})"
            else "서버 정상 ✓ (버전 $v)\n${prefs.serverUrl}"
        }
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
        return photos.filter { ids.contains(it.id) }
    }

    private fun showSelectionBar() {
        selectionBar.visibility = View.VISIBLE
        status("선택 ${adapter?.selected?.size ?: 0}장 — 아래 버튼을 눌러 주세요")
    }

    private fun hideSelectionBar() {
        adapter?.clearSelection()
        selectionBar.visibility = View.GONE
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

    private fun button(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 17f
        isAllCaps = false
        minHeight = dp(50)
        setPadding(dp(6), 0, dp(6), 0)
        setOnClickListener { onClick() }
    }

    private fun smallButton(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 16f
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(44)
        setPadding(dp(10), 0, dp(10), 0)
        setOnClickListener { onClick() }
    }

    private fun titleBar(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 21f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#0B1220"))
        setBackgroundColor(Color.WHITE)
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun emptyView(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 18f
        gravity = Gravity.CENTER
        setTextColor(Color.parseColor("#475569"))
        setPadding(dp(20), dp(40), dp(20), dp(40))
    }

    private fun divider(): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        setBackgroundColor(Color.parseColor("#E2E8F0"))
    }

    private fun card(title: String, body: String, buttons: List<Pair<String, () -> Unit>>): LinearLayout {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.parseColor("#E2E8F0"))
            }
        }
        box.addView(TextView(this).apply {
            text = title
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#0B1220"))
        })
        box.addView(TextView(this).apply {
            text = body
            textSize = 16f
            setTextColor(Color.parseColor("#334155"))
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
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        box.addView(TextView(this).apply {
            text = "사진을 보려면 권한이 필요합니다.\n'사진 및 동영상' 접근을 허용해 주세요."
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#0B1220"))
        })
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = dp(16)
        box.addView(button("권한 허용하기") {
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
                    status(pendingDeleteMsg + " — 삭제 완료")
                    val post = pendingPost
                    pendingPost = null
                    post?.invoke()
                    if (post == null) showPhotosScreen()
                } else {
                    status("삭제를 취소했습니다. (SD 카드로 복사한 사진은 그대로 있습니다)")
                    pendingPost = null
                }
                pendingDelete = emptyList()
                refreshPhotos()
            }
            REQ_PHOTO -> refreshPhotos()
        }
    }
}
