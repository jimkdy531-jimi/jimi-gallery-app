package com.kimdongyun.jimigallery

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.kimdongyun.jimigallery.core.AlbumGroup
import com.kimdongyun.jimigallery.core.AlbumGroups
import com.kimdongyun.jimigallery.core.AlbumOrder
import com.kimdongyun.jimigallery.core.AlbumTitle
import com.kimdongyun.jimigallery.core.CategoryClassifier
import com.kimdongyun.jimigallery.core.CollageLayout
import com.kimdongyun.jimigallery.core.DupFinder
import com.kimdongyun.jimigallery.core.MediaGroup
import com.kimdongyun.jimigallery.core.MediaGrouping
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.PhotoOrder
import com.kimdongyun.jimigallery.core.Plan
import com.kimdongyun.jimigallery.core.PlanParser
import com.kimdongyun.jimigallery.core.RenameRules
import com.kimdongyun.jimigallery.core.SearchQuery
import com.kimdongyun.jimigallery.core.TextUtil
import com.kimdongyun.jimigallery.core.TrashEntry
import com.kimdongyun.jimigallery.core.TrashLog
import com.kimdongyun.jimigallery.core.TrashPolicy
import com.kimdongyun.jimigallery.core.UploadProgress
import com.kimdongyun.jimigallery.core.UploadStatus
import com.kimdongyun.jimigallery.core.ViewMode

