package com.kimdongyun.jimigallery

import android.content.DialogInterface
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import com.kimdongyun.jimigallery.core.MediaKind
import com.kimdongyun.jimigallery.core.PhotoInfo
import com.kimdongyun.jimigallery.core.ViewMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

/**
 * v2.0.0 새 기능 화면 검증.
 * - 핀치·칩으로 열 수 3·4·5 바꾸기
 * - 일·월·연도 보기 전환
 * - 검색(동영상·즐겨찾기)
 * - 휴지통으로 옮기기 → 휴지통 화면 → 복원
 * - 큰 글씨 배율에서 헤더·탭이 잘리지 않는지
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class GalleryV2UiTest {

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
        // 테스트 사이에 설정(열 수·즐겨찾기·휴지통)이 남지 않게 한다.
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("jimi_gallery", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        // 이 파일의 휴지통 검사는 **예전 방식(앱 안 휴지통, 안드로이드 10 이하)** 을 본다.
        // v2.2.2 의 폰 공용 휴지통은 SystemTrashUiTest 가 검사한다.
        SystemTrash.forceLegacy = true
    }

    @org.junit.After
    fun clearTrashSwitch() {
        SystemTrash.reset()
    }

    private fun open(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun content(a: MainActivity): View = a.findViewById(R.id.content)

    private fun photo(
        id: Long,
        name: String = "IMG_$id.jpg",
        bucket: String = "카메라",
        time: Long = System.currentTimeMillis() - id * 60_000L,
        video: Boolean = false
    ): PhotoInfo = PhotoInfo(
        id = id,
        uriString = "content://media/external/" + (if (video) "videos" else "images") + "/media/$id",
        name = name,
        mime = if (video) "video/mp4" else "image/jpeg",
        takenAt = time,
        modifiedAt = time,
        size = 3_000L,
        width = 100,
        height = 100,
        bucket = bucket,
        relPath = "DCIM/$bucket/",
        kind = if (video) MediaKind.VIDEO else MediaKind.IMAGE,
        durationMs = if (video) 65_000L else 0L
    )

    private fun setField(activity: MainActivity, name: String, value: Any?) {
        val f = MainActivity::class.java.getDeclaredField(name)
        f.isAccessible = true
        f.set(activity, value)
        val m = MainActivity::class.java.getDeclaredMethod("rebuildScreen")
        m.isAccessible = true
        m.invoke(activity)
    }

    private fun inject(activity: MainActivity, photos: List<PhotoInfo>, videos: List<PhotoInfo> = emptyList()) {
        val f = MainActivity::class.java.getDeclaredField("photos")
        f.isAccessible = true
        f.set(activity, photos)
        val v = MainActivity::class.java.getDeclaredField("videos")
        v.isAccessible = true
        v.set(activity, videos)
        val m = MainActivity::class.java.getDeclaredMethod("rebuildScreen")
        m.isAccessible = true
        m.invoke(activity)
    }

    private fun firstGrid(root: View): PinchGridView? {
        if (root is PinchGridView) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) firstGrid(root.getChildAt(i))?.let { return it }
        return null
    }

    private fun firstHeader(a: MainActivity): String {
        // v2.2.1 — 목록 첫 줄은 대표 사진 배너(Row.Hero)일 수 있다. 머리글 줄을 찾는다.
        val row = adapter(a).rows.firstOrNull { it !is GalleryListAdapter.Row.Hero }
        return (row as? GalleryListAdapter.Row.Header)?.title ?: "(머리글 없음: $row)"
    }

    private fun adapter(a: MainActivity): GalleryListAdapter {
        val grid = firstGrid(content(a))
        assertNotNull("그리드가 있어야 합니다", grid)
        return grid!!.adapter as GalleryListAdapter
    }

    private fun texts(root: View): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.visibility == View.VISIBLE) v.text?.toString()?.let { out.add(it) }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    /** 글자를 품은 카드(누를 수 있는 가장 바깥 뷰)를 누른다. */
    private fun clickCard(root: View, label: String): Boolean {
        val text = findText(root, label) ?: return false
        var v: View = text
        while (v.parent is View && !v.isClickable) v = v.parent as View
        v.performClick()
        return true
    }

    private fun findText(root: View, label: String): TextView? {
        if (root is TextView && root.visibility == View.VISIBLE && root.text.toString() == label) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) findText(root.getChildAt(i), label)?.let { return it }
        return null
    }

    // ------------------------------------------------------------ 그리드 열
    @Test
    fun columnChipCyclesThreeFourFive() {
        val a = open()
        inject(a, (1L..6L).map { photo(it) })
        assertEquals(3, adapter(a).columns)

        findText(content(a), "▦ 3열")!!.performClick()
        assertEquals(4, adapter(a).columns)
        assertEquals("설정이 저장되어야 합니다", 4, AppPrefs(a).gridColumns)

        findText(content(a), "▦ 4열")!!.performClick()
        assertEquals(5, adapter(a).columns)

        findText(content(a), "▦ 5열")!!.performClick()
        assertEquals("5열 다음은 3열", 3, adapter(a).columns)
    }

    /** 핀치로 열 수가 바뀔 때 화면이 그 열 수로 다시 그려진다. */
    @Test
    fun pinchReportsColumnsAndGridRebuilds() {
        val a = open()
        inject(a, (1L..8L).map { photo(it) })
        val grid = firstGrid(content(a))!!
        grid.onColumnsChange?.invoke(5)
        ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(5, AppPrefs(a).gridColumns)
        val newGrid = firstGrid(content(a))!!
        assertEquals(5, (newGrid.adapter as GalleryListAdapter).columns)
        val firstRow = (newGrid.adapter as GalleryListAdapter).rows
            .filterIsInstance<GalleryListAdapter.Row.PhotoRow>().first()
        assertEquals("한 줄에 5장", 5, firstRow.photos.size)
    }

    // ------------------------------------------------------------ 보기 단위
    @Test
    fun viewModeSwitchesDayMonthYear() {
        val a = open()
        val now = System.currentTimeMillis()
        inject(a, listOf(photo(1, time = now), photo(2, time = now - 3L * 24 * 3600 * 1000)))
        assertEquals("오늘", firstHeader(a))

        a.setViewMode(ViewMode.MONTH)
        assertEquals("월 보기", "이번 달", firstHeader(a))

        a.setViewMode(ViewMode.YEAR)
        assertEquals("연도 보기", "올해", firstHeader(a))
    }

    // ------------------------------------------------------------ 검색
    @Test
    fun searchFindsVideosAndFavorites() {
        val a = open()
        val image = photo(1)
        val video = photo(2, name = "VID_0002.mp4", video = true)
        inject(a, listOf(image), listOf(video))

        a.findViewById<android.widget.EditText>(R.id.searchInput).setText("동영상")
        ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals("동영상만", listOf(2L), adapter(a).flatPhotos.map { it.id })
        assertTrue("결과 장수: ${texts(content(a))}", texts(content(a)).contains("1개"))

        a.findViewById<android.widget.EditText>(R.id.searchInput).setText("즐겨찾기")
        ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals("즐겨찾기가 없으면 0장", 0, adapter(a).flatPhotos.size)

        AppPrefs(a).setFavorite(image.id, true)
        a.findViewById<android.widget.EditText>(R.id.searchInput).setText("")
        a.findViewById<android.widget.EditText>(R.id.searchInput).setText("즐겨찾기")
        ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(listOf(1L), adapter(a).flatPhotos.map { it.id })
    }

    // ------------------------------------------------------------ 휴지통
    @Test
    fun movingToTrashHidesPhotoAndRestoreBringsItBack() {
        val a = open()
        val p1 = photo(1)
        val p2 = photo(2)
        inject(a, listOf(p1, p2))
        val ad = adapter(a)
        ad.toggleSelection(p1)

        a.findViewById<Button>(R.id.selDelete).performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull("휴지통 확인창", dialog)
        dialog!!.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)

        assertEquals("휴지통에 1장", 1, AppPrefs(a).trashEntries().size)
        assertEquals("갤러리에서는 사라짐", listOf(2L), adapter(a).flatPhotos.map { it.id })

        // 앨범 탭 → 휴지통
        a.findViewById<TextView>(R.id.tab1).performClick()
        assertTrue("휴지통 스마트 앨범", clickCard(content(a), "휴지통"))
        assertEquals("휴지통", a.findViewById<TextView>(R.id.appTitle).text.toString())
        assertTrue(
            "휴지통 안내",
            a.findViewById<TextView>(R.id.headerSubtitle).text.toString().startsWith("30일 동안 보관")
        )
        assertEquals("휴지통에 사진 1장", listOf(1L), adapter(a).flatPhotos.map { it.id })

        findText(content(a), "복원")!!.performClick()
        ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertTrue("휴지통이 비어야 합니다", AppPrefs(a).trashEntries().isEmpty())
        assertTrue("복원 안내: ${texts(content(a))}", texts(content(a)).contains("휴지통이 비어 있습니다"))
    }

    // ------------------------------------------------------------ 즐겨찾기
    @Test
    fun favoriteAppearsInSmartAlbum() {
        val a = open()
        val p = photo(1)
        inject(a, listOf(p, photo(2)))
        AppPrefs(a).setFavorite(p.id, true)
        a.findViewById<TextView>(R.id.tab1).performClick()
        val texts = texts(content(a))
        assertTrue("즐겨찾기 앨범 카드: $texts", texts.contains("즐겨찾기"))
        assertTrue("즐겨찾기 1개: $texts", texts.contains("1개"))
    }

    // ------------------------------------------------------------ 큰 글씨
    /**
     * 시스템 글씨 배율을 2배로 키운 뒤 화면을 그려도 헤더·탭·선택 바 글씨가
     * 잘리지 않고(줄 높이가 글자 높이보다 큼) 하단 바가 화면 안에 들어오는지 확인한다.
     */
    @Test
    fun largeFontScaleDoesNotClipHeaderOrNav() {
        val app = RuntimeEnvironment.getApplication()
        val cfg = Configuration(app.resources.configuration)
        cfg.fontScale = 2f
        app.resources.updateConfiguration(cfg, app.resources.displayMetrics)
        try {
            val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
            inject(a, (1L..6L).map { photo(it) })

            val decor = a.window.decorView
            val w = 1080
            val h = 2400
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
            )
            decor.layout(0, 0, w, h)

            val header = a.findViewById<TextView>(R.id.appTitle)
            assertTrue("제목 줄 높이(${header.height})가 글자 높이보다 커야 합니다", header.height >= textHeight(header))
            for (id in listOf(R.id.tab0, R.id.tab1, R.id.tab2, R.id.tab3)) {
                val tab = a.findViewById<TextView>(id)
                assertTrue("탭 '${tab.text}' 줄 높이(${tab.height})가 글자 높이보다 커야 합니다", tab.height >= textHeight(tab))
            }
            val nav = a.findViewById<View>(R.id.navBar)
            val loc = IntArray(2)
            nav.getLocationInWindow(loc)
            assertTrue("하단 바가 화면 안에: ${loc[1]}+${nav.height} ≤ $h", loc[1] + nav.height <= h)
            val status = a.findViewById<TextView>(R.id.statusText)
            assertTrue("상태 줄 높이", status.height >= textHeight(status))

            // 선택 모드 상단 캡슐(○ 전체 · N개 선택됨 · 취소)도 글씨가 잘리지 않는다.
            val ad = adapter(a)
            ad.toggleSelection(photo(1))
            ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)
            val row = a.findViewById<View>(R.id.selTopRow)
            row.visibility = View.VISIBLE
            row.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            row.layout(0, 0, w, row.measuredHeight)
            val selAll = a.findViewById<Button>(R.id.selAll)
            assertTrue("전체 버튼 높이(${selAll.height})", selAll.height >= textHeight(selAll))
            assertFalse("선택 캡슐이 화면 높이를 넘지 않습니다", row.height > h / 4)
        } finally {
            cfg.fontScale = 1f
            app.resources.updateConfiguration(cfg, app.resources.displayMetrics)
        }
    }

    private fun textHeight(tv: TextView): Int {
        val fm = tv.paint.fontMetricsInt
        return fm.descent - fm.ascent
    }

    /** 스크롤하면 큰 제목이 작아지고 부제가 사라진다(콜랩싱 헤더). */
    @Test
    fun headerCollapsesWhenScrolled() {
        val a = open()
        inject(a, (1L..20L).map { photo(it) })
        val title = a.findViewById<TextView>(R.id.appTitle)
        val subtitle = a.findViewById<TextView>(R.id.headerSubtitle)
        val collapse = MainActivity::class.java.getDeclaredMethod("collapseHeader", Boolean::class.javaPrimitiveType)
        collapse.isAccessible = true
        collapse.invoke(a, true)
        ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertTrue("제목이 작아져야 합니다: ${title.scaleX}", title.scaleX < 0.9f)
        assertEquals("부제는 감춰집니다", View.INVISIBLE, subtitle.visibility)
    }
}
