package com.kimdongyun.jimigallery

import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.kimdongyun.jimigallery.core.PhotoInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v2.0.0 화면 검증.
 * - 하단 플로팅 알약 네비게이션(사진·앨범·정리·지미)과 콜랩싱 헤더
 * - 앨범 탭의 스마트 앨범(전체 사진·동영상·즐겨찾기·스크린샷·휴지통) + 폴더 3열 카드
 * - 표준 뒤로가기 단계별 동작과 '두 번 눌러 종료'
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlbumAndBackUiTest {

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
        org.robolectric.RuntimeEnvironment.getApplication()
            .getSharedPreferences("jimi_gallery", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun open(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private val tabIds = listOf(R.id.tab0, R.id.tab1, R.id.tab2, R.id.tab3)

    private fun textsIn(root: View): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.visibility == View.VISIBLE) v.text?.toString()?.let { out.add(it) }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private fun content(activity: MainActivity): View = activity.findViewById(R.id.content)

    private fun title(activity: MainActivity): String =
        activity.findViewById<TextView>(R.id.appTitle).text.toString()

    private fun photo(id: Long, name: String, bucket: String, time: Long): PhotoInfo =
        PhotoInfo(
            id = id,
            uriString = "content://media/external/images/media/$id",
            name = name,
            mime = "image/jpeg",
            takenAt = time,
            modifiedAt = time,
            size = 2048L,
            width = 100,
            height = 100,
            bucket = bucket,
            relPath = "DCIM/$bucket/"
        )

    /** 기기 MediaStore 가 없는 테스트 환경에서 사진 목록을 직접 넣는다. */
    private fun injectPhotos(activity: MainActivity, list: List<PhotoInfo>) {
        val f = MainActivity::class.java.getDeclaredField("photos")
        f.isAccessible = true
        f.set(activity, list)
        val m = MainActivity::class.java.getDeclaredMethod("rebuildScreen")
        m.isAccessible = true
        m.invoke(activity)
    }

    private fun firstListView(root: View): ListView? {
        if (root is ListView) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                firstListView(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    // ------------------------------------------------------------ 디자인/탭
    /** 4탭이 하단 둥근 알약 바 안에 있고, 이름이 사진·앨범·정리·지미다. */
    @Test
    fun bottomPillNavHoldsFourTabs() {
        val a = open()
        val bar = a.findViewById<View>(R.id.navBar)
        assertNotNull("하단 네비게이션 바가 있어야 합니다", bar)
        assertEquals("알약 바 안에 탭 4개", 4, (bar as ViewGroup).childCount)
        assertEquals(listOf("사진", "앨범", "정리", "지미"), tabIds.map { a.findViewById<TextView>(it).text.toString() })
        for (id in tabIds) {
            var v: View? = a.findViewById<View>(id)
            var inside = false
            while (v != null) {
                if (v === bar) {
                    inside = true
                    break
                }
                v = v.parent as? View
            }
            assertTrue("탭 ${a.findViewById<TextView>(id).text} 가 하단 바 안에 있어야 합니다", inside)
        }
        assertNotNull(a.findViewById<View>(R.id.appTitle))
        assertNotNull(a.findViewById<View>(R.id.btnSearch))
        assertNotNull(a.findViewById<View>(R.id.btnSettings))

        val decor = a.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        )
        decor.layout(0, 0, 1080, 1920)
        val loc = IntArray(2)
        bar.getLocationInWindow(loc)
        assertTrue("하단 바는 화면 아래쪽: ${loc[1]}+${bar.height}", loc[1] > 1920 * 6 / 10)
        assertTrue("하단 바는 화면 안에: ${loc[1]}+${bar.height}", loc[1] + bar.height <= 1920)
    }

    /** 사진 탭: 오늘 묶음 머리글 + 장수 칩 + 그리드. */
    @Test
    fun photoTabShowsDateHeaderAndCount() {
        val a = open()
        val now = System.currentTimeMillis()
        injectPhotos(
            a,
            listOf(
                photo(1, "IMG_0001.jpg", "카메라", now - 60_000),
                photo(2, "IMG_0002.jpg", "카메라", now - 120_000)
            )
        )
        assertEquals("사진", title(a))
        val texts = textsIn(content(a))
        assertTrue("장수 칩: $texts", texts.contains("2개"))
        val grid = firstListView(content(a))
        assertNotNull("그리드가 있어야 합니다", grid)
        val header = (grid!!.adapter as GalleryListAdapter).rows.filterIsInstance<GalleryListAdapter.Row.Header>().first()
        assertEquals("오늘 묶음 머리글", "오늘", header.title)
    }

    /** 앨범 탭 = 스마트 앨범 줄 + 폴더 3열 정사각 카드. */
    @Test
    fun albumTabShowsSmartAlbumsAndFolderCards() {
        val a = open()
        injectPhotos(
            a,
            listOf(
                photo(1, "IMG_0001.jpg", "카메라", 3_000L),
                photo(2, "IMG_0002.jpg", "카메라", 2_000L),
                photo(3, "Screenshot_1.png", "스크린샷", 1_000L)
            )
        )
        a.findViewById<TextView>(R.id.tab1).performClick()

        assertEquals("앨범", title(a))
        val texts = textsIn(content(a))
        for (name in listOf("최근 항목", "동영상", "즐겨찾기", "스크린샷", "휴지통", "카메라")) {
            assertTrue("$name 이 앨범 화면에 있어야 합니다: $texts", texts.contains(name))
        }

        val grid = a.findViewById<LinearLayout>(R.id.albumGrid)
        assertNotNull("폴더 그리드가 있어야 합니다", grid)
        val row = grid!!.getChildAt(0) as LinearLayout
        assertEquals("한 줄에 카드 3개", 3, row.childCount)
        val first = row.getChildAt(0).layoutParams as LinearLayout.LayoutParams
        assertEquals("카드는 정사각형", first.width, first.height)
        for (i in 1 until 3) {
            val lp = row.getChildAt(i).layoutParams as LinearLayout.LayoutParams
            assertEquals("카드 너비가 같아야 합니다", first.width, lp.width)
        }
        assertTrue("카드는 화면 폭의 1/3 크기", first.width < a.resources.displayMetrics.widthPixels / 2)
    }

    /** 스마트 앨범 카드를 누르면 그 앨범이 열린다. */
    @Test
    fun smartAlbumOpensDetail() {
        val a = open()
        injectPhotos(
            a,
            listOf(
                photo(1, "IMG_0001.jpg", "카메라", 3_000L),
                photo(2, "IMG_0002.jpg", "카메라", 2_000L)
            )
        )
        a.findViewById<TextView>(R.id.tab1).performClick()
        val folder = findText(content(a), "최근 항목")
        assertNotNull("최근 항목 카드", folder)
        var card: View = folder!!
        while (card.parent is View && !card.isClickable) card = card.parent as View
        card.performClick()
        assertEquals("최근 항목", title(a))
        assertNotNull("앨범 상세 뒤로가기", a.findViewById<View>(R.id.albumBack))
    }

    /** 폴더 앨범 카드 → 앨범 상세 → 뒤로가기 → 앨범 목록. */
    @Test
    fun albumCardOpensDetailAndBackReturnsToAlbumList() {
        val a = open()
        injectPhotos(
            a,
            listOf(
                photo(1, "IMG_0001.jpg", "카메라", 3_000L),
                photo(2, "IMG_0002.jpg", "카메라", 2_000L),
                photo(3, "IMG_0003.jpg", "카메라", 1_000L)
            )
        )
        a.findViewById<TextView>(R.id.tab1).performClick()
        val grid = a.findViewById<LinearLayout>(R.id.albumGrid)!!
        // v2.2.0 — 주요 앨범에는 스마트 앨범이 먼저 오므로 '카메라' 카드를 찾아 누른다.
        val folderLabel = findText(content(a), "카메라")
        assertNotNull("카메라 앨범 카드", folderLabel)
        var card: View = folderLabel!!
        while (card.parent is View && !card.isClickable) card = card.parent as View
        card.performClick()

        assertNotNull("앨범 상세에는 뒤로가기 버튼이 있어야 합니다", a.findViewById<View>(R.id.albumBack))
        assertEquals("앨범 이름이 제목으로", "카메라", title(a))
        val detail = textsIn(content(a))
        assertTrue("앨범 장수: $detail", detail.any { it == "3개" })
        val detailList = firstListView(content(a))
        assertNotNull("앨범 안 사진 목록이 있어야 합니다", detailList)
        val rows = (detailList!!.adapter as GalleryListAdapter).rows
        val photoRows = rows.filterIsInstance<GalleryListAdapter.Row.PhotoRow>()
        assertEquals("사진 3장이 한 줄에: $rows", 1, photoRows.size)
        assertEquals(3, photoRows.first().photos.size)

        // 시스템 뒤로가기 → 앨범 목록으로
        a.onBackPressedDispatcher.onBackPressed()
        assertNull("상세 화면이 닫혀야 합니다", a.findViewById<View>(R.id.albumBack))
        assertNotNull("앨범 목록이 다시 보여야 합니다", a.findViewById<View>(R.id.albumGrid))
        assertTrue("앨범 탭에 그대로 있어야 합니다", a.findViewById<View>(R.id.nav1).isSelected)
        assertFalse(a.isFinishing)
    }

    /** 앨범 상세의 ‹ 버튼도 같은 곳으로 돌아온다. */
    @Test
    fun albumBackButtonReturnsToAlbumList() {
        val a = open()
        injectPhotos(a, listOf(photo(1, "IMG_0001.jpg", "카메라", 1_000L)))
        a.findViewById<TextView>(R.id.tab1).performClick()
        val label = findText(content(a), "카메라")
        assertNotNull(label)
        var card: View = label!!
        while (card.parent is View && !card.isClickable) card = card.parent as View
        card.performClick()
        assertNotNull(a.findViewById<View>(R.id.albumBack))
        a.findViewById<ImageView>(R.id.albumBack).performClick()
        assertNull(a.findViewById<View>(R.id.albumBack))
        assertNotNull(a.findViewById<View>(R.id.albumGrid))
    }

    // ------------------------------------------------------------ 뒤로가기
    /** 앨범·정리·지미 탭에서 뒤로가기 → 사진 탭으로. */
    @Test
    fun backFromOtherTabsGoesToPhotos() {
        for (tab in listOf(R.id.tab1, R.id.tab2, R.id.tab3)) {
            val a = open()
            a.findViewById<TextView>(tab).performClick()
            assertFalse(a.findViewById<View>(R.id.nav0).isSelected)
            a.onBackPressedDispatcher.onBackPressed()
            assertTrue("${a.findViewById<TextView>(tab).text} 탭에서 뒤로가면 사진 탭", a.findViewById<View>(R.id.nav0).isSelected)
            assertFalse("아직 앱이 끝나면 안 됩니다", a.isFinishing)
        }
    }

    /** 사진 탭 맨 위에서 한 번 누르면 안내만, 2초 안에 두 번이면 종료. */
    @Test
    fun homeBackTwiceExitsApp() {
        val a = open()
        a.onBackPressedDispatcher.onBackPressed()
        assertEquals("한 번 더 누르면 앱이 종료됩니다", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertFalse("한 번만 눌러서는 끝나지 않습니다", a.isFinishing)

        a.onBackPressedDispatcher.onBackPressed()
        assertTrue("두 번 누르면 종료", a.isFinishing)
    }

    /** 2초가 지난 뒤 누른 것은 '두 번'으로 치지 않는다. */
    @Test
    fun secondBackAfterTwoSecondsDoesNotExit() {
        val a = open()
        a.backClock = { 1_000L }
        a.onBackPressedDispatcher.onBackPressed()
        a.backClock = { 3_500L }
        a.onBackPressedDispatcher.onBackPressed()
        assertFalse("2.5초 뒤 누른 것은 처음 누른 것으로 봅니다", a.isFinishing)

        a.backClock = { 4_000L }
        a.onBackPressedDispatcher.onBackPressed()
        assertTrue("0.5초 안에 다시 누르면 종료", a.isFinishing)
    }

    /** 선택 모드에서 뒤로가기 → 선택만 해제. */
    @Test
    fun backClearsSelectionFirst() {
        val a = open()
        val p = photo(1, "IMG_0001.jpg", "카메라", 1_000L)
        injectPhotos(a, listOf(p, photo(2, "IMG_0002.jpg", "카메라", 2_000L)))
        val lv = firstListView(content(a))!!
        val ad = lv.adapter as GalleryListAdapter
        ad.toggleSelection(p)
        assertEquals(1, ad.selected.size)

        a.onBackPressedDispatcher.onBackPressed()
        assertTrue("선택이 해제되어야 합니다", ad.selected.isEmpty())
        assertFalse(a.isFinishing)
        assertTrue("사진 탭에 그대로 있습니다", a.findViewById<View>(R.id.nav0).isSelected)
    }

    /** 검색 중 뒤로가기 → 검색어·검색 줄 해제. */
    @Test
    fun backClosesSearchAndRestoresList() {
        val a = open()
        injectPhotos(
            a,
            listOf(
                photo(1, "IMG_0001.jpg", "카메라", 3_000L),
                photo(2, "IMG_0002.jpg", "버스", 2_000L)
            )
        )
        a.findViewById<ImageView>(R.id.btnSearch).performClick()
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.searchRow).visibility)
        a.findViewById<EditText>(R.id.searchInput).setText("버스")
        assertTrue("검색 결과 1개: ${textsIn(content(a))}", textsIn(content(a)).any { it == "1개" })

        a.onBackPressedDispatcher.onBackPressed()
        assertEquals(View.GONE, a.findViewById<View>(R.id.searchRow).visibility)
        assertEquals("", a.findViewById<EditText>(R.id.searchInput).text.toString())
        assertTrue("전체 목록 복귀: ${textsIn(content(a))}", textsIn(content(a)).any { it == "2개" })
        assertFalse(a.isFinishing)
    }

    /** 정리 결과 화면에서 뒤로가기 → 정리 홈. */
    @Test
    fun backClosesCleanResultScreen() {
        val a = open()
        a.findViewById<TextView>(R.id.tab2).performClick()
        val home = textsIn(content(a))
        assertTrue("정리 홈: $home", home.contains("내 사진 현황"))
        val shotButton = findText(content(a), "스크린샷 보기")
        assertNotNull("스크린샷 보기 버튼", shotButton)
        shotButton!!.performClick()
        assertTrue(
            "결과 화면이 열려야 합니다: ${textsIn(content(a))}",
            textsIn(content(a)).any { it.startsWith("스크린샷 · ") }
        )

        a.onBackPressedDispatcher.onBackPressed()
        assertTrue("정리 홈으로 복귀: ${textsIn(content(a))}", textsIn(content(a)).contains("내 사진 현황"))
        assertTrue(a.findViewById<View>(R.id.nav2).isSelected)
        assertFalse(a.isFinishing)
    }

    /** 사진 크게 보기(PhotoActivity)에서 뒤로가기 → 닫고 목록으로. */
    @Test
    fun photoViewerClosesOnBack() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val intent = android.content.Intent(ctx, PhotoActivity::class.java)
            .putExtra("photo_id", 1L)
            .putExtra("photo_ids", longArrayOf(1L))
        val controller = Robolectric.buildActivity(PhotoActivity::class.java, intent).setup()
        val activity = controller.get()
        activity.onBackPressedDispatcher.onBackPressed()
        assertTrue("크게 보기가 닫혀야 합니다", activity.isFinishing)
    }

    private fun findText(root: View, label: String): TextView? {
        if (root is TextView && root.visibility == View.VISIBLE && root.text.toString() == label) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findText(root.getChildAt(i), label)?.let { return it }
            }
        }
        return null
    }
}