/**
 * 지미 갤러리 v2.0.0 — 사진이 주인공인 다크 갤러리.
 *
 * - 사진 탭: 날짜 묶음 그리드, 핀치로 3·4·5열, 일·월·연도 보기, 검색.
 * - 앨범 탭: 스마트 앨범(전체·동영상·즐겨찾기·스크린샷·휴지통) + 폰 폴더 카드.
 * - 정리 탭: 중복·스크린샷·큰 사진·SD 카드.
 * - 지미 탭: 한 번에 한 단계(업로드 → 정리안 → SD 적용 → 원본 정리).
 * 보기([PhotoActivity])는 좌우 스와이프·핀치 줌·동영상 재생·정보 시트를 갖는다.
 */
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

        /** 사진 탭의 유형 칩. */
        private val TYPE_FILTERS = listOf("전체", "사진", "동영상", "즐겨찾기", "스크린샷")

        /** 앨범 탭 '주요 앨범'에 먼저 보여 줄 카드 수(v2.2.0). 모두 보기로 전부 본다. */
        private const val MAJOR_ALBUM_LIMIT = 12
        private const val REQ_WRITE_ALBUM = 106
        private const val REQ_MAKE = 107

        private const val DELETE_MODE_PHOTO = 0
        private const val DELETE_MODE_PENDING = 1
        private const val DELETE_MODE_TRASH = 2

        // v2.2.2 — 폰 공용 휴지통 확인창(MediaStore.createTrashRequest) 요청 코드
        private const val REQ_TRASH = 108
        private const val REQ_TRASH_RESTORE = 109
        private const val TRASH_MODE_TRASH = 0
        private const val TRASH_MODE_RESTORE = 1

        /** v2.2.6 — 폰에서 사진이 바뀌어도 이만큼 기다렸다(디바운스) 한 번만 목록을 다시 읽는다. */
        internal const val MEDIA_REFRESH_DELAY_MS = 1000L
    }

    private lateinit var prefs: AppPrefs
    private lateinit var repo: PhotoRepository
    private lateinit var thumbs: ThumbCache

    private lateinit var content: FrameLayout
    private lateinit var progress: ProgressBar
    private lateinit var statusText: TextView
    private lateinit var headerTitle: TextView
    private lateinit var headerSubtitle: TextView
    private lateinit var selectionBar: LinearLayout
    private lateinit var selCountText: TextView
    private lateinit var selAllButton: Button
    private lateinit var selActionRows: List<View>
    private lateinit var tabViews: List<TextView>
    private lateinit var navItems: List<LinearLayout>
    private lateinit var navIcons: List<ImageView>
    private lateinit var searchRow: LinearLayout
    private lateinit var searchInput: EditText

    /** 사진(이미지)만 — 지미 업로드·정리 대상. 테스트도 이 목록에 사진을 넣는다. */
    private var photos: List<PhotoInfo> = emptyList()

    /** 동영상 목록(Android 13+ 는 READ_MEDIA_VIDEO 권한이 있어야 읽힌다). */
    private var videos: List<PhotoInfo> = emptyList()

    private var filtered: List<PhotoInfo> = emptyList()

    /** 지금 화면에 깔린 사진 목록(사진 탭·앨범 상세·정리 결과·휴지통). */
    private var screenPhotos: List<PhotoInfo> = emptyList()
    private var currentTab = TAB_PHOTOS
    private var typeFilter = 0
    private var viewMode: ViewMode = ViewMode.DAY
    private var columns = 3
    private var adapter: GalleryListAdapter? = null

    // ---------------------------------------------------------------- v2.2.3 스크롤 자리 기억
    /** 한 화면(사진·앨범 상세·휴지통)에서 보던 스크롤 자리. 첫 보이는 줄과 그 줄의 사진으로 기억한다. */
    private data class ScrollAnchor(val photoId: Long, val row: Int, val top: Int)

    /** 화면 이름표별로 기억해 둔 스크롤 자리 — 사진을 보고 돌아오거나 목록이 새로 고쳐져도 같은 자리로 간다. */
    private val scrollAnchors = HashMap<String, ScrollAnchor>()

    /** 뷰어에서 마지막으로 본 사진 — 좌우로 넘겨 다른 사진을 봤으면 그 사진 자리로 따라간다. */
    private var lastOpenedPhotoId = -1L

    /** 목록을 새로 읽은 뒤 이 사진 자리로 가야 한다(뷰어에서 바꾼 것이 있을 때). */
    private var focusAfterReload = -1L

    /** 지금 화면에 깔린 그리드의 이름표 — 탭을 바꾸기 직전에도 올바른 자리를 기억하려고 둔다. */
    private var currentGridKey: String? = null

    private var gridDrag: GridDragSelector? = null
    private var busy = false

    /** 앨범 탭에서 연 앨범(상세 보기). null 이면 앨범 목록. */
    private var albumDetail: Album? = null

    // ---------------------------------------------------------------- v2.2.0 앨범 선택·그룹·숨김
    /** 앨범 자체를 고르는 모드(길게 누르기 또는 '선택'). */
    private var albumSelMode = false
    /** 고른 앨범의 열쇠(스마트는 `smart:이름`, 그룹은 `group:이름`, 폴더는 폴더 이름). */
    private val selectedAlbums = LinkedHashSet<String>()
    /** 앨범 탭에서 '모두 보기'를 눌렀는가. */
    private var showAllAlbums = false
    /** 열어 둔 그룹(앨범 목록 화면). */
    private var groupView: AlbumGroup? = null
    /** 앨범 선택 모드 상단 캡슐 줄. */
    private lateinit var selTopRow: LinearLayout
    private var heroView: View? = null
    /** 사진 탭에서 고른 앨범 하나로 거른다(null 이면 전체). */
    private var albumFilter: String? = null
    private var albumSelBar: View? = null
    private lateinit var ops: MediaOps
    private var pendingWriteUris: List<Uri> = emptyList()
    private var pendingWriteAction: (() -> Unit)? = null
    private var pendingRenameAlbum: String? = null
    private var photoOrder: PhotoOrder = PhotoOrder.NEWEST
    private var albumOrder: AlbumOrder = AlbumOrder.RECENT

    /** 정리 탭에서 연 결과 화면. null 이면 정리 홈. */
    private var cleanScreen: CleanScreen? = null
    /** 앨범 탭에서 연 휴지통 화면인가. */
    private var trashScreen = false

    private var searchQuery = ""
    private var countChip: TextView? = null
    private var headerCollapsed = false

    internal var backClock: () -> Long = { System.currentTimeMillis() }
    private var lastBackAt = 0L

    private var pendingDeleteMsg = ""
    private var resultPhotos: List<PhotoInfo> = emptyList()

    // 삭제 확인창은 한 번에 800장까지만 받는다 — 많은 양은 나눠 차례로 띄운다.
    private var deleteQueue: List<PhotoInfo> = emptyList()
    private var deleteQueueFromTrash = false
    private var deleteQueueDeleted = 0
    private var deleteMode = DELETE_MODE_PHOTO

    // v2.2.2 — 폰 공용 휴지통. 확인창 1회에 800장까지, 많으면 나눠 차례로 띄운다.
    private var trashQueue: List<PhotoInfo> = emptyList()
    private var trashQueueMode = TRASH_MODE_TRASH
    private var trashQueueDone = 0
    private var trashQueueNote = ""

    /** 마지막 새로 고침 때 읽은 폰 공용 휴지통 사진(삼성 갤러리와 같은 목록). */
    private var trashed: List<PhotoInfo> = emptyList()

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

    // ---------------------------------------------------------------- v2.2.6 사진 목록 스스로 새로 고침
    /**
     * 폰에서 사진이 늘거나 바뀌면(카메라·스크린샷·다른 앱 편집) 목록을 스스로 다시 읽는다.
     * v2.2.5 까지는 사진 목록을 지켜보는 감시자가 없어, 앱을 켜 둔 채 찍은 사진이
     * 앱을 껐다 켜야 보였다(사용자 제보 3).
     */
    private var mediaObserver: ContentObserver? = null
    /** 감시자가 불렀지만 아직 목록에 반영하지 못한 변화가 있다. */
    private var mediaChangePending = false
    /** 이미 디바운스 예약이 걸려 있다(변화가 여러 번 와도 한 번만 읽는다). */
    private var mediaRefreshQueued = false
    /** 지금 목록을 읽는 중 — 끝나기 전에 또 읽지 않는다. */
    private var refreshInFlight = false
    /** 화면이 앞에 떠 있는가(onStart~onStop). */
    private var activityStarted = false

    private val mediaRefreshRunnable = Runnable {
        mediaRefreshQueued = false
        onMediaChangedOutside()
    }

    // ---------------------------------------------------------------- lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = AppPrefs(this)
        repo = PhotoRepository(this)
        thumbs = ThumbCache(this)
        jobStore = JimiJobStore(this)
        viewMode = prefs.viewMode
        columns = prefs.gridColumns

        content = findViewById(R.id.content)
        progress = findViewById(R.id.progress)
        statusText = findViewById(R.id.statusText)
        headerTitle = findViewById(R.id.appTitle)
        headerSubtitle = findViewById(R.id.headerSubtitle)
        selectionBar = findViewById(R.id.selectionBar)
        selCountText = findViewById(R.id.selCount)
        selAllButton = findViewById(R.id.selAll)
        selTopRow = findViewById(R.id.selTopRow)
        ops = MediaOps(this)
        photoOrder = prefs.photoOrder
        albumOrder = prefs.albumOrder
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

        // 안드로이드 표준 뒤로가기 — 단계별로 되돌리고, 홈에서는 두 번 눌러야 종료된다.
        onBackPressedDispatcher.addCallback(this, backCallback)

        findViewById<ImageView>(R.id.btnSettings).setOnClickListener { openSettings() }
        selActionRows = emptyList()
        buildSelectionBar()
        selAllButton.setOnClickListener { if (albumSelMode) toggleSelectAllAlbums() else toggleSelectAll() }
        findViewById<Button>(R.id.selClear).setOnClickListener {
            if (albumSelMode) exitAlbumSelection() else {
                hideSelectionBar()
                status("선택을 해제했습니다")
            }
        }

        selectTab(intent?.getIntExtra(EXTRA_START_TAB, TAB_PHOTOS) ?: TAB_PHOTOS)
        if (hasPhotoPermission()) {
            refreshPhotos()
            startWatchingMedia()
        } else {
            requestPermissions(requiredPermissions(), REQ_PERM)
        }
    }

    override fun onStart() {
        super.onStart()
        activityStarted = true
        startWatchingMedia()
        // 꺼져 있는 동안 바뀐 것이 있으면(찍은 사진·다른 앱 편집) 한 번 읽는다.
        if (mediaChangePending && !refreshInFlight) queueMediaRefresh()
    }

    override fun onStop() {
        activityStarted = false
        super.onStop()
    }

    /** 폰의 사진·동영상 목록을 지켜본다. 권한이 없으면 등록하지 않는다. */
    private fun startWatchingMedia() {
        if (mediaObserver != null || !hasPhotoPermission()) return
        val obs = object : ContentObserver(pollHandler) {
            override fun onChange(selfChange: Boolean) {
                if (activityStarted) queueMediaRefresh() else mediaChangePending = true
            }
        }
        val ok = runCatching {
            contentResolver.registerContentObserver(repo.collectionUri(), true, obs)
            contentResolver.registerContentObserver(repo.videoCollectionUri(), true, obs)
        }.isSuccess
        if (ok) mediaObserver = obs
    }

    /** 변화가 몰려 와도 [MEDIA_REFRESH_DELAY_MS] 뒤에 한 번만 읽는다. */
    private fun queueMediaRefresh() {
        if (mediaRefreshQueued) return
        mediaRefreshQueued = true
        pollHandler.postDelayed(mediaRefreshRunnable, MEDIA_REFRESH_DELAY_MS)
    }

    /** 예약한 자동 새로 고침을 취소한다(사용자가 직접 한 새로 고침이 있으면 그것으로 충분). */
    private fun cancelPendingMediaRefresh() {
        pollHandler.removeCallbacks(mediaRefreshRunnable)
        mediaRefreshQueued = false
        mediaChangePending = false
    }

    /**
     * 폰에서 사진이 바뀌었다 — 화면을 망가뜨리지 않는 선에서 조용히 다시 읽는다.
     * 고르는 중이거나 정리 결과를 보고 있으면 미뤄 두고, 그 화면이 끝날 때 적용한다.
     */
    private fun onMediaChangedOutside() {
        if (isFinishing || isDestroyed) return
        if (!activityStarted) {
            mediaChangePending = true
            return
        }
        if (busy || refreshInFlight) {
            mediaChangePending = true
            return
        }
        if (adapter?.selected?.isNotEmpty() == true || albumSelMode) {
            mediaChangePending = true
            return
        }
        if (currentTab == TAB_CLEAN && cleanScreen != null) {
            mediaChangePending = true
            return
        }
        mediaChangePending = false
        refreshPhotos(silent = true)
    }

    /** 미뤄 둔 자동 새로 고침이 있으면 지금 한다. */
    private fun flushPendingMediaRefresh() {
        if (mediaChangePending && activityStarted) queueMediaRefresh()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        val tab = intent?.getIntExtra(EXTRA_START_TAB, TAB_PHOTOS) ?: TAB_PHOTOS
        selectTab(tab)
    }

    override fun onResume() {
        super.onResume()
        viewMode = prefs.viewMode
        columns = prefs.gridColumns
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
        stopWatchingMedia()
        gridDrag?.cancel()
        thumbs.shutdown()
    }

    /** 폰 사진 목록 감시를 끝낸다(권한이 늦게 허용되면 다시 등록한다). */
    private fun stopWatchingMedia() {
        val obs = mediaObserver ?: return
        mediaObserver = null
        pollHandler.removeCallbacks(mediaRefreshRunnable)
        mediaRefreshQueued = false
        runCatching { contentResolver.unregisterContentObserver(obs) }
    }

    private fun requiredPermissions(): Array<String> {
        val list = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            list.add(Manifest.permission.READ_MEDIA_IMAGES)
            list.add(Manifest.permission.READ_MEDIA_VIDEO)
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
            if (hasPhotoPermission()) {
                refreshPhotos()
                startWatchingMedia()
            } else showPermissionCard()
        }
    }

    // ---------------------------------------------------------------- data
    /** 사진 + 동영상 — 폰 공용 휴지통에 넣은 것은 MediaStore 조회에서 이미 빠진 목록. */
    private fun allMedia(): List<PhotoInfo> = (photos + videos).sortedByDescending { it.time }

    private fun visibleMedia(): List<PhotoInfo> {
        val trashed = prefs.trashIds()
        return allMedia().filter { it.id !in trashed }
    }

    private fun refreshPhotos(extra: String? = null, silent: Boolean = false) {
        if (!silent) status("사진 목록을 읽는 중…")
        // 직접 새로 고치면 미뤄 둔 자동 새로 고침은 필요 없다.
        cancelPendingMediaRefresh()
        refreshInFlight = true
        Thread {
            try {
                val images = repo.loadAll()
                val vids = if (repo.hasVideoAccess()) {
                    runCatching { repo.loadVideos() }.getOrDefault(emptyList())
                } else emptyList()
                // v2.2.2 — 폰 공용 휴지통(삼성 갤러리와 같은 곳)의 목록도 함께 읽는다.
                val trash = if (SystemTrash.canUse()) {
                    runCatching { repo.loadTrashed() }.getOrDefault(emptyList())
                } else emptyList()
                val access = repo.accessState()
                runOnUiThread {
                    refreshInFlight = false
                    photos = images
                    videos = vids
                    trashed = trash
                    rebuildScreen()
                    val base = if (images.isEmpty() && vids.isEmpty()) "사진이 없습니다. 사진 권한을 확인해 주세요."
                    else buildString {
                        append("사진 ${images.size}장")
                        if (vids.isNotEmpty()) append(" · 동영상 ${vids.size}개")
                        append(" · ")
                        append(TextUtil.formatBytes((images + vids).sumOf { it.size }))
                    }
                    val notice = if (access == PhotoAccess.PARTIAL_SELECTED)
                        UploadProgress.partialAccessNote()
                    else null
                    if (!silent) status(listOfNotNull(base, notice, extra).joinToString("\n"))
                }
            } catch (e: Exception) {
                // 읽다가 막혀도 '읽는 중' 상태에 갇히지 않는다(자동 새로 고침이 멈추지 않게).
                runOnUiThread {
                    refreshInFlight = false
                    if (!silent) status("사진 목록을 읽지 못했습니다 — 사진 권한을 확인해 주세요")
                }
            }
        }.start()
    }

    private fun applyFilter() {
        var list = visibleMedia()
        val q = SearchQuery(searchQuery)
        if (!q.isEmpty) list = list.filter { q.matches(it, prefs.isFavorite(it.id)) }
        list = when (typeFilter) {
            1 -> list.filter { !it.isVideo }
            2 -> list.filter { it.isVideo }
            3 -> list.filter { prefs.isFavorite(it.id) }
            4 -> list.filter { it.isScreenshot }
            else -> list
        }
        val albumName = albumFilter
        if (albumName != null) list = list.filter { it.bucket == albumName }
        filtered = list
    }

    private fun rebuildScreen() {
        // v2.2.3 — 다시 그리기 전에 보던 자리를 기억해 두었다가, 같은 화면을 그리면 그 자리로 돌아간다.
        rememberGridScroll()
        applyFilter()
        when (currentTab) {
            TAB_PHOTOS -> showPhotosScreen()
            TAB_FOLDERS -> when {
                trashScreen -> showTrashScreen()
                albumDetail == null -> showAlbumsScreen()
                else -> showAlbumDetail(albumDetail!!)
            }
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
        trashScreen = false
        setSelectionActionsForTrash(false)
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
            v.setTypeface(Typeface.DEFAULT, if (on) Typeface.BOLD else Typeface.NORMAL)
        }
        navItems.forEachIndexed { i, v -> v.isSelected = i == currentTab }
        navIcons.forEachIndexed { i, v ->
            v.setColorFilter(if (i == currentTab) Palette.ACCENT else Palette.SUB_2)
        }
    }

    // ---------------------------------------------------------------- 헤더
    private fun setHeader(title: String, subtitle: String, collapsed: Boolean = false) {
        headerTitle.text = title
        headerSubtitle.text = subtitle
        headerCollapsed = collapsed
        headerTitle.scaleX = if (collapsed) 0.74f else 1f
        headerTitle.scaleY = if (collapsed) 0.74f else 1f
        headerTitle.pivotX = 0f
        headerSubtitle.alpha = if (collapsed) 0f else 1f
        headerSubtitle.visibility = if (collapsed) View.INVISIBLE else View.VISIBLE
    }

    /** 스크롤에 반응해 큰 제목을 줄이고 부제를 감춘다. */
    private fun collapseHeader(collapsed: Boolean) {
        if (headerCollapsed == collapsed) return
        headerCollapsed = collapsed
        headerTitle.pivotX = 0f
        headerTitle.animate()
            .scaleX(if (collapsed) 0.74f else 1f)
            .scaleY(if (collapsed) 0.74f else 1f)
            .setDuration(180L)
            .start()
        if (collapsed) {
            headerSubtitle.animate().alpha(0f).setDuration(120L).withEndAction {
                if (headerCollapsed) headerSubtitle.visibility = View.INVISIBLE
            }.start()
        } else {
            headerSubtitle.visibility = View.VISIBLE
            headerSubtitle.animate().alpha(1f).setDuration(160L).start()
        }
    }

    private fun onGridScrolled(view: AbsListView, firstVisible: Int) {
        val top = view.getChildAt(0)?.top ?: 0
        collapseHeader(firstVisible > 0 || top < -dp(6))
        // v2.2.1 — 히어로 배너는 이제 목록의 첫 줄이라 스크롤에 따라 저절로 올라간다.
        // (예전처럼 여기서 감추거나 펼치면 목록 높이가 바뀌어 그 자리에서 화면이 튀었다)
    }

    // ---------------------------------------------------------------- tab 1: 사진
    private fun showPhotosScreen() {
        content.removeAllViews()
        adapter = null
        countChip = null
        heroView = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        content.addView(root, matchParent())
        setHeader("사진", photoHeaderLine())

        // 삼성 갤러리처럼 맨 위에 대표 사진 히어로 배너(최근 항목).
        // v2.2.1 — 목록 밖에 두고 감추면 높이가 바뀌며 튀므로, 목록의 첫 줄로 넣어 함께 스크롤한다.
        val hero = photoHero()
        heroView = hero

        root.addView(chipsRow())

        if (filtered.isEmpty()) {
            screenPhotos = emptyList()
            root.addView(emptyView(if (allMedia().isEmpty()) "사진이 없습니다" else "조건에 맞는 사진이 없습니다"))
            return
        }

        val grid = buildGrid(filtered, hero = hero)
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        restoreGridScroll(grid, gridScreenKey() ?: "photos")
        Ui.riseIn(grid)
    }

    /**
     * 사진 탭 맨 위 히어로 배너 — 대표 사진 + `최근 항목` + `이미지 N개 동영상 M개`.
     * 스크롤하면 사라지고, 누르면 그 앨범을 연다.
     */
    private fun photoHero(): View? {
        if (typeFilter != 0 || albumFilter != null || searchQuery.isNotBlank() || viewMode != ViewMode.DAY) return null
        val media = filtered
        if (media.isEmpty()) return null
        val images = media.count { !it.isVideo }
        val videos = media.count { it.isVideo }
        val card = FrameLayout(this).apply {
            // v2.2.1 — 목록의 첫 줄로 들어가므로 높이는 카드가 스스로 정한다(최소 높이).
            minimumHeight = dp(186)
            background = roundedBackground(Palette.SURFACE_2, dp(18))
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
            isClickable = true
            contentDescription = "최근 항목 앨범 열기"
            setOnClickListener { openAlbum(smartAlbums().first()) }
        }
        val cover = media.firstOrNull()
        if (cover != null) {
            val iv = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            card.addView(iv)
            thumbs.load(cover, resources.displayMetrics.widthPixels) { bmp -> if (bmp != null) iv.setImageBitmap(bmp) }
        }
        card.addView(View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            background = bottomFade(bottomColor = Color.parseColor("#F2000000"), topColor = Color.TRANSPARENT)
        })
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(14))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.BOTTOM }
        }
        col.addView(Ui.text(this, "최근 항목", 24f, Color.WHITE, bold = true, maxLines = 1).apply {
            setShadowLayer(6f, 0f, 1f, Color.BLACK)
        })
        col.addView(Ui.text(
            this,
            "이미지 ${images}개" + (if (videos > 0) " 동영상 ${videos}개" else ""),
            13f, Color.parseColor("#E6FFFFFF"), maxLines = 1
        ).apply { setPadding(0, dp(2), 0, 0) })
        card.addView(col)
        Ui.pressable(card)
        return card
    }

    private fun photoHeaderLine(): String {
        val all = visibleMedia()
        if (all.isEmpty()) return "사진을 불러오는 중…"
        val vids = all.count { it.isVideo }
        return buildString {
            append("${all.size}장")
            if (vids > 0) append(" · 동영상 $vids")
            append(" · ${TextUtil.formatBytes(all.sumOf { it.size })}")
            val fav = all.count { prefs.isFavorite(it.id) }
            if (fav > 0) append(" · 즐겨찾기 $fav")
        }
    }

    /** 사진 탭 위 칩 줄: 보기(일/월/연도) · 유형 · 정렬 · 앨범 · 열 수 · 장수. */
    private fun chipsRow(): HorizontalScrollView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(2), dp(10), dp(6))
        }
        row.addView(pillChip(this, "보기 " + viewMode.short + " ▾", selected = viewMode != ViewMode.DAY) {
            showViewModeDialog()
        }, chipParams())
        row.addView(pillChip(this, TYPE_FILTERS[typeFilter], selected = typeFilter != 0) {
            showTypeDialog()
        }, chipParams())
        row.addView(pillChip(this, "정렬 " + photoOrder.label + " ▾", selected = photoOrder != PhotoOrder.NEWEST) {
            showOrderDialog()
        }, chipParams())
        row.addView(pillChip(
            this,
            albumFilter?.let { "앨범 " + (AlbumTitle.parse(it).name.ifBlank { it }) + " ▾" } ?: "앨범 전체 ▾",
            selected = albumFilter != null
        ) { showAlbumFilterDialog() }, chipParams())
        row.addView(pillChip(this, "▦ ${columns}열", selected = false) {
            setColumns(if (columns >= 5) 3 else columns + 1)
        }, chipParams())
        val count = TextView(this).apply {
            text = "${filtered.size}개"
            textSize = 13f
            setTextColor(Palette.SUB_2)
            setPadding(dp(6), 0, dp(4), 0)
            maxLines = 1
        }
        countChip = count
        row.addView(count)
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(Palette.BG)
            addView(row)
        }
    }

    private fun chipParams() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { rightMargin = dp(6) }

    private fun showViewModeDialog() {
        val labels = arrayOf("일별 — 하루씩 묶어 보기", "월별 — 한 달씩 묶어 보기", "연도별 — 한 해씩 묶어 보기")
        AlertDialog.Builder(this)
            .setTitle("어떻게 묶어 볼까요?")
            .setItems(labels) { _, which ->
                setViewMode(ViewMode.values()[which])
            }
            .show()
    }

    /** 보기 단위 바꾸기(일·월·연도). */
    internal fun setViewMode(mode: ViewMode) {
        viewMode = mode
        prefs.viewMode = mode
        rebuildScreen()
        toast(mode.label + " 보기")
    }

    private fun showTypeDialog() {
        AlertDialog.Builder(this)
            .setTitle("무엇을 볼까요?")
            .setItems(TYPE_FILTERS.toTypedArray()) { _, which ->
                typeFilter = which
                rebuildScreen()
            }
            .show()
    }

    /** 열 수 바꾸기(칩·핀치). 스크롤 위치를 기억해 같은 곳을 보여 준다. */
    private fun setColumns(newColumns: Int) {
        val cols = newColumns.coerceIn(3, 5)
        if (cols == columns && prefs.gridColumns == cols) return
        columns = cols
        prefs.gridColumns = cols
        val position = (findGrid()?.firstVisiblePosition) ?: 0
        rebuildScreen()
        findGrid()?.setSelection(position)
        status("사진을 ${cols}열로 봅니다")
    }

    private fun findGrid(): PinchGridView? {
        fun walk(v: View): PinchGridView? {
            if (v is PinchGridView) return v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))?.let { return it }
            return null
        }
        return walk(content)
    }

    // ---------------------------------------------------------------- v2.2.3 스크롤 자리 복원
    /**
     * 지금 그리드가 보이는 자리를 화면 이름표로 기억한다.
     * 사진을 열었다 돌아오거나, 즐겨찾기·삭제처럼 목록을 다시 그릴 때 이 자리로 돌아간다.
     */
    private fun rememberGridScroll() {
        val key = currentGridKey ?: gridScreenKey() ?: return
        val ad = adapter ?: return
        val grid = findGrid() ?: return
        val first = grid.firstVisiblePosition
        if (first < 0) return
        val top = grid.getChildAt(0)?.top ?: 0
        scrollAnchors[key] = ScrollAnchor(anchorIdAt(ad, first), first, top)
    }

    /** 그리드 줄 [row] 에서 시작하는 첫 사진의 id(사진 줄이 아니면 -1). */
    private fun anchorIdAt(ad: GalleryListAdapter, row: Int): Long =
        (ad.rows.getOrNull(row) as? GalleryListAdapter.Row.PhotoRow)?.photos?.firstOrNull()?.id ?: -1L

    /** 화면 이름표 — 필터·보기 단위까지 넣어 화면마다 따로 기억한다. 그리드가 없는 화면은 null. */
    private fun gridScreenKey(): String? = when {
        currentTab == TAB_PHOTOS ->
            "photos:${viewMode}:${typeFilter}:${albumFilter ?: ""}:${photoOrder}:$searchQuery"
        currentTab == TAB_FOLDERS && trashScreen -> "trash"
        currentTab == TAB_FOLDERS && albumDetail != null -> "album:" + albumDetail!!.key
        else -> null
    }

    /** 그리드를 만든 직후, 그 화면에서 보던 자리로 돌아간다. 사진 id 로 찾아 줄이 밀려도 따라간다. */
    private fun restoreGridScroll(grid: PinchGridView, key: String) {
        currentGridKey = key
        val ad = adapter ?: return
        if (ad.count == 0) return
        val focus = focusAfterReload
        focusAfterReload = -1L
        val anchor = if (focus > 0) ScrollAnchor(focus, 0, 0) else scrollAnchors[key] ?: return
        if (anchor.photoId <= 0 && anchor.row <= 0 && anchor.top == 0) return
        val byPhoto = rowOfPhoto(ad, anchor.photoId)
        val row = if (byPhoto >= 0) byPhoto else anchor.row.coerceIn(0, ad.count - 1)
        // 사진으로 찾았으면 그 사진이 화면 맨 위에 오게, 아니면 기억한 위치만큼 띄운다.
        grid.setSelectionFromTop(row, if (byPhoto >= 0) 0 else anchor.top)
    }

    /** 이 사진이 들어 있는 줄 번호(없으면 -1). */
    private fun rowOfPhoto(ad: GalleryListAdapter, id: Long): Int {
        if (id <= 0) return -1
        ad.rows.forEachIndexed { i, r ->
            if (r is GalleryListAdapter.Row.PhotoRow && r.photos.any { it.id == id }) return i
        }
        return -1
    }

    /** 뷰어에서 좌우로 넘겨 본 사진 자리로 부드럽게 따라간다. */
    private fun scrollGridToPhoto(id: Long) {
        val grid = findGrid() ?: return
        val ad = adapter ?: return
        val row = rowOfPhoto(ad, id)
        if (row >= 0) grid.setSelectionFromTop(row, 0)
    }

    private fun cellPx(): Int {
        val w = resources.displayMetrics.widthPixels
        // 좌우 1dp 여백 + 칸 사이 2dp(1dp×2) 간격
        val gaps = dp(2) * columns + dp(2)
        return ((w - gaps) / columns).coerceAtLeast(dp(60))
    }

    /** 검색어·유형이 바뀔 때 목록만 다시 그린다(검색 입력 포커스 유지). */
    private fun refreshPhotoList() {
        applyFilter()
        val ad = adapter
        if (ad != null && currentTab == TAB_PHOTOS && albumDetail == null && cleanScreen == null && !trashScreen) {
            ad.updateLayout(columns, cellPx())
            ad.rows = screenRows(filtered)
            screenPhotos = ad.flatPhotos
            countChip?.text = "${filtered.size}개"
            headerSubtitle.text = photoHeaderLine()
        } else {
            rebuildScreen()
        }
    }

    private fun buildRows(list: List<PhotoInfo>): List<GalleryListAdapter.Row> =
        GalleryListAdapter.toRows(MediaGrouping.groups(list, viewMode, order = photoOrder), columns)

    /** 그리드 하나를 만들고 스크롤·핀치·드래그 선택을 연결한다. */
    private fun buildGrid(
        list: List<PhotoInfo>,
        groups: List<MediaGroup>? = null,
        hero: View? = null
    ): PinchGridView {
        val grid = PinchGridView(this).apply {
            // v2.2.1 — 스크롤할 때마다 화면 전체를 비트맵으로 구워 두는 캐시를 끈다.
            // 저사양 기기에서는 그 비트맵을 매 프레임 새로 만들어 오히려 끊겼다.
            isScrollingCacheEnabled = false
            cacheColorHint = Palette.BG
        }
        val ad = GalleryListAdapter(
            this, thumbs, prefs, cellPx(),
            { p -> onPhotoClick(p) },
            { p -> selectPhoto(p) },
            { v, e -> gridDrag?.onCellTouch(v, e) == true },
            { p -> openViewer(p) }
        )
        ad.columns = columns
        ad.hero = hero
        ad.rows = screenRows(list, groups, hero)
        // v2.2.6 — 뷰어에는 '화면에 실제로 깔린 순서'(왼쪽→오른쪽, 위→아래)를 넘긴다.
        // 날짜 묶음·이름순·크기순 화면에서 목록 배열(list)과 보이는 순서가 다를 수 있다.
        screenPhotos = ad.flatPhotos
        attachGrid(grid, ad)
        grid.columns = columns
        grid.onColumnsChange = { proposed -> setColumns(proposed) }
        grid.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView, scrollState: Int) {}
            override fun onScroll(view: AbsListView, firstVisibleItem: Int, visibleItemCount: Int, totalItemCount: Int) {
                onGridScrolled(view, firstVisibleItem)
            }
        })
        return grid
    }

    /**
     * 화면 앞에 놓을 줄 목록. v2.2.1 — 대표 사진 배너는 목록의 첫 줄([GalleryListAdapter.Row.Hero])로
     * 들어간다. 목록 밖에서 보였다 감췄다 하면 그때마다 목록 높이가 바뀌어 스크롤이 튀었다.
     */
    private fun screenRows(
        list: List<PhotoInfo>,
        groups: List<MediaGroup>? = null,
        hero: View? = heroView
    ): List<GalleryListAdapter.Row> {
        val rows = if (groups != null) GalleryListAdapter.toRows(groups, columns) else buildRows(list)
        return if (hero != null) listOf(GalleryListAdapter.Row.Hero) + rows else rows
    }

    private fun onPhotoClick(p: PhotoInfo) {
        val ad = adapter
        if (ad != null && ad.selected.isNotEmpty()) {
            ad.toggleSelection(p)
            if (ad.selected.isEmpty()) hideSelectionBar() else showSelectionBar()
            return
        }
        openViewer(p)
    }

    /** 사진을 크게 연다(뷰어). 선택 중에도 ⤢ 로 그 사진만 볼 수 있다. */
    private fun openViewer(p: PhotoInfo) {
        // v2.2.3 — 뷰어를 닫았을 때 보던 자리로 돌아오도록 지금 자리를 기억한다.
        rememberGridScroll()
        lastOpenedPhotoId = p.id
        // v2.2.6 — 그리드에 보이는 순서 그대로 넘긴다(뷰어가 사진을 다시 정렬하지 않는다).
        val order = adapter?.flatPhotos ?: screenPhotos
        PhotoActivity.start(this, p.id, order.map { it.id }, REQ_PHOTO)
    }

    private fun selectPhoto(p: PhotoInfo) {
        val ad = adapter ?: return
        ad.toggleSelection(p)
        if (ad.selected.isEmpty()) hideSelectionBar() else showSelectionBar()
    }

    // ---------------------------------------------------------------- 선택 바(공통)
    /**
     * 선택 모드 하단 알약 바를 만든다 — v2.2.0 삼성 갤러리 모양.
     * 보이는 칸: 만들기 · 공유 · 삭제 · 더보기. 나머지 일(지미·SD·드라이브·즐겨찾기)은 더보기 안에 있다.
     */
    private fun buildSelectionBar() {
        val bar = selectionBar
        bar.removeAllViews()
        bar.addView(barButton(R.id.selCreate, "만들기", R.drawable.ic_create) {
            val sel = selectedPhotos()
            hideSelectionBar()
            showCreateMenu(sel)
        })
        bar.addView(barButton(R.id.selShare, "공유", R.drawable.ic_share) {
            val sel = selectedPhotos()
            hideSelectionBar()
            sharePhotos(sel, "사진 공유")
        })
        bar.addView(barButton(R.id.selDelete, "삭제", R.drawable.ic_trash) {
            val sel = selectedPhotos()
            hideSelectionBar()
            confirmMoveToTrash(sel)
        })
        bar.addView(barButton(R.id.selMore, "더보기", R.drawable.ic_more) {
            val sel = selectedPhotos()
            hideSelectionBar()
            showPhotoMoreMenu(sel)
        })
        selActionRows = listOf(bar)
    }

    /** 알약 바 한 칸 — 아이콘 위, 이름 아래. 큰 글씨에서도 잘리지 않게 줄을 나눈다. */
    private fun barButton(id: Int, label: String, iconRes: Int, onClick: () -> Unit): Button =
        Button(this).apply {
            this.id = id
            text = label
            textSize = 12f
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            includeFontPadding = false
            setTextColor(Color.WHITE)
            background = null
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(dp(2), dp(8), dp(2), dp(8))
            setCompoundDrawablesWithIntrinsicBounds(0, iconRes, 0, 0)
            compoundDrawablePadding = dp(5)
            compoundDrawablesRelative.getOrNull(1)?.let { d ->
                d.setBounds(0, 0, dp(24), dp(24))
                d.setColorFilter(Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN)
            }
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            contentDescription = label
            isClickable = true
        }

    /** 상단 선택 캡슐 줄을 보이거나 감춘다. */
    private fun showSelectionCapsule(count: Int, all: Boolean, albumMode: Boolean = false) {
        selTopRow.visibility = View.VISIBLE
        selCountText.text = "${count}개 선택됨"
        selAllButton.text = if (all) "전체 해제" else "전체"
        selAllButton.contentDescription = if (albumMode) "앨범 전체 선택" else "사진 전체 선택"
    }

    // ---------------------------------------------------------------- tab 2: 앨범
    /**
     * 앨범 한 칸.
     *
     * [title] 은 실제 폴더 이름(예: `05 가족·생활 2016-2017`) 또는 스마트 앨범 이름이고,
     * [displayTitle] 은 앨범 이름을 바꿨을 때의 표시 이름이다(실제 폴더는 그대로).
     * [parts] 로 연도를 앞(배지)에, 이름은 두 줄로 보여 준다(v2.1.0 유지).
     */
    private data class Album(
        val title: String,
        val count: Int,
        val bytes: Long,
        val thumb: PhotoInfo?,
        val photos: List<PhotoInfo>,
        val smart: Boolean = false,
        val isTrash: Boolean = false,
        val groupName: String? = null,
        val hidden: Boolean = false,
        val displayTitle: String = title,
        /** 그룹이면 묶인 앨범 수. */
        val memberCount: Int = 0
    ) {
        val parts: AlbumTitle = AlbumTitle.parse(displayTitle)

        /** 카드에 큰 글씨로 쓸 이름(연도 제외, 없으면 연도). */
        val cardName: String get() = parts.name.ifBlank { parts.year ?: displayTitle }

        /** 고르기·기억에 쓰는 열쇠(같은 이름의 폴더와 스마트 앨범을 구분한다). */
        val key: String get() = when {
            smart -> "smart:$title"
            groupName != null -> "group:$groupName"
            else -> title
        }
    }

    /** 앨범 탭 — 삼성 갤러리처럼 `주요 앨범` 3열 카드 + `모두 보기` + 앨범 선택 모드. */
    private fun showAlbumsScreen() {
        content.removeAllViews()
        adapter = null
        screenPhotos = emptyList()
        heroView = null
        val group = groupView
        if (group != null) {
            showGroupDetail(group)
            return
        }
        val groups = prefs.albumGroups()
        val smart = smartAlbums()
        val folders = folderAlbums()
        val hiddenCount = prefs.hiddenAlbumNames().size
        setHeader(
            if (showAllAlbums) "모든 앨범" else "앨범",
            buildString {
                append("그룹 ${groups.size}개 · 폴더 ${folders.size}개")
                if (hiddenCount > 0) append(" · 숨김 $hiddenCount")
            }
        )

        val scroll = ScrollView(this).apply { setBackgroundColor(Palette.BG) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(90))
        }
        scroll.addView(box)
        content.addView(scroll, matchParent())

        // 앨범 정렬·선택 도구 줄
        val tools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), dp(2))
        }
        tools.addView(pillChip(this, "정렬 " + albumOrder.label + " ▾", selected = false) {
            showAlbumOrderDialog()
        })
        tools.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        tools.addView(pillChip(this, if (albumSelMode) "선택 끝내기" else "선택", selected = albumSelMode) {
            if (albumSelMode) exitAlbumSelection() else enterAlbumSelection(null)
        })
        box.addView(tools)

        // 주요 앨범 / 모두 보기
        box.addView(Ui.sectionTitle(
            this,
            if (showAllAlbums) "모든 앨범" else "주요 앨범",
            if (showAllAlbums) "접기" else "모두 보기"
        ) {
            showAllAlbums = !showAllAlbums
            rebuildScreen()
        })

        val all = ArrayList<Album>()
        // 그룹 카드 먼저
        for (g in groups) all.add(groupAlbum(g, smart + folders))
        all.addAll(smart)
        all.addAll(folders)
        val visible = if (showAllAlbums) all else all.take(MAJOR_ALBUM_LIMIT)

        if (visible.isEmpty()) {
            box.addView(emptyView("앨범이 없습니다"))
            return
        }
        val grid = LinearLayout(this).apply {
            id = R.id.albumGrid
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(2), dp(6), dp(4))
        }
        box.addView(grid)
        val size = albumCellPx()
        for (row in visible.chunked(3)) {
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (a in row) line.addView(albumCard(a, size))
            for (i in row.size until 3) {
                line.addView(View(this), LinearLayout.LayoutParams(size, size).apply {
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                })
            }
            grid.addView(line)
        }
        if (!showAllAlbums && all.size > MAJOR_ALBUM_LIMIT) {
            box.addView(Ui.text(this, "앨범 ${all.size - MAJOR_ALBUM_LIMIT}개 더 있음 · 위의 '모두 보기'", 13f, Palette.SUB_2).apply {
                setPadding(dp(18), dp(6), dp(18), dp(2))
            })
        }
        if (hiddenCount > 0) {
            box.addView(Ui.text(this, "숨긴 앨범 ${hiddenCount}개 보기", 14f, Palette.ACCENT).apply {
                setPadding(dp(18), dp(12), dp(18), dp(10))
                isClickable = true
                setOnClickListener { showHiddenAlbums() }
            })
        }
        box.addView(Ui.text(
            this,
            "앨범을 길게 누르면 여러 앨범을 골라 그룹으로 묶거나 옮길 수 있습니다.\n" +
                "앨범 이름을 바꾸거나 숨기려면 앨범을 골라 '더보기'를 누르세요.",
            13f, Palette.SUB_2
        ).apply {
            setPadding(dp(18), dp(10), dp(18), dp(8))
            Ui.lineSpacing(this, 2f)
        })
        scroll.setOnScrollChangeListener { _, _, _, _, _ ->
            collapseHeader(scroll.scrollY > dp(8))
        }
        if (albumSelMode) attachAlbumSelectionBar()
    }

    private fun albumCellPx(): Int {
        val w = resources.displayMetrics.widthPixels
        // 바깥 여백 6dp×2 + 카드 사이 여백 3dp×2×3
        return (w - dp(12) - dp(18)) / 3
    }

    /** 스마트 앨범 — 삼성 갤러리의 `최근 항목`·`즐겨찾기`·`스크린샷`·`동영상`·`휴지통`. */
    private fun smartAlbums(): List<Album> {
        val all = visibleMedia()
        val vids = all.filter { it.isVideo }
        val favs = all.filter { prefs.isFavorite(it.id) }
        val shots = all.filter { it.isScreenshot }
        val trashPhotos = trashPhotos()
        val out = ArrayList<Album>()
        out.add(Album("최근 항목", all.size, all.sumOf { it.size }, all.firstOrNull(), all, smart = true).withAlias())
        out.add(Album("즐겨찾기", favs.size, favs.sumOf { it.size }, favs.firstOrNull(), favs, smart = true).withAlias())
        out.add(Album("스크린샷", shots.size, shots.sumOf { it.size }, shots.firstOrNull(), shots, smart = true).withAlias())
        out.add(Album("동영상", vids.size, vids.sumOf { it.size }, vids.firstOrNull(), vids, smart = true).withAlias())
        out.add(
            Album("휴지통", trashPhotos.size, trashPhotos.sumOf { it.size }, trashPhotos.firstOrNull(), trashPhotos, smart = true, isTrash = true).withAlias()
        )
        return out
    }

    /** 앨범 이름을 바꾼 경우 표시 이름을 입힌다. */
    private fun Album.withAlias(): Album {
        if (smart) return this
        val alias = prefs.albumAlias(title) ?: return this
        return copy(displayTitle = alias)
    }

    /** 폰 폴더 앨범(숨긴 앨범 제외) — 정렬 기준을 따른다. */
    private fun folderAlbums(): List<Album> {
        val all = visibleMedia()
        val groups = prefs.albumGroups()
        val hidden = prefs.hiddenAlbums()
        val out = ArrayList<Album>()
        for ((name, count, bytes) in repo.folders(all)) {
            if (name in hidden) continue
            val inFolder = all.filter { it.bucket == name }.sortedByDescending { it.time }
            val groupName = AlbumGroups.groupOf(groups, name)?.name
            out.add(
                Album(
                    name, count, bytes, inFolder.firstOrNull(), inFolder,
                    groupName = groupName, hidden = false
                ).withAlias()
            )
        }
        val sorted = when (albumOrder) {
            AlbumOrder.NAME -> out.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.cardName })
            AlbumOrder.COUNT -> out.sortedByDescending { it.count }
            AlbumOrder.RECENT -> out.sortedByDescending { it.photos.firstOrNull()?.time ?: 0L }
        }
        return sorted
    }

    /** 그룹 한 칸 — 묶인 앨범의 사진을 모두 합쳐 보여 준다. */
    private fun groupAlbum(g: AlbumGroup, albums: List<Album>): Album {
        val members = g.albums.mapNotNull { key -> albums.firstOrNull { it.title == key || it.key == key } }
        val photos = members.flatMap { it.photos }.sortedByDescending { it.time }
        return Album(
            title = g.name,
            count = photos.size,
            bytes = photos.sumOf { it.size },
            thumb = photos.firstOrNull() ?: members.firstOrNull()?.thumb,
            photos = photos,
            groupName = g.name,
            memberCount = g.albums.size
        )
    }

    /** 스마트 앨범 카드 — 큰 둥근 타일. (사진 탭의 히어로/앨범 탭 공통) */
    private fun smartAlbumCard(a: Album): View {
        val w = dp(122)
        val h = dp(104)
        val card = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(w, h).apply {
                setMargins(dp(4), 0, dp(4), dp(6))
            }
            background = roundedBackground(Palette.SURFACE, dp(16), Palette.alpha(Color.WHITE, 0.05f))
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
            isClickable = true
            contentDescription = "스마트 앨범 ${a.title} ${a.count}개"
            setOnClickListener { openAlbum(a) }
        }
        val thumb = a.thumb
        if (thumb != null) {
            val iv = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                scaleType = ImageView.ScaleType.CENTER_CROP
                alpha = 0.55f
            }
            card.addView(iv)
            thumbs.load(thumb, w) { bmp -> if (bmp != null) iv.setImageBitmap(bmp) }
        } else {
            card.addView(ImageView(this).apply {
                setImageResource(
                    when (a.title) {
                        "동영상" -> R.drawable.ic_video
                        "즐겨찾기" -> R.drawable.ic_heart
                        "스크린샷" -> R.drawable.ic_photo
                        "휴지통" -> R.drawable.ic_trash
                        else -> R.drawable.ic_albums
                    }
                )
                setColorFilter(Palette.SUB_2)
                layoutParams = FrameLayout.LayoutParams(dp(30), dp(30)).apply {
                    gravity = Gravity.TOP or Gravity.END
                    topMargin = dp(12)
                    rightMargin = dp(12)
                }
            })
        }
        card.addView(View(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            background = bottomFade(topColor = Color.parseColor("#33000000"))
        })
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(10), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.BOTTOM }
        }
        col.addView(Ui.text(this, a.title, 15f, Palette.TEXT, bold = true, maxLines = 1, ellipsizeEnd = true))
        col.addView(Ui.text(this, "${a.count}개", 12f, Palette.SUB))
        card.addView(col)
        Ui.pressable(card)
        return card
    }

    /** 앨범(폴더·스마트·그룹) 카드 — 3열 정사각 둥근 카드. */
    private fun albumCard(a: Album, size: Int): FrameLayout {
        val selected = selectedAlbums.contains(a.key)
        val card = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                setMargins(dp(3), dp(3), dp(3), dp(3))
            }
            background = roundedBackground(Palette.SURFACE_2, dp(16))
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
            isClickable = true
            contentDescription = "앨범 ${a.parts.display} ${a.count}개"
            setOnClickListener {
                if (albumSelMode) toggleAlbumSelection(a) else openAlbum(a)
            }
            setOnLongClickListener {
                if (!albumSelMode) enterAlbumSelection(a)
                else toggleAlbumSelection(a)
                true
            }
        }
        card.addView(View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Palette.SURFACE_2)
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
                setImageResource(if (a.groupName != null) R.drawable.ic_group else R.drawable.ic_folder)
                setColorFilter(Palette.SUB_2)
            })
        }

        card.addView(View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            background = bottomFade()
        })

        // 연도 배지 — 폴더 이름 뒤에 있던 연도를 앞쪽(위)에 보여 준다.
        val year = a.parts.year
        if (year != null && !albumSelMode) {
            card.addView(TextView(this).apply {
                text = year
                textSize = 12f
                setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD)
                maxLines = 1
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(3), dp(8), dp(3))
                background = roundedBackground(Color.parseColor("#99000000"), dp(10), Color.parseColor("#33FFFFFF"))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    setMargins(dp(8), dp(8), dp(8), 0)
                }
            })
        }

        // 카메라·SD 카드 배지(오른쪽 위)
        albumBadgeIcon(a)?.let { res ->
            card.addView(ImageView(this).apply {
                setImageResource(res)
                setColorFilter(Color.WHITE)
                setBackgroundColor(Color.parseColor("#66000000"))
                setPadding(dp(5), dp(5), dp(5), dp(5))
                layoutParams = FrameLayout.LayoutParams(dp(26), dp(26)).apply {
                    gravity = Gravity.TOP or Gravity.END
                    setMargins(dp(6), dp(6), dp(6), 0)
                }
                contentDescription = if (res == R.drawable.ic_camera) "카메라 앨범" else "SD 카드 앨범"
            })
        }

        // 그룹 표시
        if (a.groupName != null && !albumSelMode) {
            card.addView(TextView(this).apply {
                text = "그룹"
                textSize = 11f
                setTextColor(Color.WHITE)
                setPadding(dp(7), dp(3), dp(7), dp(3))
                background = roundedBackground(Color.parseColor("#99000000"), dp(9))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.END
                    setMargins(dp(6), dp(36), dp(6), 0)
                }
            })
        }

        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(9))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.BOTTOM }
        }
        texts.addView(Ui.text(this, a.cardName, 15f, Palette.TEXT, bold = true, maxLines = 2, ellipsizeEnd = true).apply {
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        })
        texts.addView(Ui.text(
            this,
            if (a.groupName != null && a.memberCount > 0) "앨범 ${a.memberCount}개 · ${a.count}개" else "${a.count}개",
            12f, Palette.SUB
        ).apply { setShadowLayer(4f, 0f, 1f, Color.BLACK) })
        card.addView(texts)

        if (albumSelMode) {
            val circle = SamsungUi.selectCircle(this, 28, selected)
            card.addView(circle, FrameLayout.LayoutParams(dp(28), dp(28)).apply {
                gravity = Gravity.TOP or Gravity.START
                setMargins(dp(8), dp(8), 0, 0)
            })
        }
        Ui.pressable(card)
        return card
    }

    /** 카메라·SD 카드 배지 아이콘(없으면 null). */
    private fun albumBadgeIcon(a: Album): Int? {
        if (a.groupName != null) return null
        val name = a.title
        val camera = name.contains("카메라") || name.contains("Camera", true) || name.contains("DCIM", true)
        if (camera) return R.drawable.ic_camera
        val sd = name.contains("SD", true) || name.contains("지미정리") || a.photos.any { it.relPath.contains("지미정리") }
        if (sd) return R.drawable.ic_sdcard
        return null
    }

    private fun openAlbum(a: Album) {
        if (a.isTrash) {
            trashScreen = true
            albumDetail = null
            rebuildScreen()
        } else if (a.groupName != null) {
            val g = prefs.albumGroups().firstOrNull { it.name == a.groupName }
            if (g != null) {
                groupView = g
                albumDetail = null
                rebuildScreen()
            } else {
                albumDetail = a
                rebuildScreen()
            }
        } else {
            albumDetail = a
            rebuildScreen()
        }
    }

    /** 그룹 안 — 묶인 앨범들을 카드로. 누르면 그 앨범을 연다. */
    private fun showGroupDetail(group: AlbumGroup) {
        content.removeAllViews()
        adapter = null
        screenPhotos = emptyList()
        val all = smartAlbums() + folderAlbums()
        val members = group.albums.mapNotNull { key -> all.firstOrNull { it.title == key || it.key == key } }
        val photos = members.flatMap { it.photos }
        setHeader(group.name, "앨범 ${members.size}개 · ${photos.size}개")
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { setBackgroundColor(Palette.BG) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(24))
        }
        scroll.addView(box)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        content.addView(root, matchParent())

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(12), dp(4))
        }
        head.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(Palette.TEXT)
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = "앨범 목록으로"
            setOnClickListener {
                groupView = null
                rebuildScreen()
            }
        })
        head.addView(Ui.text(this, "앨범 ${members.size}개 · ${photos.size}개", 14f, Palette.SUB_2, maxLines = 1),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_more)
            setColorFilter(Palette.TEXT)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            contentDescription = "그룹 더보기"
            setOnClickListener { showGroupMenu(group) }
        })
        box.addView(head)

        if (members.isEmpty()) {
            box.addView(emptyView("이 그룹에 앨범이 없습니다"))
            return
        }
        val grid = LinearLayout(this).apply {
            id = R.id.albumGrid
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(2), dp(6), dp(4))
        }
        val size = albumCellPx()
        for (row in members.chunked(3)) {
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (m in row) line.addView(albumCard(m.copy(displayTitle = m.displayTitle), size))
            for (i in row.size until 3) {
                line.addView(View(this), LinearLayout.LayoutParams(size, size).apply {
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                })
            }
            grid.addView(line)
        }
        box.addView(grid)
    }

    /** 그룹 이름 바꾸기·해제. */
    private fun showGroupMenu(group: AlbumGroup) {
        val sheet = SlideUpSheet(this)
        sheet.title(group.name)
            .subtitle("묶인 앨범 ${group.albums.size}개 · ${group.albums.joinToString(", ") { AlbumTitle.parse(it.removePrefix("smart:")).name.ifBlank { it }} }")
            .row(R.drawable.ic_edit, "그룹 이름 바꾸기") { renameGroup(group) }
            .row(R.drawable.ic_group, "앨범 그룹에서 빼기") { removeFromGroup(group) }
            .row(R.drawable.ic_expand, "그룹 풀기", "앨범은 그대로 남습니다", Palette.DANGER) {
                prefs.saveAlbumGroups(AlbumGroups.remove(prefs.albumGroups(), group.name))
                groupView = null
                toast("그룹을 풀었습니다")
                rebuildScreen()
            }
        sheet.show()
    }

    private fun renameGroup(group: AlbumGroup) {
        val input = EditText(this).apply {
            setText(group.name)
            setSelection(text.length)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
        }
        AlertDialog.Builder(this)
            .setTitle("그룹 이름 바꾸기")
            .setView(input)
            .setPositiveButton("바꾸기") { _, _ ->
                val name = AlbumGroups.cleanName(input.text.toString(), group.name)
                prefs.saveAlbumGroups(AlbumGroups.rename(prefs.albumGroups(), group.name, name))
                groupView = prefs.albumGroups().firstOrNull { it.name == name } ?: groupView
                toast("그룹 이름을 '${name}'로 바꿨습니다")
                rebuildScreen()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun removeFromGroup(group: AlbumGroup) {
        val labels = group.albums.map { key ->
            AlbumTitle.parse(key.removePrefix("smart:")).name.ifBlank { key.removePrefix("smart:") }
        }.toTypedArray()
        val checked = BooleanArray(labels.size)
        AlertDialog.Builder(this)
            .setTitle("그룹에서 뺄 앨범")
            .setMultiChoiceItems(labels, checked) { _, which, on -> checked[which] = on }
            .setPositiveButton("빼기") { _, _ ->
                val picked = group.albums.filterIndexed { i, _ -> checked[i] }
                if (picked.isEmpty()) return@setPositiveButton
                val left = AlbumGroups.removeFrom(prefs.albumGroups(), group.name, picked)
                prefs.saveAlbumGroups(left)
                groupView = left.firstOrNull { it.name == group.name }
                toast("${picked.size}개 앨범을 그룹에서 뺐습니다")
                rebuildScreen()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    /** 앨범 카드를 눌렀을 때 — 그 앨범 사진만 보여 준다. 뒤로가기로 앨범 목록에 돌아온다. */
    private fun showAlbumDetail(stored: Album) {
        // 사진 목록이 바뀌었으면(삭제·정리 후) 앨범 내용을 다시 계산한다.
        val a = when {
            stored.groupName != null -> {
                val g = prefs.albumGroups().firstOrNull { it.name == stored.groupName }
                if (g != null) groupAlbum(g, smartAlbums() + folderAlbums()) else stored
            }
            else -> (smartAlbums() + folderAlbums()).firstOrNull { it.title == stored.title && it.isTrash == stored.isTrash }
                ?: stored
        }
        albumDetail = a
        content.removeAllViews()
        adapter = null
        heroView = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        content.addView(root, matchParent())
        setHeader(a.parts.display.ifBlank { a.title }, "${a.photos.size}개 · ${TextUtil.formatBytes(a.bytes)}")

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(16), dp(4))
        }
        head.addView(ImageView(this).apply {
            id = R.id.albumBack
            setImageResource(R.drawable.ic_back)
            setColorFilter(Palette.TEXT)
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = "앨범 목록으로"
            setOnClickListener {
                albumDetail = null
                trashScreen = false
                rebuildScreen()
            }
        })
        head.addView(Ui.text(this, "${a.photos.size}개", 14f, Palette.SUB_2, maxLines = 1), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(head)

        val list = photoOrder.apply(a.photos)
        screenPhotos = list
        if (list.isEmpty()) {
            root.addView(emptyView("이 앨범에는 사진이 없습니다"))
            return
        }
        val grid = buildGrid(list)
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        restoreGridScroll(grid, gridScreenKey() ?: "album:" + a.key)
        Ui.riseIn(grid)
    }

    // ---------------------------------------------------------------- v2.2.0 앨범 선택
    /** 앨범 선택 모드 시작. [first] 가 있으면 그 앨범만 골라 둔 채로. */
    private fun enterAlbumSelection(first: Album?) {
        albumSelMode = true
        selectedAlbums.clear()
        if (first != null) selectedAlbums.add(first.key)
        hideSelectionBar()
        rebuildScreen()
        updateAlbumSelectionUi()
    }

    private fun exitAlbumSelection() {
        albumSelMode = false
        selectedAlbums.clear()
        selTopRow.visibility = View.GONE
        selectionBar.visibility = View.GONE
        rebuildScreen()
        status("앨범 선택을 마쳤습니다")
        flushPendingMediaRefresh()
    }

    private fun toggleAlbumSelection(a: Album) {
        if (!selectedAlbums.add(a.key)) selectedAlbums.remove(a.key)
        rebuildScreen()
        updateAlbumSelectionUi()
    }

    private fun toggleSelectAllAlbums() {
        val all = currentAlbumCards()
        val keys = all.map { it.key }
        if (keys.isNotEmpty() && keys.all { selectedAlbums.contains(it) }) {
            selectedAlbums.clear()
            status("앨범 선택을 모두 해제했습니다")
        } else {
            selectedAlbums.clear()
            selectedAlbums.addAll(keys)
            toast("앨범 ${keys.size}개를 모두 선택했습니다")
        }
        rebuildScreen()
        updateAlbumSelectionUi()
    }

    /** 지금 앨범 탭에 보이는 앨범 카드들. */
    private fun currentAlbumCards(): List<Album> {
        val groups = prefs.albumGroups()
        val all = ArrayList<Album>()
        for (g in groups) all.add(groupAlbum(g, smartAlbums() + folderAlbums()))
        val smart = smartAlbums()
        val folders = folderAlbums()
        all.addAll(smart)
        all.addAll(folders)
        return if (showAllAlbums) all else all.take(MAJOR_ALBUM_LIMIT)
    }

    private fun selectedAlbumObjects(): List<Album> =
        currentAlbumCards().filter { selectedAlbums.contains(it.key) }

    /** 앨범 선택 모드의 상단 캡슐·하단 알약 바를 갱신한다. */
    private fun updateAlbumSelectionUi() {
        if (!albumSelMode) {
            selTopRow.visibility = View.GONE
            albumSelBar?.visibility = View.GONE
            return
        }
        val count = selectedAlbums.size
        showSelectionCapsule(count, false, albumMode = true)
        selCountText.text = "${count}개 선택됨"
        selAllButton.text = if (count > 0 && count == currentAlbumCards().size) "전체 해제" else "전체"
        albumSelBar?.visibility = View.VISIBLE
        status("앨범 ${count}개 선택됨 — 아래에서 할 일을 고르세요")
    }

    /** 앨범 선택 모드 하단 알약 바(삼성 갤러리: 그룹 생성·이동·공유·삭제·더보기). */
    private fun attachAlbumSelectionBar() {
        val bar = SamsungUi.floatingBar(
            this,
            listOf(
                BarAction("그룹 생성", R.drawable.ic_group) { createAlbumGroup() },
                BarAction("이동", R.drawable.ic_move) { moveAlbumsToGroup() },
                BarAction("공유", R.drawable.ic_share) { shareSelectedAlbums() },
                BarAction("삭제", R.drawable.ic_trash) { deleteSelectedAlbums() },
                BarAction("더보기", R.drawable.ic_more) { albumMoreMenu() }
            )
        )
        bar.id = R.id.albumSelBar
        albumSelBar = bar
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM
            setMargins(dp(22), 0, dp(22), dp(10))
        }
        content.addView(bar, lp)
        updateAlbumSelectionUi()
    }

    private fun requireAlbumSelection(): List<Album> {
        val sel = selectedAlbumObjects()
        if (sel.isEmpty()) {
            toast("앨범을 먼저 골라 주세요")
        }
        return sel
    }

    /** 선택한 앨범을 새 그룹으로 묶는다. */
    private fun createAlbumGroup() {
        val sel = requireAlbumSelection()
        if (sel.isEmpty()) return
        val input = EditText(this).apply {
            hint = "예: 가족 여행"
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            setText("그룹 ${prefs.albumGroups().size + 1}")
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("그룹 생성 (앨범 ${sel.size}개)")
            .setMessage("고른 앨범을 하나의 그룹으로 묶습니다. 폴더와 사진은 그대로 있습니다.")
            .setView(input)
            .setPositiveButton("만들기") { _, _ ->
                val name = AlbumGroups.cleanName(input.text.toString(), "그룹 ${prefs.albumGroups().size + 1}")
                prefs.saveAlbumGroups(AlbumGroups.create(prefs.albumGroups(), name, sel.map { it.key }))
                toast("'$name' 그룹을 만들었습니다 (앨범 ${sel.size}개)")
                exitAlbumSelection()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    /** 선택한 앨범을 기존 그룹으로 옮긴다(그룹이 없으면 만든다). */
    private fun moveAlbumsToGroup() {
        val sel = requireAlbumSelection()
        if (sel.isEmpty()) return
        val groups = prefs.albumGroups()
        val labels = ArrayList<String>()
        for (g in groups) labels.add("${g.name} (앨범 ${g.albums.size}개)")
        labels.add("＋ 새 그룹 만들기")
        AlertDialog.Builder(this)
            .setTitle("어느 그룹으로 옮길까요?")
            .setItems(labels.toTypedArray()) { _, which ->
                if (which >= groups.size) {
                    createAlbumGroup()
                    return@setItems
                }
                val target = groups[which].name
                prefs.saveAlbumGroups(AlbumGroups.addTo(prefs.albumGroups(), target, sel.map { it.key }))
                toast("'$target' 그룹으로 앨범 ${sel.size}개를 옮겼습니다")
                exitAlbumSelection()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun shareSelectedAlbums() {
        val sel = requireAlbumSelection()
        if (sel.isEmpty()) return
        val photos = sel.flatMap { it.photos }.distinctBy { it.id }
        if (photos.isEmpty()) {
            toast("공유할 사진이 없습니다")
            return
        }
        if (photos.size > 300) {
            AlertDialog.Builder(this)
                .setTitle("사진이 ${photos.size}개입니다")
                .setMessage("한 번에 많이 보내면 공유가 오래 걸리거나 실패할 수 있습니다.\n계속할까요?")
                .setPositiveButton("공유") { _, _ -> sharePhotos(photos, "앨범 공유") }
                .setNegativeButton("취소", null)
                .show()
            return
        }
        sharePhotos(photos, "앨범 공유")
    }

    /** 선택한 앨범 삭제 — 폴더 앨범은 사진을 휴지통으로, 그룹은 그룹만 푼다. */
    private fun deleteSelectedAlbums() {
        val sel = requireAlbumSelection()
        if (sel.isEmpty()) return
        val smartOnes = sel.filter { it.smart }
        val groupOnes = sel.filter { it.groupName != null && !it.smart }
        val folderOnes = sel.filter { !it.smart && it.groupName == null }
        val photos = folderOnes.flatMap { it.photos }
        val msg = buildString {
            if (folderOnes.isNotEmpty()) append("폴더 앨범 ${folderOnes.size}개의 사진 ${photos.size}개를 휴지통으로 옮깁니다(30일 복원 가능).\n")
            if (groupOnes.isNotEmpty()) append("그룹 ${groupOnes.size}개는 그룹만 풀립니다(앨범은 그대로).\n")
            if (smartOnes.isNotEmpty()) append("스마트 앨범 ${smartOnes.size}개는 삭제할 수 없어 건너뜁니다.\n")
        }
        if (photos.isEmpty() && groupOnes.isEmpty()) {
            toast("삭제할 앨범이 없습니다")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("앨범 ${sel.size}개를 지울까요?")
            .setMessage(msg.trim())
            .setPositiveButton("지우기") { _, _ ->
                if (groupOnes.isNotEmpty()) {
                    var groups = prefs.albumGroups()
                    for (g in groupOnes) groups = AlbumGroups.remove(groups, g.groupName ?: "")
                    prefs.saveAlbumGroups(groups)
                }
                exitAlbumSelection()
                if (photos.isNotEmpty()) {
                    moveToTrash(photos)
                    status("앨범 ${folderOnes.size}개의 사진 ${photos.size}개를 휴지통으로 옮겼습니다")
                }
                rebuildScreen()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    /** 선택한 앨범으로 할 일 — 이름 바꾸기·숨기기·그룹 해제·정렬·숨긴 앨범 관리. */
    private fun albumMoreMenu() {
        val sel = requireAlbumSelection()
        if (sel.isEmpty()) return
        val single = sel.singleOrNull()
        val sheet = SlideUpSheet(this)
        sheet.title("앨범 ${sel.size}개")
            .subtitle(sel.joinToString(", ") { it.cardName })
        if (single != null && single.groupName != null) {
            sheet.row(R.drawable.ic_edit, "그룹 이름 바꾸기", single.groupName) {
                val g = prefs.albumGroups().firstOrNull { it.name == single.groupName }
                if (g != null) renameGroup(g)
            }
            sheet.row(R.drawable.ic_expand, "그룹 풀기", "앨범은 그대로 남습니다") {
                prefs.saveAlbumGroups(AlbumGroups.remove(prefs.albumGroups(), single.groupName ?: ""))
                toast("그룹을 풀었습니다")
                exitAlbumSelection()
            }
        }
        if (single != null && !single.smart) {
            sheet.row(R.drawable.ic_edit, "이름 바꾸기", "앱에서 보이는 이름 · 폴더 이름은 그대로") {
                renameAlbum(single)
            }
            sheet.row(R.drawable.ic_eye_off, "앨범 숨기기", "앨범 탭에서 감춥니다", Palette.WARN) {
                prefs.setAlbumHidden(single.title, true)
                toast("'${single.cardName}' 앨범을 숨겼습니다")
                exitAlbumSelection()
            }
        }
        if (single != null && single.groupName != null) {
            val g = prefs.albumGroups().firstOrNull { it.name == single.groupName }
            if (g != null) {
                sheet.row(R.drawable.ic_group, "그룹에서 빼기", g.name) { removeFromGroup(g) }
            }
        }
        val toHide = sel.filter { !it.smart }
        if (toHide.size > 1) {
            sheet.row(R.drawable.ic_eye_off, "앨범 ${toHide.size}개 숨기기", "앨범 탭에서 감춥니다") {
                for (a in toHide) prefs.setAlbumHidden(a.title, true)
                toast("앨범 ${toHide.size}개를 숨겼습니다")
                exitAlbumSelection()
            }
        }
        sheet.row(R.drawable.ic_sort, "앨범 정렬", "지금: ${albumOrder.label}") { showAlbumOrderDialog() }
        sheet.row(R.drawable.ic_eye, "숨긴 앨범 관리", "숨긴 앨범 ${prefs.hiddenAlbumNames().size}개") {
            showHiddenAlbums()
        }
        sheet.row(R.drawable.ic_info, "앨범 정보", "${sel.size}개 · 사진 ${sel.sumOf { it.count }}개 · ${TextUtil.formatBytes(sel.sumOf { it.bytes })}")
        sheet.show()
    }

    /** 앨범 표시 이름 바꾸기 — 실제 폴더 이름은 건드리지 않는다(사진 경로 안전). */
    private fun renameAlbum(a: Album) {
        val input = EditText(this).apply {
            setText(a.cardName)
            setSelection(text.length)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
        }
        AlertDialog.Builder(this)
            .setTitle("앨범 이름 바꾸기")
            .setMessage("앱에서 보이는 이름만 바뀝니다. 폰의 폴더 이름은 그대로 두어 사진 경로가 깨지지 않습니다.")
            .setView(input)
            .setPositiveButton("바꾸기") { _, _ ->
                val name = RenameRules.albumName(input.text.toString())
                prefs.setAlbumAlias(a.title, if (name == a.title) null else name)
                toast("앨범 이름을 '${name}'로 바꿨습니다")
                exitAlbumSelection()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    /** 숨긴 앨범 관리 — 다시 보이기. */
    private fun showHiddenAlbums() {
        val hidden = prefs.hiddenAlbumNames()
        if (hidden.isEmpty()) {
            toast("숨긴 앨범이 없습니다")
            return
        }
        val checked = BooleanArray(hidden.size)
        AlertDialog.Builder(this)
            .setTitle("숨긴 앨범 ${hidden.size}개")
            .setMultiChoiceItems(hidden.toTypedArray(), checked) { _, which, on -> checked[which] = on }
            .setPositiveButton("다시 보이기") { _, _ ->
                var n = 0
                for (i in hidden.indices) {
                    if (checked[i]) {
                        prefs.setAlbumHidden(hidden[i], false)
                        n++
                    }
                }
                toast(if (n > 0) "앨범 ${n}개를 다시 보이게 했습니다" else "고른 앨범이 없습니다")
                rebuildScreen()
            }
            .setNegativeButton("닫기", null)
            .show()
    }

    private fun showAlbumOrderDialog() {
        val orders = AlbumOrder.values()
        AlertDialog.Builder(this)
            .setTitle("앨범 정렬")
            .setItems(orders.map { it.label }.toTypedArray()) { _, which ->
                albumOrder = orders[which]
                prefs.albumOrder = albumOrder
                rebuildScreen()
                toast("앨범을 ${albumOrder.label}으로 정렬합니다")
            }
            .show()
    }

    // ---------------------------------------------------------------- 휴지통
    /**
     * 휴지통 화면 — v2.2.2 부터 폰 공용 휴지통(안드로이드 11+)을 그대로 보여 준다.
     *
     * 예전(v2.2.1 이하)에는 앱 안 목록에서만 감춰 삼성 갤러리에는 사진이 그대로 남았다.
     * 이제 지운 사진은 폰의 공용 휴지통(삼성 갤러리 휴지통과 같은 곳)으로 가서 두 앱에서 한 번에 빠지고,
     * 여기서 복원하면 두 앱에 모두 돌아온다. 영구 삭제는 폰에서 지운다.
     * 안드로이드 10 이하는 예전처럼 앱 안 휴지통(TrashLog)을 쓴다.
     */
    private fun showTrashScreen() {
        content.removeAllViews()
        adapter = null
        heroView = null
        val system = SystemTrash.canUse()
        setHeader("휴지통", TrashPolicy.subtitle(system))
        val list = trashPhotos()
        screenPhotos = list
        setSelectionActionsForTrash(true)
        val legacyIds = prefs.trashIds()
        val legacyHere = list.filter { it.id in legacyIds }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        content.addView(root, matchParent())

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(16), dp(4))
        }
        head.addView(ImageView(this).apply {
            id = R.id.albumBack
            setImageResource(R.drawable.ic_back)
            setColorFilter(Palette.TEXT)
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = "앨범 목록으로"
            setOnClickListener {
                trashScreen = false
                setSelectionActionsForTrash(false)
                rebuildScreen()
            }
        })
        head.addView(Ui.text(this, "${list.size}개 · ${TextUtil.formatBytes(list.sumOf { it.size })}", 14f, Palette.SUB_2, maxLines = 1),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(Ui.text(this, "비우기", 14f, Palette.DANGER).apply {
            setPadding(dp(10), dp(8), dp(6), dp(8))
            isClickable = true
            setOnClickListener {
                if (list.isEmpty()) toast("휴지통이 비어 있습니다")
                else confirmPermanentDelete(list)
            }
        })
        root.addView(head)

        if (list.isEmpty()) {
            root.addView(emptyView("휴지통이 비어 있습니다"))
            return
        }

        val now = System.currentTimeMillis()
        val info = StringBuilder(TrashPolicy.screenInfo(system))
        val soonest = if (system) list.filter { it.expiresAt > 0 }.minByOrNull { it.expiresAt } else null
        if (soonest != null) {
            info.append("\n가장 빨리 사라지는 사진: ")
            info.append(TrashPolicy.daysLeft(soonest.expiresAt, now))
            info.append("일 뒤 폰이 자동으로 지웁니다")
        }
        if (!system) {
            val entries = prefs.trashEntries()
            val expired = TrashLog.expired(entries, now)
            val oldest = entries.minByOrNull { it.deletedAt }
            if (expired.isNotEmpty()) info.append("\n보관 기간이 지난 사진 ${expired.size}개가 있습니다.")
            oldest?.let { info.append("\n가장 오래된 사진: ").append(TrashLog.statusLine(it, now)) }
        }
        if (system && legacyHere.isNotEmpty()) {
            info.append("\n").append(TrashPolicy.legacyNotice(legacyHere.size))
        }
        root.addView(Ui.text(this, info.toString(), 13f, Palette.SUB).apply {
            setPadding(dp(18), dp(2), dp(18), dp(6))
            Ui.lineSpacing(this, 2f)
        })
        if (system && legacyHere.isNotEmpty()) {
            root.addView(Ui.text(this, TrashPolicy.legacyMigrateLabel(legacyHere.size), 14f, Palette.ACCENT, bold = true).apply {
                setPadding(dp(18), dp(2), dp(18), dp(10))
                isClickable = true
                setOnClickListener { migrateLegacyToSystem(legacyHere) }
            })
        }

        val grid = buildGrid(list)
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        restoreGridScroll(grid, "trash")

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(8), dp(8), dp(10))
            background = roundedBackground(Palette.SURFACE, dp(18))
        }
        bar.addView(actionButton("복원", Palette.OK) {
            val sel = selectedPhotos().ifEmpty { list }
            restoreFromTrash(sel)
        }, weightWithMargin())
        bar.addView(actionButton("영구 삭제", Palette.DANGER) {
            val sel = selectedPhotos().ifEmpty { list }
            confirmPermanentDelete(sel)
        }, weightWithMargin())
        bar.addView(actionButton("비우기", Palette.WARN) {
            confirmPermanentDelete(list)
        }, weightWithMargin())
        root.addView(bar)
    }

    /**
     * 지금 휴지통에 있는 사진 — 폰 공용 휴지통(안드로이드 11+) + 예전 버전 앱 휴지통 기록.
     * 예전 기록은 사용자가 [migrateLegacyToSystem] 으로 옮기거나 복원할 때까지 함께 보여 준다.
     */
    private fun trashPhotos(): List<PhotoInfo> {
        val merged = LinkedHashMap<Long, PhotoInfo>(trashed.size * 2)
        for (p in trashed) merged[p.id] = p
        val legacy = prefs.trashIds()
        if (legacy.isNotEmpty()) {
            for (p in allMedia()) if (p.id in legacy) merged.putIfAbsent(p.id, p)
        }
        return merged.values.sortedByDescending { it.time }
    }

    private fun setSelectionActionsForTrash(on: Boolean) {
        // 휴지통에서는 하단 알약 바(만들기·공유·삭제·더보기)를 감추고 휴지통 전용 바를 쓴다.
        if (on) selectionBar.visibility = View.GONE
    }

    private fun confirmMoveToTrash(list: List<PhotoInfo>) {
        if (list.isEmpty()) return
        val system = SystemTrash.canUse()
        AlertDialog.Builder(this)
            .setTitle(TrashPolicy.moveTitle(list.size))
            .setMessage(TrashPolicy.moveMessage(system))
            .setPositiveButton("휴지통으로") { _, _ -> moveToTrash(list) }
            .setNegativeButton("취소", null)
            .show()
    }

    /**
     * 휴지통으로 옮기기 — 안드로이드 11+ 는 폰 공용 휴지통(지미 갤러리·삼성 갤러리에서 한 번에 빠짐),
     * 그 이하는 예전처럼 앱 안 휴지통.
     */
    private fun moveToTrash(list: List<PhotoInfo>) {
        if (list.isEmpty()) return
        if (!SystemTrash.canUse()) {
            legacyMoveToTrash(list)
            return
        }
        trashQueue = list
        trashQueueMode = TRASH_MODE_TRASH
        trashQueueDone = 0
        trashQueueNote = ""
        nextTrashBatch()
    }

    /** 예전 방식 — 앱 안 목록에서만 감춘다(안드로이드 10 이하). */
    private fun legacyMoveToTrash(list: List<PhotoInfo>) {
        if (list.isEmpty()) return
        val now = System.currentTimeMillis()
        prefs.addToTrash(list.map { TrashLog.from(it, now) })
        hideSelectionBar()
        val msg = TrashPolicy.moveDoneLegacy(list.size)
        toast(msg)
        rebuildScreen()
        status(msg)
    }

    /** 예전 앱 휴지통 기록을 폰 공용 휴지통으로 옮긴다(시스템 확인창 1회). */
    private fun migrateLegacyToSystem(list: List<PhotoInfo>) {
        if (list.isEmpty()) return
        if (!SystemTrash.canUse()) {
            toast("이 기기에서는 공용 휴지통을 쓸 수 없습니다")
            return
        }
        trashQueue = list
        trashQueueMode = TRASH_MODE_TRASH
        trashQueueDone = 0
        trashQueueNote = "예전 앱 휴지통 ${list.size}장을 공용 휴지통으로 옮깁니다"
        nextTrashBatch()
    }

    /** 확인창 한 묶음(800장)을 띄운다. 확인창을 못 열면 예전 방식으로 되돌아간다. */
    private fun nextTrashBatch() {
        val batch = TrashPolicy.chunk(trashQueue).firstOrNull()
        if (batch == null) {
            finishTrashFlow()
            return
        }
        val toTrash = trashQueueMode == TRASH_MODE_TRASH
        val req = if (toTrash) REQ_TRASH else REQ_TRASH_RESTORE
        val opened = SystemTrash.open(this, batch.map { Uri.parse(it.uriString) }, toTrash, req)
        if (opened) return

        val rest = trashQueue
        trashQueue = emptyList()
        trashQueueDone = 0
        val note = trashQueueNote
        trashQueueNote = ""
        if (toTrash) {
            legacyMoveToTrash(rest)
            status("폰 휴지통 확인창을 열지 못해 앱 휴지통으로 옮겼습니다" + if (note.isBlank()) "" else "\n$note")
        } else {
            refreshPhotos(extra = listOfNotNull(note.ifBlank { null }, "복원 확인창을 열지 못했습니다").joinToString("\n"))
        }
    }

    /** 사용자가 공용 휴지통 확인창에서 '허용'을 눌렀을 때. 남은 묶음이 있으면 이어서 띄운다. */
    private fun onTrashBatchApproved() {
        val batch = TrashPolicy.chunk(trashQueue).firstOrNull()
        if (batch == null) {
            finishTrashFlow()
            return
        }
        trashQueue = trashQueue.drop(batch.size)
        trashQueueDone += batch.size
        if (trashQueueMode == TRASH_MODE_TRASH) {
            // 옮긴 사진이 예전 앱 휴지통에도 기록돼 있으면 그 기록은 지운다(같은 사진을 두 번 관리하지 않게).
            prefs.restoreFromTrash(batch.map { it.id })
        }
        if (trashQueue.isNotEmpty()) {
            status("${trashQueueDone}장 처리 중… 남은 ${trashQueue.size}장 확인 중")
            nextTrashBatch()
            return
        }
        finishTrashFlow()
    }

    private fun finishTrashFlow() {
        val mode = trashQueueMode
        val count = trashQueueDone
        val note = trashQueueNote
        trashQueue = emptyList()
        trashQueueDone = 0
        trashQueueNote = ""
        val msg = when {
            count <= 0 -> "처리한 사진이 없습니다"
            mode == TRASH_MODE_RESTORE -> TrashPolicy.restoreDone(count)
            else -> TrashPolicy.moveDone(count)
        }
        hideSelectionBar()
        toast(msg)
        refreshPhotos(extra = listOfNotNull(note.ifBlank { null }, msg).joinToString("\n"))
        status(msg)
    }

    /** 복원 — 공용 휴지통 사진은 시스템 확인창으로, 예전 앱 휴지통 사진은 바로 되돌린다. */
    private fun restoreFromTrash(list: List<PhotoInfo>) {
        if (list.isEmpty()) {
            toast("복원할 사진이 없습니다")
            return
        }
        if (!SystemTrash.canUse()) {
            prefs.restoreFromTrash(list.map { it.id })
            val msg = TrashPolicy.restoreDone(list.size)
            toast(msg)
            hideSelectionBar()
            rebuildScreen()
            status(msg)
            return
        }
        val legacyIds = prefs.trashIds()
        val legacy = list.filter { it.id in legacyIds }
        val shared = list.filterNot { it.id in legacyIds }
        if (legacy.isNotEmpty()) prefs.restoreFromTrash(legacy.map { it.id })
        if (shared.isEmpty()) {
            val msg = TrashPolicy.restoreDone(legacy.size)
            toast(msg)
            hideSelectionBar()
            refreshPhotos(extra = msg)
            return
        }
        trashQueue = shared
        trashQueueMode = TRASH_MODE_RESTORE
        trashQueueDone = 0
        trashQueueNote = if (legacy.isEmpty()) "" else "예전 앱 휴지통 ${legacy.size}장은 바로 복원했습니다"
        nextTrashBatch()
    }

    // ---------------------------------------------------------------- tab 3: 정리
    private sealed class CleanScreen {
        class Dup(val groups: List<DupFinder.DupGroup>) : CleanScreen()
        class Photos(val title: String, val subtitle: String, val list: List<PhotoInfo>) : CleanScreen()
    }

    private fun showCleanupScreen() {
        content.removeAllViews()
        adapter = null
        setHeader("정리", "중복·스크린샷·큰 사진을 한 번에")
        val scroll = ScrollView(this).apply { setBackgroundColor(Palette.BG) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(20))
        }
        scroll.addView(box)
        content.addView(scroll, matchParent())

        box.addView(summaryHero())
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

        val trashedNow = trashPhotos()
        box.addView(card(
            "휴지통",
            if (trashedNow.isEmpty()) "휴지통이 비어 있습니다."
            else "${trashedNow.size}장 · ${TextUtil.formatBytes(trashedNow.sumOf { it.size })} · " +
                (if (SystemTrash.canUse()) "폰 공용 휴지통(30일)" else "30일 보관"),
            listOf(
                "휴지통 열기" to {
                    currentTab = TAB_FOLDERS
                    trashScreen = true
                    rebuildScreen()
                }
            )
        ))

        val tree = prefs.treeUri
        box.addView(card(
            "SD 카드 폴더",
            if (tree == null) "아직 폴더를 고르지 않았습니다. 'SD 카드 고르기'를 한 번만 누르면 됩니다."
            else "지정된 폴더: ${prettyTree(tree)}",
            listOf("SD 카드 고르기" to { chooseSdFolder() })
        ))
        scroll.setOnScrollChangeListener { _, _, _, _, _ ->
            collapseHeader(scroll.scrollY > dp(8))
        }
    }

    /** 정리 탭 맨 위 요약 — 절약할 수 있는 용량을 크게. */
    private fun summaryHero(): LinearLayout {
        val dups = DupFinder.findDuplicates(photos)
        val shots = DupFinder.findScreenshots(photos)
        val waste = dups.sumOf { it.wastedBytes } + shots.sumOf { it.size }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(16))
            background = roundedBackground(Palette.SURFACE, dp(20), Palette.alpha(Palette.ACCENT, 0.35f))
        }
        box.addView(Ui.text(this, "정리하면 비울 수 있는 공간", 13f, Palette.SUB))
        box.addView(Ui.text(this, TextUtil.formatBytes(waste), 30f, Palette.TEXT, bold = true).apply {
            setPadding(0, dp(2), 0, dp(4))
        })
        box.addView(Ui.text(this, "중복 ${dups.size}묶음 · 스크린샷 ${shots.size}장", 13f, Palette.SUB_2))
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.setMargins(0, dp(4), 0, dp(6))
        box.layoutParams = lp
        return box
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
        setHeader("중복 ${groups.size}묶음", "대상 ${removable.size}장 · 약 ${TextUtil.formatBytes(groups.sumOf { it.wastedBytes })}")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        content.addView(root, matchParent())
        root.addView(titleBar("중복 ${groups.size}묶음"))
        root.addView(Ui.text(this, "묶음마다 큰 사진(★ 없는 쪽)을 남기고 나머지를 지웁니다.\n" +
            "지우기 전에 SD 카드로 옮길 수 있습니다.\n대상 ${removable.size}장 · 약 ${TextUtil.formatBytes(groups.sumOf { it.wastedBytes })}", 14f, Palette.SUB).apply {
            setPadding(dp(18), dp(2), dp(18), dp(8))
        })
        val grid = PinchGridView(this)
        val ad = GalleryListAdapter(
            this, thumbs, prefs, cellPx(),
            { p -> onPhotoClick(p) },
            { p -> selectPhoto(p) },
            { v, e -> gridDrag?.onCellTouch(v, e) == true },
            { p -> openViewer(p) }
        )
        ad.columns = columns
        val rows = ArrayList<GalleryListAdapter.Row>()
        for ((i, g) in groups.withIndex()) {
            rows.add(GalleryListAdapter.Row.Header("묶음 ${i + 1}", "${g.photos.size}장 중 ${g.removable.size}장 정리 추천 · ${g.reason}"))
            for (chunk in g.photos.chunked(columns)) rows.add(GalleryListAdapter.Row.PhotoRow(chunk))
        }
        ad.rows = rows
        screenPhotos = ad.flatPhotos
        currentGridKey = null
        attachGrid(grid, ad)
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(6), dp(6), dp(8))
        }
        bar.addView(button("SD 카드로 옮기기") { moveToSd(resultPhotos) { CategoryClassifier.classify(it) } }, weight())
        bar.addView(button("휴지통") { confirmMoveToTrash(resultPhotos) }, weight())
        bar.addView(button("닫기") { closeCleanScreen() }, weight())
        root.addView(bar)
    }

    private fun showPhotoResult(title: String, subtitle: String, list0: List<PhotoInfo>) {
        // 사진을 지운 뒤 다시 그릴 때는 이미 지워진 사진을 빼고 보여 준다.
        val alive = photos.mapTo(HashSet()) { it.id }
        val list = list0.filter { alive.contains(it.id) }
        content.removeAllViews()
        adapter = null
        setHeader("$title", "${list.size}장 · $subtitle")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }
        content.addView(root, matchParent())
        root.addView(titleBar("$title · ${list.size}장"))
        root.addView(Ui.text(this, subtitle, 14f, Palette.SUB).apply {
            setPadding(dp(18), dp(2), dp(18), dp(8))
        })
        screenPhotos = list
        if (list.isEmpty()) {
            root.addView(emptyView("해당 사진이 없습니다"))
            return
        }
        currentGridKey = null
        val grid = buildGrid(list)
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun chosen(): List<PhotoInfo> {
            val sel = list.filter { adapter?.selected?.contains(it.id) == true }
            return if (sel.isEmpty()) list else sel
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(6), dp(6), dp(8))
        }
        bar.addView(button("전체 선택") {
            list.forEach { adapter?.selected?.add(it.id) }
            adapter?.notifyDataSetChanged()
            toast("${list.size}장 선택")
        }, weight())
        bar.addView(button("SD로") { moveToSd(chosen()) { CategoryClassifier.classify(it) } }, weight())
        bar.addView(button("휴지통") { confirmMoveToTrash(chosen()) }, weight())
        bar.addView(button("닫기") { closeCleanScreen() }, weight())
        root.addView(bar)
    }

    // ---------------------------------------------------------------- 즐겨찾기·공유
    private fun toggleFavorite(list: List<PhotoInfo>) {
        if (list.isEmpty()) return
        val allFav = list.all { prefs.isFavorite(it.id) }
        for (p in list) prefs.setFavorite(p.id, !allFav)
        toast(if (allFav) "${list.size}장 즐겨찾기 해제" else "${list.size}장 즐겨찾기")
        rebuildScreen()
    }

    /** 사진·동영상을 다른 앱으로 보낸다(한 장이면 SEND, 여러 장이면 SEND_MULTIPLE). */
    private fun sharePhotos(list: List<PhotoInfo>, title: String) {
        if (list.isEmpty()) {
            toast("보낼 사진이 없습니다")
            return
        }
        val uris = ArrayList<Uri>()
        for (p in list) uris.add(Uri.parse(p.uriString))
        val mime = when {
            list.size == 1 -> list[0].mime.ifBlank { if (list[0].isVideo) "video/*" else "image/*" }
            list.any { it.isVideo } && list.any { !it.isVideo } -> "*/*"
            list.all { it.isVideo } -> "video/*"
            else -> "image/*"
        }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uris[0])
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mime
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri("사진", uris[0]).apply {
            for (i in 1 until uris.size) addItem(ClipData.Item(uris[i]))
        }
        try {
            startActivity(Intent.createChooser(intent, title))
        } catch (e: Exception) {
            toast("공유할 앱을 찾지 못했습니다")
        }
    }

    // ---------------------------------------------------------------- tab 4: 지미
    /**
     * '지미' 탭 — 한 번에 1단계만.
     * 맨 위 카드에 지금 상태에서 할 일 한 가지(필요할 때만 보조 하나)만 크게 보여 준다.
     * 서버 연결·서버 썸네일 정리 같은 설정성 기능은 '설정' 화면에 있다.
     */
    private fun showJimiScreen() {
        content.removeAllViews()
        adapter = null
        jimiBar = null
        jimiCountText = null
        jimiStateText = null
        jimiNoteText = null
        val job0 = jobStore.load()
        setHeader(
            "지미",
            when (job0.status) {
                UploadStatus.IDLE -> "사진 정리를 지미에게 맡겨 보세요"
                UploadStatus.UPLOADING -> "썸네일을 보내는 중"
                UploadStatus.WAITING_JIMI -> "지미가 분류표를 만드는 중"
                UploadStatus.READY -> "정리안이 도착했습니다"
                UploadStatus.APPLYING -> "SD 카드로 정리하는 중"
                UploadStatus.APPLIED -> "SD 카드 정리 완료"
                UploadStatus.FAILED -> "작업이 멈췄습니다 — 이어서 하세요"
            }
        )
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(20))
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

        val important = photos.filter { prefs.isFavorite(it.id) }
        box.addView(if (important.isEmpty()) collapsedDriveRow() else driveCard(important))

        box.addView(card(
            "이렇게 쓰면 됩니다",
            "위 카드의 버튼만 순서대로 누르면 됩니다.\n" +
                "사진 보내기 → (지미가 정리안 작성) → SD 카드에 적용 → 남은 원본 정리\n" +
                "보내기와 적용 모두 앱을 나가거나 화면을 꺼도 계속됩니다. " +
                "SD 카드에 이미 있는 사진은 복사하지 않고 폴더만 옮깁니다.",
            emptyList()
        ))
        scroll.setOnScrollChangeListener { _, _, _, _, _ ->
            collapseHeader(scroll.scrollY > dp(8))
        }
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

    /** 보낼 사진: 화면에서만 사진(동영상 제외) — 지미는 사진만 분류한다. */
    private fun uploadTarget(): List<PhotoInfo> {
        val base = albumDetail?.photos
            ?: if (typeFilter != 0 || searchQuery.isNotBlank()) filtered else photos
        return base.filter { !it.isVideo }
    }

    /**
     * 지미 탭의 메인 카드. 상태마다 '지금 할 일' 한 가지(필요하면 보조 하나)만 보여 준다.
     */
    private fun jimiHeroCard(job: JimiJob): LinearLayout {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(16))
            background = roundedBackground(Palette.SURFACE, dp(20), Palette.alpha(Color.WHITE, 0.06f))
        }

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "지미 정리"
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Palette.TEXT)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(TextView(this).apply {
            text = job.status.label
            textSize = 14f
            setTextColor(statusColor(job.status))
            setPadding(dp(10), dp(4), dp(10), dp(4))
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
            val barLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(16))
            barLp.topMargin = dp(12)
            box.addView(bar, barLp)
            jimiBar = bar

            val count = TextView(this).apply {
                text = UploadProgress.countPercent(job.done, job.total)
                textSize = 27f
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
            setPadding(0, if (showProgress) dp(2) else dp(10), 0, 0)
        }
        box.addView(state)
        jimiStateText = state

        val note = TextView(this).apply {
            text = UploadProgress.statusNote(job.status, job.updatedAt, job.error)
            textSize = 14f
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
        minHeight = dp(60)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.WHITE)
        background = roundedBackground(Palette.ACCENT, dp(16))
        setPadding(dp(10), 0, dp(10), 0)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) }
    }

    /** 보조 버튼 — 있어도 그만인 확인용(어두운 테두리). */
    private fun secondaryAction(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 16f
        isAllCaps = false
        minHeight = dp(48)
        setTextColor(Palette.ACCENT)
        background = roundedBackground(Palette.SURFACE_2, dp(14), Palette.DIVIDER)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) }
    }

    private fun bodyText(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(Palette.SUB)
        setPadding(0, dp(10), 0, 0)
        Ui.lineSpacing(this, 3f)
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

    /** 즐겨찾기(★) 사진이 없을 때는 드라이브 백업 카드를 한 줄로 접어 둔다. */
    private fun collapsedDriveRow(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundedBackground(Palette.SURFACE, dp(18), Palette.DIVIDER)
        }
        row.addView(TextView(this).apply {
            text = "중요 ★ 사진 드라이브 백업 — ★ 표시한 사진이 없습니다"
            textSize = 14f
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
            "드라이브 앱으로 보내기" to { sharePhotos(important, "드라이브로 보내기") }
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
                if (which == 0) sharePhotos(list, "드라이브로 보내기") else jimiQueueDrive(list.filter { !it.isVideo })
            }
            .show()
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
                deleteWithSystem(toDelete, msg, DELETE_MODE_PHOTO)
            } else {
                rebuildScreen()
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
    private fun confirmPermanentDelete(list: List<PhotoInfo>) {
        if (list.isEmpty()) {
            toast("지울 사진이 없습니다")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("${list.size}장을 영구 삭제할까요?")
            .setMessage("휴지통에서 완전히 지웁니다. 되돌릴 수 없습니다.\n확인창에서 '허용'을 누르면 폰에서 지워집니다.")
            .setPositiveButton("영구 삭제") { _, _ ->
                deleteWithSystem(list, "${list.size}장 영구 삭제", DELETE_MODE_TRASH)
            }
            .setNegativeButton("취소", null)
            .show()
    }

    /**
     * SD 카드 복사가 확인된 원본을 지운다.
     * 목록은 복사가 끝난 서비스가 남겨 둔 것이라, 앱을 다시 열었을 때도 이 버튼으로 이어서 정리할 수 있다.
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
                deleteQueueFromTrash = false
                deleteMode = DELETE_MODE_PENDING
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
    private fun deleteWithSystem(list: List<PhotoInfo>, message: String, mode: Int) {
        if (list.isEmpty()) return
        deleteQueue = list
        deleteQueueDeleted = 0
        deleteQueueFromTrash = mode == DELETE_MODE_TRASH
        deleteMode = mode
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
            if (deleteMode != DELETE_MODE_TRASH) jobStore.removePendingDeleteIds(all.map { it.id })
            else prefs.restoreFromTrash(all.map { it.id })
            "$pendingDeleteMsg — ${n}장 완료"
        }
    }

    /** 확인창 한 묶음을 마쳤을 때. 남은 묶음이 있으면 이어서 띄운다. */
    private fun onDeleteBatchApproved() {
        val batch = deleteQueue.take(MAX_DELETE_BATCH)
        deleteQueue = deleteQueue.drop(batch.size)
        deleteQueueDeleted += batch.size
        if (deleteMode != DELETE_MODE_TRASH) jobStore.removePendingDeleteIds(batch.map { it.id })
        else prefs.restoreFromTrash(batch.map { it.id })
        if (deleteQueue.isNotEmpty()) {
            status("${deleteQueueDeleted}장 지움 · 남은 ${deleteQueue.size}장 확인 중…")
            nextDeleteBatch()
            return
        }
        finishDeleteFlow()
    }

    private fun finishDeleteFlow() {
        val mode = deleteMode
        if (mode == DELETE_MODE_PENDING) jobStore.clearPendingDelete()
        val msg = if (deleteQueueDeleted > 0) "$pendingDeleteMsg — ${deleteQueueDeleted}장 완료"
        else pendingDeleteMsg
        deleteQueue = emptyList()
        deleteMode = DELETE_MODE_PHOTO
        status(msg)
        refreshPhotos(extra = msg)
        if (mode == DELETE_MODE_PENDING) showJimiScreen()
        if (mode == DELETE_MODE_TRASH && trashScreen) rebuildScreen()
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
     * 사진 그리드를 화면에 붙이고 드래그 다중 선택을 연결한다.
     * 사진 탭·앨범 상세·정리 결과·휴지통이 모두 같은 방식으로 동작한다.
     */
    private fun attachGrid(grid: PinchGridView, ad: GalleryListAdapter) {
        gridDrag?.cancel()
        adapter = ad
        grid.adapter = ad
        gridDrag = GridDragSelector(
            listView = grid,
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
            selTopRow.visibility = View.GONE
            return
        }
        selTopRow.visibility = View.VISIBLE
        // 휴지통·앨범 선택처럼 자체 바가 있는 화면에서는 알약 바를 감춘다.
        selectionBar.visibility = if (trashScreen || albumSelMode) View.GONE else View.VISIBLE
        selCountText.text = "${sel.size}개 선택됨"
        val all = screenPhotos.isNotEmpty() && screenPhotos.all { sel.contains(it.id) }
        selAllButton.text = if (all) "전체 해제" else "전체"
        status("${sel.size}개 선택됨 — 아래 버튼을 눌러 주세요")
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
            toast("${ids.size}개를 모두 선택했습니다")
        }
    }

    private fun hideSelectionBar() {
        adapter?.clearSelection()
        gridDrag?.let { if (it.dragging) it.cancel() }
        selectionBar.visibility = View.GONE
        if (!albumSelMode) selTopRow.visibility = View.GONE
        flushPendingMediaRefresh()
    }

    /** 선택 중이면 선택만 해제한다(뒤로가기 1단계). */
    private fun clearSelectionIfAny(): Boolean {
        if (albumSelMode) {
            exitAlbumSelection()
            return true
        }
        val ad = adapter ?: return false
        if (ad.selected.isEmpty()) return false
        ad.clearSelection()
        selectionBar.visibility = View.GONE
        selTopRow.visibility = View.GONE
        status("선택을 해제했습니다")
        return true
    }

    // ---------------------------------------------------------------- 뒤로가기
    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() = handleBack()
    }

    /**
     * 안드로이드 표준 뒤로가기(OnBackPressedDispatcher).
     * 선택 해제 → 결과·휴지통 닫기 → 앨범 상세에서 앨범 목록 → 검색 해제 → 필터 해제
     * → 다른 탭에서 사진 탭 → (사진 탭 맨 위에서) 두 번 눌러 종료 순서로 되돌린다.
     */
    private fun handleBack() {
        if (clearSelectionIfAny()) return
        if (trashScreen) {
            trashScreen = false
            setSelectionActionsForTrash(false)
            rebuildScreen()
            return
        }
        if (cleanScreen != null) {
            closeCleanScreen()
            return
        }
        if (groupView != null) {
            groupView = null
            rebuildScreen()
            return
        }
        if (showAllAlbums) {
            showAllAlbums = false
            rebuildScreen()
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
        if (albumFilter != null) {
            albumFilter = null
            rebuildScreen()
            status("앨범 필터를 해제했습니다")
            return
        }
        if (typeFilter != 0) {
            typeFilter = 0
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
        status("이름·폴더·연도·월·'동영상'·'즐겨찾기'로 찾아보세요")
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

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun matchParent() = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
    )

    private fun weight() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    private fun weightWithMargin() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
        setMargins(dp(4), 0, dp(4), 0)
    }

    /** 어두운 바탕의 기본 버튼(파란 글씨 + 얇은 테두리). */
    private fun button(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 15f
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(46)
        setTextColor(Palette.ACCENT)
        background = roundedBackground(Palette.SURFACE_2, dp(14), Palette.DIVIDER, dp(1))
        setPadding(dp(6), 0, dp(6), 0)
        setOnClickListener { onClick() }
    }

    private fun smallButton(text: String, onClick: () -> Unit): Button = button(text, onClick)

    /** 색을 입힌 큰 버튼(휴지통 복원·영구 삭제). */
    private fun actionButton(text: String, color: Int, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 16f
        isAllCaps = false
        minHeight = dp(50)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(color)
        background = roundedBackground(Palette.alpha(color, 0.12f), dp(16), Palette.alpha(color, 0.4f))
        setOnClickListener { onClick() }
    }

    /** 둥근 칩(예전 호환). */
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
        textSize = 20f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Palette.TEXT)
        setBackgroundColor(Palette.BG)
        setPadding(dp(18), dp(6), dp(18), dp(4))
    }

    private fun emptyView(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 16f
        gravity = Gravity.CENTER
        setTextColor(Palette.SUB)
        setPadding(dp(20), dp(40), dp(20), dp(40))
    }

    private fun card(title: String, body: String, buttons: List<Pair<String, () -> Unit>>): LinearLayout {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundedBackground(Palette.SURFACE, dp(18), Palette.alpha(Color.WHITE, 0.05f))
        }
        box.addView(TextView(this).apply {
            text = title
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Palette.TEXT)
        })
        box.addView(TextView(this).apply {
            text = body
            textSize = 14f
            setTextColor(Palette.SUB)
            setPadding(0, dp(6), 0, dp(4))
            Ui.lineSpacing(this, 2f)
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
        wrapLp.setMargins(0, dp(5), 0, dp(5))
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
            textSize = 17f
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
            // v2.2.2 — 폰 공용 휴지통(삼성 갤러리 휴지통과 같은 곳)
            REQ_TRASH, REQ_TRASH_RESTORE -> {
                if (resultCode == RESULT_OK) {
                    onTrashBatchApproved()
                } else {
                    val note = trashQueueNote
                    val done = trashQueueDone
                    trashQueue = emptyList()
                    trashQueueDone = 0
                    trashQueueNote = ""
                    val what = if (requestCode == REQ_TRASH) "휴지통으로 옮기는 것을" else "복원을"
                    val msg = if (done > 0) "${done}개는 이미 처리했고 나머지 ${what} 취소했습니다"
                    else "${what} 취소했습니다 — 사진은 그대로 있습니다"
                    status(listOfNotNull(note.ifBlank { null }, msg).joinToString("\n"))
                    refreshPhotos(extra = msg)
                }
            }
            REQ_PHOTO -> {
                // v2.2.3 — 뷰어를 닫으면 보던 자리로 돌아온다.
                val lastId = data?.getLongExtra(PhotoActivity.EXTRA_LAST_ID, -1L) ?: -1L
                val seen = if (lastId > 0) lastId else lastOpenedPhotoId
                if (resultCode == RESULT_OK) {
                    // 뷰어에서 바꾼 것(즐겨찾기·편집·삭제 등)이 있으면 목록만 다시 읽고, 보던 자리를 지킨다.
                    focusAfterReload = seen
                    refreshPhotos(silent = true)
                } else if (seen > 0 && seen != lastOpenedPhotoId) {
                    // 좌우로 넘겨 다른 사진을 봤다 — 그 사진이 보이는 자리로 따라간다.
                    scrollGridToPhoto(seen)
                }
            }
            REQ_MAKE -> {
                if (resultCode == RESULT_OK) refreshPhotos(extra = "만든 사진을 갤러리에 저장했습니다")
            }
            REQ_WRITE_ALBUM -> {
                val action = pendingWriteAction
                pendingWriteAction = null
                pendingWriteUris = emptyList()
                if (resultCode == RESULT_OK && action != null) {
                    action()
                } else {
                    status("사진을 바꿀 권한을 허용하지 않았습니다 — 파일은 그대로입니다")
                }
            }
        }
    }

    // ---------------------------------------------------------------- v2.2.0 사진 정렬·앨범 거르기
    private fun showOrderDialog() {
        val orders = PhotoOrder.values()
        AlertDialog.Builder(this)
            .setTitle("정렬")
            .setItems(orders.map { it.label }.toTypedArray()) { _, which ->
                photoOrder = orders[which]
                prefs.photoOrder = photoOrder
                rebuildScreen()
                toast(photoOrder.label + "으로 정렬합니다")
            }
            .show()
    }

    private fun showAlbumFilterDialog() {
        val albums = folderAlbums()
        val labels = ArrayList<String>()
        labels.add("모든 앨범")
        for (a in albums) labels.add(a.cardName + " (" + a.count + "개)")
        AlertDialog.Builder(this)
            .setTitle("앨범으로 거르기")
            .setItems(labels.toTypedArray()) { _, which ->
                albumFilter = if (which == 0) null else albums[which - 1].title
                rebuildScreen()
                status(if (albumFilter == null) "모든 앨범" else "앨범 '${labels[which]}'만 보기")
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // ---------------------------------------------------------------- v2.2.0 만들기
    /** 만들기 — 콜라주·GIF 애니메이션·슬라이드쇼. */
    private fun showCreateMenu(list: List<PhotoInfo>) {
        val images = list.filter { !it.isVideo }
        if (images.isEmpty()) {
            toast("사진을 먼저 골라 주세요(동영상은 콜라주·GIF에 쓸 수 없습니다)")
            return
        }
        val sheet = SlideUpSheet(this)
        sheet.title("만들기 (${images.size}개)")
            .subtitle("고른 사진으로 콜라주·GIF 애니메이션·슬라이드쇼를 만듭니다. 결과는 갤러리에 저장됩니다.")
            .row(R.drawable.ic_collage, "콜라주", "최대 9장을 한 장으로 저장") {
                if (images.size > CollageLayout.MAX_PHOTOS) {
                    toast("콜라주는 ${CollageLayout.MAX_PHOTOS}장까지입니다 · 앞의 ${CollageLayout.MAX_PHOTOS}장으로 만듭니다")
                }
                MakeActivity.startCollage(this, images.take(CollageLayout.MAX_PHOTOS).map { it.id }.toLongArray(), MakeActivity.REQ_MAKE)
            }
            .row(R.drawable.ic_gif, "GIF 애니메이션", "최대 30장을 0.5초 간격 움직이는 사진으로") {
                if (images.size > MakeActivity.MAX_GIF_FRAMES) {
                    toast("GIF는 ${MakeActivity.MAX_GIF_FRAMES}장까지입니다 · 앞의 ${MakeActivity.MAX_GIF_FRAMES}장으로 만듭니다")
                }
                MakeActivity.startGif(this, images.take(MakeActivity.MAX_GIF_FRAMES).map { it.id }.toLongArray(), 50, MakeActivity.REQ_MAKE)
            }
            .row(R.drawable.ic_slideshow, "슬라이드쇼", "${images.size}장을 전체 화면으로 3초마다") {
                openSlideshow(images)
            }
        sheet.show()
    }

    private fun openSlideshow(list: List<PhotoInfo>) {
        if (list.isEmpty()) return
        PhotoActivity.startSlideshow(this, list.map { it.id }.toLongArray(), 3000L, REQ_PHOTO)
    }

    // ---------------------------------------------------------------- v2.2.0 사진 더보기
    /** 선택한 사진으로 할 수 있는 모든 일 — 삼성 갤러리의 `더보기`. */
    private fun showPhotoMoreMenu(list: List<PhotoInfo>) {
        if (list.isEmpty()) {
            toast("사진을 먼저 골라 주세요")
            return
        }
        val images = list.filter { !it.isVideo }
        val allFav = list.all { prefs.isFavorite(it.id) }
        val sheet = SlideUpSheet(this)
        sheet.title("더보기 (${list.size}개)")
            .subtitle(if (list.size == 1) list[0].name else "${list.size}개 선택됨 · ${TextUtil.formatBytes(list.sumOf { it.size })}")
            .row(R.drawable.ic_heart, if (allFav) "즐겨찾기 해제" else "즐겨찾기") { toggleFavorite(list) }
            .row(R.drawable.ic_move, "앨범으로 이동", "고른 앨범(폴더)으로 옮깁니다") {
                chooseAlbumDialog("어느 앨범으로 옮길까요?") { album -> moveToAlbum(list, album) }
            }
            .row(R.drawable.ic_copy, "앨범에 복사", "원본은 그대로 두고 사본을 만듭니다") {
                chooseAlbumDialog("어느 앨범에 복사할까요?") { album -> copyToAlbum(list, album) }
            }
            .row(R.drawable.ic_edit, "이름 바꾸기", if (list.size == 1) list[0].name else "${list.size}개 · 번호 붙이기") {
                renamePhotosDialog(list)
            }
            .row(R.drawable.ic_sort, "정렬", "지금: ${photoOrder.label}") { showOrderDialog() }
        if (images.size == 1) {
            sheet.row(R.drawable.ic_wallpaper, "배경화면으로 설정", images[0].name) { setAsWallpaper(images[0]) }
        }
        sheet.row(R.drawable.ic_pdf, "PDF로 저장", "Documents/JimiGallery 에 저장") { savePdf(list) }
            .row(R.drawable.ic_print, "인쇄", "안드로이드 인쇄 창") { printPhotos(list) }
            .row(R.drawable.ic_sdcard, "SD 카드로 정리", "분류 폴더로 옮깁니다") { moveToSd(list) { CategoryClassifier.classify(it) } }
            .row(R.drawable.ic_folder, "드라이브로", "드라이브 앱 공유 또는 지미 백업") { chooseDriveAction(list) }
        if (images.isNotEmpty()) {
            sheet.row(R.drawable.ic_jimi, "지미에게 정리 맡기기", "사진 ${images.size}개") { jimiUpload(images) }
        }
        sheet.row(R.drawable.ic_info, "상세 정보", "${list.size}개 · ${TextUtil.formatBytes(list.sumOf { it.size })}") {
            showSelectionInfo(list)
        }
        sheet.row(R.drawable.ic_trash, "휴지통으로", "30일 동안 복원할 수 있습니다", Palette.DANGER) {
            confirmMoveToTrash(list)
        }
        sheet.show()
    }

    private fun showSelectionInfo(list: List<PhotoInfo>) {
        val images = list.count { !it.isVideo }
        val videos = list.count { it.isVideo }
        val sheet = SlideUpSheet(this)
        sheet.title("선택한 사진 정보")
            .subtitle("${list.size}개 · 이미지 $images · 동영상 $videos")
        sheet.content(Ui.text(
            this,
            "합계 ${TextUtil.formatBytes(list.sumOf { it.size })}\n" +
                "가장 오래된 사진 ${TextUtil.formatDate(list.minOf { it.time }, "yyyy년 M월 d일")}\n" +
                "가장 최근 사진 ${TextUtil.formatDate(list.maxOf { it.time }, "yyyy년 M월 d일")}\n" +
                "앨범 ${list.map { it.bucket }.distinct().joinToString(", ")}",
            14f, Palette.SUB
        ).apply { Ui.lineSpacing(this, 3f) })
        sheet.show()
    }

    /** 앨범(폴더) 고르기 — 없으면 새로 만들기. */
    private fun chooseAlbumDialog(title: String, onPick: (String) -> Unit) {
        val folders = folderAlbums()
        val labels = ArrayList<String>()
        for (a in folders) labels.add(a.cardName + " (" + a.count + "개)")
        labels.add("＋ 새 앨범 만들기")
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(labels.toTypedArray()) { _, which ->
                if (which >= folders.size) newAlbumDialog(onPick) else onPick(folders[which].title)
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun newAlbumDialog(onPick: (String) -> Unit) {
        val input = EditText(this).apply {
            hint = "새 앨범 이름"
            inputType = android.text.InputType.TYPE_CLASS_TEXT
        }
        AlertDialog.Builder(this)
            .setTitle("새 앨범")
            .setMessage("새 폴더(Pictures/이름)를 만들어 그곳에 넣습니다.")
            .setView(input)
            .setPositiveButton("만들기") { _, _ ->
                val name = RenameRules.albumName(input.text.toString())
                onPick(name)
            }
            .setNegativeButton("취소", null)
            .show()
    }

    /** 앨범으로 이동 — 권한이 막히면 안드로이드 확인창을 띄우고 '허용' 뒤 다시 한다. */
    private fun moveToAlbum(list: List<PhotoInfo>, album: String) {
        if (busy) {
            toast("지금 다른 작업 중입니다. 잠시만 기다려 주세요.")
            return
        }
        if (list.isEmpty()) return
        busy = true
        progress.visibility = View.VISIBLE
        status("앨범 '$album'으로 옮기는 중… (${list.size}개)")
        Thread {
            val res = ops.move(list, album)
            runOnUiThread {
                busy = false
                progress.visibility = View.GONE
                if (res.needsPermission) {
                    status("확인창에서 '허용'을 누르면 앨범으로 옮깁니다.")
                    val asked = withWritePermission(res.needPermission) { moveToAlbum(list, album) }
                    if (!asked) status("이 사진을 옮길 권한이 없습니다")
                } else {
                    val msg = "앨범 '$album'으로 ${res.ok}개 옮겼습니다" +
                        (if (res.failed > 0) " · ${res.failed}개 실패" else "")
                    toast(msg)
                    refreshPhotos(extra = msg)
                }
            }
        }.start()
    }

    private fun copyToAlbum(list: List<PhotoInfo>, album: String) {
        runTask("앨범 '$album'에 복사 중… (${list.size}개)", onDone = { msg ->
            refreshPhotos(extra = msg)
        }) {
            val res = ops.copy(list, album)
            "앨범 '$album'에 ${res.ok}개를 복사했습니다" + (if (res.failed > 0) " · ${res.failed}개 실패" else "")
        }
    }

    private fun renamePhotosDialog(list: List<PhotoInfo>) {
        val (base, ext) = RenameRules.split(list[0].name)
        val input = EditText(this).apply {
            setText(base)
            setSelection(text.length)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
        }
        AlertDialog.Builder(this)
            .setTitle(if (list.size == 1) "이름 바꾸기" else "이름 바꾸기 (${list.size}개)")
            .setMessage(
                if (list.size == 1) {
                    if (ext.isNotEmpty()) "확장자($ext)는 그대로 붙습니다." else "확장자는 원래대로 붙습니다."
                } else {
                    "'이름_001'처럼 번호가 붙습니다. 확장자는 그대로입니다."
                }
            )
            .setView(input)
            .setPositiveButton("바꾸기") { _, _ ->
                val baseName = RenameRules.sanitize(input.text.toString()).ifBlank { base }
                applyRename(list, baseName)
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun applyRename(list: List<PhotoInfo>, baseName: String) {
        val names = if (list.size == 1) {
            val ext = RenameRules.split(list[0].name).second
            listOf(RenameRules.withExtension(baseName, ext.ifBlank { ".jpg" }))
        } else {
            RenameRules.batchNames(baseName, list.map { it.name })
        }
        if (busy) {
            toast("지금 다른 작업 중입니다. 잠시만 기다려 주세요.")
            return
        }
        busy = true
        progress.visibility = View.VISIBLE
        status("이름을 바꾸는 중… (${list.size}개)")
        Thread {
            val res = ops.rename(list, names)
            runOnUiThread {
                busy = false
                progress.visibility = View.GONE
                if (res.needsPermission) {
                    status("확인창에서 '허용'을 누르면 이름을 바꿉니다.")
                    val asked = withWritePermission(res.needPermission) { applyRename(list, baseName) }
                    if (!asked) status("이 사진의 이름을 바꿀 권한이 없습니다")
                } else {
                    val msg = "이름 ${res.ok}개를 바꿨습니다" + (if (res.failed > 0) " · ${res.failed}개 실패" else "")
                    toast(msg)
                    refreshPhotos(extra = msg)
                }
            }
        }.start()
    }

    /** MediaStore 쓰기 권한 확인창을 띄운다. '허용'을 누르면 [action] 을 다시 실행한다. */
    private fun withWritePermission(uris: List<Uri>, action: () -> Unit): Boolean {
        if (Build.VERSION.SDK_INT < 30 || uris.isEmpty()) return false
        return try {
            val pi = MediaStore.createWriteRequest(contentResolver, uris)
            pendingWriteUris = uris
            pendingWriteAction = action
            startIntentSenderForResult(pi.intentSender, REQ_WRITE_ALBUM, null, 0, 0, 0)
            true
        } catch (e: Exception) {
            toast("권한 확인 창을 열지 못했습니다: ${e.message}")
            false
        }
    }

    private fun setAsWallpaper(p: PhotoInfo) {
        if (p.isVideo) {
            toast("동영상은 배경화면으로 설정할 수 없습니다")
            return
        }
        runTask("배경화면을 바꾸는 중…", onDone = { msg -> toast(msg) }) {
            if (PhotoExport.setWallpaper(this, p)) "배경화면으로 설정했습니다" else "배경화면을 바꾸지 못했습니다"
        }
    }

    private fun savePdf(list: List<PhotoInfo>) {
        val images = list.filter { !it.isVideo }
        if (images.isEmpty()) {
            toast("PDF로 만들 사진이 없습니다")
            return
        }
        runTask("PDF를 만드는 중… (${images.size}장)", onDone = { msg -> toast(msg) }) {
            val uri = PhotoExport.savePdf(this, images, PhotoExport.pdfName(images))
            if (uri == null) "PDF를 만들지 못했습니다"
            else "PDF를 저장했습니다 · Documents/JimiGallery/${PhotoExport.pdfName(images)}.pdf"
        }
    }

    private fun printPhotos(list: List<PhotoInfo>) {
        val images = list.filter { !it.isVideo }
        if (images.isEmpty()) {
            toast("인쇄할 사진이 없습니다")
            return
        }
        try {
            PhotoExport.print(this, images, "지미 갤러리 사진 ${images.size}장")
        } catch (e: Exception) {
            toast("인쇄 창을 열지 못했습니다: ${e.message}")
        }
    }
}
