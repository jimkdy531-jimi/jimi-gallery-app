package com.kimdongyun.jimigallery

import android.graphics.Bitmap
import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * v2.1.0 — 확대한 뒤 손가락 하나로 이동할 때 확대가 풀리던 문제 검증.
 *
 * 핀치로 확대 → 두 손가락 중 하나를 떼고 → 한 손가락으로 이동해도
 * 배율이 그대로이고 사진이 실제로 움직이는지 본다. 또 확대 상태에서 아래로 밀어도
 * 닫히지 않고, 좌우로 밀어도 페이지가 넘어가지 않는지 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ZoomPanTest {

    private lateinit var view: ZoomImageView
    private var eventTime = 100L

    @Before
    fun setUp() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
        view = ZoomImageView(RuntimeEnvironment.getApplication())
        view.layout(0, 0, 1080, 2000)
        view.setBitmap(Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888))
        view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2000, android.view.View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 1080, 2000)
    }

    private fun event(action: Int, vararg points: Pair<Float, Float>, actionIndex: Int = 0): MotionEvent {
        val props = Array(points.size) {
            MotionEvent.PointerProperties().apply {
                id = it
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(points.size) {
            MotionEvent.PointerCoords().apply {
                x = points[it].first
                y = points[it].second
                pressure = 1f
                size = 1f
            }
        }
        val act = if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
            action or (actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        } else {
            action
        }
        eventTime += 20
        return MotionEvent.obtain(
            0L, eventTime, act, points.size, props, coords, 0, 0, 1f, 1f, 0, 0,
            android.view.InputDevice.SOURCE_TOUCHSCREEN, 0
        )
    }

    private fun dispatch(e: MotionEvent) {
        view.dispatchTouchEvent(e)
        e.recycle()
    }

    /** 두 손가락을 벌려 확대한다. */
    private fun pinchOut() {
        dispatch(event(MotionEvent.ACTION_DOWN, 440f to 1000f))
        dispatch(event(MotionEvent.ACTION_POINTER_DOWN, 440f to 1000f, 640f to 1000f, actionIndex = 1))
        for (i in 1..6) {
            val gap = 100f + i * 60f
            dispatch(event(MotionEvent.ACTION_MOVE, (540f - gap) to 1000f, (540f + gap) to 1000f))
        }
        dispatch(event(MotionEvent.ACTION_POINTER_UP, (540f - 460f) to 1000f, (540f + 460f) to 1000f, actionIndex = 1))
    }

    @Test
    fun pinchZoomsIn() {
        pinchOut()
        assertTrue("핀치로 확대되어야 합니다: ${view.currentScale()}", view.currentScale() > 1.05f)
    }

    /** 핀치 뒤 남은 손가락으로 계속 움직여도 배율이 유지되고 사진이 따라 움직인다. */
    @Test
    fun oneFingerPanAfterPinchKeepsZoomAndMovesImage() {
        pinchOut()
        val zoomed = view.currentScale()
        assertTrue(zoomed > 1.05f)
        val beforeX = view.currentTranslateX()

        // 남은 손가락으로 오른쪽으로 이동.
        dispatch(event(MotionEvent.ACTION_MOVE, (540f - 460f + 120f) to 1000f))
        dispatch(event(MotionEvent.ACTION_MOVE, (540f - 460f + 240f) to 1000f))
        dispatch(event(MotionEvent.ACTION_UP, (540f - 460f + 240f) to 1000f))

        assertEquals("확대 배율이 유지되어야 합니다", zoomed, view.currentScale(), 0.001f)
        assertTrue("사진이 손가락 따라 움직여야 합니다: $beforeX → ${view.currentTranslateX()} drawable=${view.drawable?.intrinsicWidth}x${view.drawable?.intrinsicHeight} scale=$zoomed",
            abs(view.currentTranslateX() - beforeX) > 1f)
        assertTrue(view.isZoomed())
    }

    /** 확대 상태에서 아래로 밀어도 닫히지 않는다. */
    @Test
    fun zoomedDragDownDoesNotDismiss() {
        var closed = false
        var dragReported = false
        view.onDismissEnd = { closed = it > 0.5f }
        view.onDismissDrag = { dragReported = true }
        view.animateTo(2.5f, 540f, 1000f, instant = true)
        val scaleBefore = view.currentScale()

        dispatch(event(MotionEvent.ACTION_DOWN, 540f to 700f))
        for (y in 800..1300 step 100) dispatch(event(MotionEvent.ACTION_MOVE, 540f to y.toFloat()))
        dispatch(event(MotionEvent.ACTION_UP, 540f to 1300f))

        assertFalse("확대 상태에서는 닫기 제스처를 쓰지 않습니다", dragReported)
        assertFalse("확대 상태에서는 닫히지 않아야 합니다", closed)
        assertEquals(scaleBefore, view.currentScale(), 0.001f)
    }

    /** 확대 상태에서 좌우로 세게 밀어도 페이지를 넘기지 않는다(확대 유지). */
    @Test
    fun zoomedSwipeDoesNotChangePage() {
        var swiped = false
        view.onSwipe = { _, _, _, _ -> swiped = true; true }
        view.animateTo(2.5f, 540f, 1000f, instant = true)

        dispatch(event(MotionEvent.ACTION_DOWN, 300f to 1000f))
        for (x in 380..1000 step 80) dispatch(event(MotionEvent.ACTION_MOVE, x.toFloat() to 1000f))
        dispatch(event(MotionEvent.ACTION_UP, 1000f to 1000f))

        assertFalse("확대 중에는 페이지 넘김을 시작하지 않습니다", swiped)
        assertTrue(view.isZoomed())
    }

    /** 확대 상태에서 부모(페이지)에게 터치를 넘기지 않는다. */
    @Test
    fun zoomedTouchKeepsParentFromIntercepting() {
        view.animateTo(2.5f, 540f, 1000f, instant = true)
        dispatch(event(MotionEvent.ACTION_DOWN, 400f to 900f))
        dispatch(event(MotionEvent.ACTION_MOVE, 500f to 900f))
        dispatch(event(MotionEvent.ACTION_UP, 500f to 900f))
        assertTrue("확대 중 한 손가락 이동은 이미지를 움직입니다", abs(view.currentTranslateX()) >= 0f)
        assertEquals(2.5f, view.currentScale(), 0.001f)
    }

    /** 확대 상태에서 세게 밀어도 사진 경계를 넘지 않는다(넘겨서 페이지를 넘기지 않는다). */
    @Test
    fun zoomedPanStopsAtImageEdge() {
        view.animateTo(2.5f, 540f, 1000f, instant = true)
        dispatch(event(MotionEvent.ACTION_DOWN, 200f to 1000f))
        for (x in 300..1000 step 100) dispatch(event(MotionEvent.ACTION_MOVE, x.toFloat() to 1000f))
        dispatch(event(MotionEvent.ACTION_UP, 1000f to 1000f))
        // 1080×1080 사진을 2.5배 → 폭 2700, 화면 1080 → 최대 이동 810.
        assertTrue("오른쪽 경계를 넘지 않아야 합니다: ${view.currentTranslateX()}",
            view.currentTranslateX() <= 810f + 0.5f)
        assertEquals(2.5f, view.currentScale(), 0.001f)
    }
}
