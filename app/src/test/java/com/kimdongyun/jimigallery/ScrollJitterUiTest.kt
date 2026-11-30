package com.kimdongyun.jimigallery

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import com.kimdongyun.jimigallery.core.MediaKind
import com.kimdongyun.jimigallery.core.PhotoInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * v2.2.1 — 실기기에서 제보된 **스크롤 떨림·버벅임** 회귀 검증.
 *
 * 1. 대표 사진 배너(`최근 항목`)는 **목록의 첫 줄**이다. 목록 밖에서 보였다 감췄다 하면
 *    그때마다 목록 높이가 바뀌어 같은 자리에서 화면이 튄다(v2.2.0 의 원인).
 * 2. 사진 칸 뷰는 다시 그릴 때 **새로 만들지 않고 재활용**한다.
 * 3. 남는 빈칸을 사진으로 다시 써도 그대로 살아난다.
 * 4. 두 손가락이 가만히 닿기만 해서는 핀치로 가로채지 않는다(스크롤이 뚝 끊기던 원인).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScrollJitterUiTest {

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("jimi_gallery", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun open(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get()

    private fun content(a: MainActivity): View = a.findViewById(R.id.content)

    private fun photo(id: Long, time: Long): PhotoInfo = PhotoInfo(
        id = id,
        uriString = "content://media/external/images/media/$id",
        name = "IMG_$id.jpg",
        mime = "image/jpeg",
        takenAt = time,
        modifiedAt = time,
        size = 2_048L,
        width = 100,
        height = 100,
        bucket = "카메라",
        relPath = "DCIM/카메라/",
        kind = MediaKind.IMAGE
    )

    private fun inject(a: MainActivity, photos: List<PhotoInfo>) {
        val f = MainActivity::class.java.getDeclaredField("photos")
        f.isAccessible = true
        f.set(a, photos)
        val m = MainActivity::class.java.getDeclaredMethod("rebuildScreen")
        m.isAccessible = true
        m.invoke(a)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
    }

    private fun firstGrid(root: View): PinchGridView? {
        if (root is PinchGridView) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) firstGrid(root.getChildAt(i))?.let { return it }
        return null
    }

    private fun adapter(a: MainActivity): GalleryListAdapter {
        val grid = firstGrid(content(a))
        assertNotNull("사진 그리드가 있어야 합니다", grid)
        return grid!!.adapter as GalleryListAdapter
    }

    private fun photos(count: Int, startAt: Long = 0L): List<PhotoInfo> =
        (1..count).map { photo(it.toLong(), 10_000L - (it + startAt) * 1_000L) }

    // ------------------------------------------------------------ 1) 배너는 목록의 첫 줄

    @Test
    fun heroBannerIsFirstRowOfTheList() {
        val a = open()
        inject(a, photos(12))
        val ad = adapter(a)
        assertEquals("목록 첫 줄은 대표 사진 배너", GalleryListAdapter.Row.Hero, ad.rows.first())
        assertNotNull("배너 뷰가 목록에 넘어가야 합니다", ad.hero)
    }

    @Test
    fun heroBannerIsNotASiblingOfTheGridAndStaysVisible() {
        val a = open()
        inject(a, photos(12))
        val ad = adapter(a)
        val hero = ad.hero!!
        // 목록 밖 형제 뷰로 남아 있으면 스크롤 때 감추며 높이가 바뀐다 → 목록 안에만 있어야 한다.
        val root = (content(a) as ViewGroup).getChildAt(0) as ViewGroup
        var outside = false
        for (i in 0 until root.childCount) if (root.getChildAt(i) === hero) outside = true
        assertFalse("배너는 목록 밖에 있으면 안 됩니다", outside)

        val grid = firstGrid(content(a))!!
        grid.setSelection(3)
        ShadowLooper.idleMainLooper(30, TimeUnit.MILLISECONDS)
        assertEquals("스크롤해도 배너는 감추지 않는다", View.VISIBLE, hero.visibility)
    }

    // ------------------------------------------------------------ 2) 칸 뷰 재활용

    @Test
    fun heroBannerKeepsItsHeightInsideTheList() {
        val a = open()
        inject(a, photos(12))
        val ad = adapter(a)
        val grid = firstGrid(content(a))!!
        val host = ad.getView(0, null, grid)
        val width = a.resources.displayMetrics.widthPixels
        // ListView 가 항목을 재는 방식과 같게(높이는 UNSPECIFIED) 재어 본다.
        host.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val expected = (186 * a.resources.displayMetrics.density).toInt()
        assertTrue(
            "배너 줄 높이 ${host.measuredHeight}px 가 186dp(${expected}px) 이상이어야 합니다",
            host.measuredHeight >= expected
        )
    }

    @Test
    fun photoCellsAreReusedOnRebind() {
        val a = open()
        inject(a, photos(9))
        val ad = adapter(a)
        val grid = firstGrid(content(a))!!
        val pos = ad.rows.indexOfFirst { it is GalleryListAdapter.Row.PhotoRow }
        assertTrue("사진 줄이 있어야 합니다", pos >= 0)

        val first = ad.getView(pos, null, grid) as ViewGroup
        val firstCell = first.getChildAt(0)
        val again = ad.getView(pos, first, grid) as ViewGroup
        assertSame("같은 줄 뷰를 그대로 쓴다", first, again)
        assertSame("칸 뷰를 새로 만들지 않는다", firstCell, again.getChildAt(0))
    }

    @Test
    fun emptySlotComesBackToLifeWhenReusedForAPhoto() {
        val a = open()
        // 3열 + 하루 묶음 → 4장이면 마지막 줄에 사진 1장, 빈칸 2개.
        inject(a, photos(4))
        val ad = adapter(a)
        val grid = firstGrid(content(a))!!
        val rows = ad.rows.withIndex().filter { it.value is GalleryListAdapter.Row.PhotoRow }
        assertEquals(2, rows.size)
        val shortPos = rows[1].index
        val fullPos = rows[0].index
        assertEquals("마지막 줄은 사진 1장", 1, ad.photoCountAt(shortPos))

        val strip = ad.getView(shortPos, null, grid) as ViewGroup
        assertEquals(3, strip.childCount)
        val empty = strip.getChildAt(1)
        assertFalse("빈칸은 누를 수 없다", empty.isClickable)

        val reused = ad.getView(fullPos, strip, grid) as ViewGroup
        assertSame("빈칸 뷰를 그대로 쓴다", empty, reused.getChildAt(1))
        assertTrue("사진이 들어오면 다시 누를 수 있다", reused.getChildAt(1).isClickable)
    }

    @Test
    fun favoritesAreReadOnceAsNumbers() {
        val a = open()
        val prefs = AppPrefs(a)
        prefs.setFavorite(12, true)
        prefs.setFavorite(34, true)
        assertEquals(setOf(12L, 34L), prefs.favoriteLongIds())
    }

    // ------------------------------------------------------------ 3) 두 손가락이 가만히 있으면 핀치가 아니다

    private fun multiEvent(action: Int, vararg points: Pair<Float, Float>): MotionEvent {
        val props = Array(points.size) { i ->
            MotionEvent.PointerProperties().apply {
                id = i
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(points.size) { i ->
            MotionEvent.PointerCoords().apply {
                x = points[i].first
                y = points[i].second
                pressure = 1f
                size = 1f
            }
        }
        return MotionEvent.obtain(
            0L, 0L, action, points.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0
        )
    }

    @Test
    fun restingTwoFingersDoesNotHijackTheScroll() {
        val a = open()
        inject(a, photos(12))
        val grid = firstGrid(content(a))!!
        grid.onInterceptTouchEvent(multiEvent(MotionEvent.ACTION_DOWN, 100f to 300f))
        val pointerDown = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        grid.onInterceptTouchEvent(multiEvent(pointerDown, 100f to 300f, 220f to 300f))
        // 거의 움직이지 않은 두 손가락 — 핀치가 아니다.
        assertFalse("두 손가락이 닿기만 하면 핀치가 아니다", grid.pinching)
        grid.onInterceptTouchEvent(multiEvent(MotionEvent.ACTION_MOVE, 100f to 300f, 222f to 300f))
        assertFalse("살짝 움직여도 핀치가 아니다", grid.pinching)
        // 손가락을 확실히 벌리면 그때 핀치로 받는다.
        assertTrue("벌리면 핀치로 받는다", grid.onInterceptTouchEvent(
            multiEvent(MotionEvent.ACTION_MOVE, 100f to 300f, 420f to 300f)
        ))
        assertTrue(grid.pinching)
    }
}
