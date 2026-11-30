package com.kimdongyun.jimigallery

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import com.kimdongyun.jimigallery.core.PhotoInfo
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
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * v1.0.6 화면 검증 — 드래그 다중 선택과 전체 선택/선택 해제.
 * - 사진을 길게 누른 채 끌면 지나간 구간이 한꺼번에 선택된다.
 * - 길게 누르기 전에 움직이면(일반 스크롤) 드래그 선택이 시작되지 않는다.
 * - 선택 바의 `전체` ↔ `전체 해제`, `취소` 버튼. (v2.2.0 삼성 갤러리식 캡슐)
 *
 * 화면 크기는 실제 폰과 비슷한 411x891dp(xxhdpi)로 두어 목록이 여러 줄 배치되게 한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class DragSelectUiTest {

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
    }

    // ------------------------------------------------------------ 도우미

    private fun open(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun content(a: MainActivity): View = a.findViewById(R.id.content)

    private fun photo(id: Long, name: String, time: Long): PhotoInfo =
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
            bucket = "카메라",
            relPath = "DCIM/카메라/"
        )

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

    /** 사진 [count]장을 넣고 목록이 실제로 배치될 때까지 기다린다. */
    private fun grid(activity: MainActivity, count: Int): ListView {
        injectPhotos(activity, (1..count).map { photo(it.toLong(), "IMG_%04d.jpg".format(it), 10_000L - it * 1_000L) })
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        return firstListView(content(activity))!!
    }

    private fun adapterOf(lv: ListView): GalleryListAdapter = lv.adapter as GalleryListAdapter

    /** 사진 줄(머리글 제외) [row]번째의 [col]번째 칸. */
    private fun cell(lv: ListView, row: Int, col: Int): View? {
        val ad = adapterOf(lv)
        // 어댑터 위치로 바꾼다(사진 줄만 세기).
        var seen = -1
        for (pos in 0 until ad.count) {
            if (ad.photoCountAt(pos) <= 0) continue
            seen++
            if (seen == row) {
                val rowView = lv.getChildAt(pos - lv.firstVisiblePosition) as? ViewGroup ?: return null
                return rowView.getChildAt(col)
            }
        }
        return null
    }

    /** 자식 뷰의 왼쪽·위를 조상(ListView) 좌표로 옮긴다. */
    private fun offsetIn(ancestor: View, v: View): FloatArray {
        var x = 0f
        var y = 0f
        var cur: View? = v
        while (cur != null && cur !== ancestor) {
            x += cur.left
            y += cur.top
            cur = cur.parent as? View
        }
        return floatArrayOf(x, y)
    }

    private var downTime = 0L

    /** 칸의 한가운데를 **화면 좌표**로 돌려준다(실제 손가락이 닿는 위치). */
    private fun screenPoint(lv: ListView, cell: View): FloatArray {
        val loc = IntArray(2)
        lv.getLocationOnScreen(loc)
        val off = offsetIn(lv, cell)
        return floatArrayOf(
            loc[0] + off[0] + cell.width / 2f,
            loc[1] + off[1] + cell.height / 2f
        )
    }

    /** 화면(창) 좌표로 터치 이벤트를 보낸다 — 실제 손가락처럼 목록을 거쳐 전달된다. */
    private fun send(a: MainActivity, action: Int, x: Float, y: Float, time: Long) {
        val e = MotionEvent.obtain(downTime, time, action, x, y, 0)
        a.window.decorView.dispatchTouchEvent(e)
        e.recycle()
    }

    /** [fromRow,fromCol] 칸을 길게 눌렀다가 [toRow,toCol] 칸까지 끌고 손을 뗀다. */
    private fun longPressAndDrag(
        a: MainActivity,
        lv: ListView,
        fromRow: Int,
        fromCol: Int,
        toRow: Int,
        toCol: Int,
        holdMs: Long = 700L
    ) {
        val from = cell(lv, fromRow, fromCol)!!
        val p0 = screenPoint(lv, from)
        downTime = SystemClock.uptimeMillis()
        send(a, MotionEvent.ACTION_DOWN, p0[0], p0[1], downTime)
        // 길게 누르기(500ms)가 지나 드래그 선택이 시작된다.
        ShadowLooper.idleMainLooper(holdMs, TimeUnit.MILLISECONDS)
        val to = cell(lv, toRow, toCol)!!
        val p1 = screenPoint(lv, to)
        send(a, MotionEvent.ACTION_MOVE, p1[0], p1[1], downTime + holdMs + 40)
        send(a, MotionEvent.ACTION_UP, p1[0], p1[1], downTime + holdMs + 60)
        ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
    }

    /** 길게 눌렀다 그대로 뗀다(한 장 선택). */
    private fun longPress(a: MainActivity, lv: ListView, cell: View, holdMs: Long = 700L) {
        val p = screenPoint(lv, cell)
        downTime = SystemClock.uptimeMillis()
        send(a, MotionEvent.ACTION_DOWN, p[0], p[1], downTime)
        ShadowLooper.idleMainLooper(holdMs, TimeUnit.MILLISECONDS)
        send(a, MotionEvent.ACTION_UP, p[0], p[1], downTime + holdMs + 30)
        ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
    }

    private fun selectionBar(a: MainActivity): View = a.findViewById(R.id.selectionBar)

    private fun countText(a: MainActivity): String =
        a.findViewById<TextView>(R.id.selCount).text.toString()

    // ------------------------------------------------------------ 드래그 선택

    /** 길게 누른 채 옆으로 끌면 그 구간(시작~지금)이 한꺼번에 선택된다. */
    @Test
    fun longPressThenDragSelectsTheRange() {
        val a = open()
        val lv = grid(a, 6)
        val ad = adapterOf(lv)
        // 둘째 줄 가운데까지 → 1~5번
        longPressAndDrag(a, lv, 0, 0, 1, 1)

        assertEquals("지나간 5장이 선택되어야 합니다: ${ad.selected}", linkedSetOf(1L, 2L, 3L, 4L, 5L), ad.selected)
        assertEquals("선택 바가 떠야 합니다", View.VISIBLE, selectionBar(a).visibility)
        assertEquals("5개 선택됨", countText(a))
    }

    /** 반대 방향(아래 → 위)으로 끌어도 그 사이가 선택된다. */
    @Test
    fun dragWorksInBothDirections() {
        val a = open()
        val lv = grid(a, 6)
        val ad = adapterOf(lv)

        longPressAndDrag(a, lv, 1, 2, 0, 0)
        assertEquals(linkedSetOf(1L, 2L, 3L, 4L, 5L, 6L), ad.selected)

        a.findViewById<Button>(R.id.selClear).performClick()
        assertTrue("선택 해제 뒤 비어야 합니다", ad.selected.isEmpty())
        // 선택 바가 닫히며 목록이 제자리를 잡을 때까지 기다린다.
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)

        longPressAndDrag(a, lv, 0, 0, 1, 1)
        assertEquals(linkedSetOf(1L, 2L, 3L, 4L, 5L), ad.selected)
    }

    /** 손을 떼도 선택은 남아, 이어서 다른 사진을 톡톡 눌러 더 고를 수 있다. */
    @Test
    fun afterDragTapAddsMorePhotos() {
        val a = open()
        val lv = grid(a, 6)
        val ad = adapterOf(lv)
        longPressAndDrag(a, lv, 0, 1, 0, 2)
        assertEquals(linkedSetOf(2L, 3L), ad.selected)

        cell(lv, 1, 2)!!.performClick()
        assertEquals("톡 눌러 6번 사진 추가", linkedSetOf(2L, 3L, 6L), ad.selected)
        assertEquals("3개 선택됨", countText(a))
    }

    /** 이미 선택된 사진에서 시작하면 그 구간이 해제된다(삼성 갤러리 방식). */
    @Test
    fun dragFromASelectedPhotoDeselects() {
        val a = open()
        val lv = grid(a, 6)
        val ad = adapterOf(lv)
        longPressAndDrag(a, lv, 0, 0, 0, 2)
        assertEquals(linkedSetOf(1L, 2L, 3L), ad.selected)

        longPressAndDrag(a, lv, 0, 1, 1, 0)
        assertEquals("2·3·4번이 빠진다", linkedSetOf(1L), ad.selected)
    }

    /** 길게 누르기 전에 움직이면 일반 스크롤 — 드래그 선택을 시작하지도, 선택하지도 않는다. */
    @Test
    fun movingBeforeLongPressDoesNotStartDrag() {
        val a = open()
        val lv = grid(a, 9)
        val ad = adapterOf(lv)
        val start = cell(lv, 0, 0)!!
        val p = screenPoint(lv, start)

        downTime = SystemClock.uptimeMillis()
        send(a, MotionEvent.ACTION_DOWN, p[0], p[1], downTime)
        send(a, MotionEvent.ACTION_MOVE, p[0], p[1] - 60f, downTime + 40)
        // 그 뒤로 길게 누르기 시간이 지나도 시작하면 안 된다.
        ShadowLooper.idleMainLooper(800, TimeUnit.MILLISECONDS)
        send(a, MotionEvent.ACTION_UP, p[0], p[1] - 60f, downTime + 900)

        assertTrue("스크롤 중에는 아무것도 선택되지 않습니다: ${ad.selected}", ad.selected.isEmpty())
        assertEquals(View.GONE, selectionBar(a).visibility)
    }

    /** 길게 눌렀다가 그대로 떼면 그 한 장만 선택된다. */
    @Test
    fun longPressWithoutMovingSelectsOnePhoto() {
        val a = open()
        val lv = grid(a, 6)
        val ad = adapterOf(lv)
        longPress(a, lv, cell(lv, 0, 1)!!)
        assertEquals(linkedSetOf(2L), ad.selected)
        assertEquals(View.VISIBLE, selectionBar(a).visibility)
        assertEquals("1개 선택됨", countText(a))
    }

    // ------------------------------------------------------------ 전체 선택 / 선택 해제

    /** 전체 선택 → 모든 사진 선택, 버튼은 '전체 해제'로 바뀌고, 다시 누르면 풀린다. */
    @Test
    fun selectAllTogglesToDeselectAll() {
        val a = open()
        val lv = grid(a, 5)
        val ad = adapterOf(lv)

        longPress(a, lv, cell(lv, 0, 0)!!)
        assertEquals("먼저 1장 선택", 1, ad.selected.size)
        val all = a.findViewById<Button>(R.id.selAll)
        assertEquals("전체", all.text.toString())

        all.performClick()
        assertEquals("화면에 보이는 5장 모두", setOf(1L, 2L, 3L, 4L, 5L), ad.selected)
        assertEquals("전체 해제", all.text.toString())
        assertEquals("5개 선택됨", countText(a))

        all.performClick()
        assertTrue("다시 누르면 전체 해제: ${ad.selected}", ad.selected.isEmpty())
        assertEquals(View.GONE, selectionBar(a).visibility)
    }

    /** '선택 해제'는 일부만 골랐을 때도 바로 푼다. */
    @Test
    fun clearButtonClearsEverything() {
        val a = open()
        val lv = grid(a, 4)
        val ad = adapterOf(lv)
        longPress(a, lv, cell(lv, 0, 0)!!)
        cell(lv, 0, 2)!!.performClick()
        assertEquals(2, ad.selected.size)

        val clear = a.findViewById<Button>(R.id.selClear)
        assertEquals("취소", clear.text.toString())
        clear.performClick()
        assertTrue(ad.selected.isEmpty())
        assertEquals(View.GONE, selectionBar(a).visibility)
        assertFalse("앱은 그대로 실행 중", a.isFinishing)
    }

    /** 앨범 상세에서도 같은 전체 선택이 동작한다. */
    @Test
    fun selectAllWorksInAlbumDetail() {
        val a = open()
        grid(a, 4)
        a.findViewById<TextView>(R.id.tab1).performClick()
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        val grid = a.findViewById<ViewGroup>(R.id.albumGrid)!!
        val firstCard = (grid.getChildAt(0) as ViewGroup).getChildAt(0) as View
        firstCard.performClick()
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)

        val lv = firstListView(content(a))
        assertNotNull("앨범 상세 목록", lv)
        val ad = adapterOf(lv!!)
        val first = cell(lv, 0, 0)
        assertNotNull("앨범 상세 첫 칸", first)
        longPress(a, lv, first!!)
        assertEquals(1, ad.selected.size)

        a.findViewById<Button>(R.id.selAll).performClick()
        assertEquals("앨범 안 사진 모두 선택", ad.flatPhotos.size, ad.selected.size)
    }
}
